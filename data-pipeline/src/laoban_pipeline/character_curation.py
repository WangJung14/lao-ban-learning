"""Offline, unapproved metadata and contextual reading candidates."""

import re
import unicodedata
from collections import Counter, defaultdict
from copy import deepcopy

from .characters import HAN
from .dataset import PipelineError
from .media.hybrid.checkpoint import fingerprint


def normalized(value):
    return unicodedata.normalize("NFC", value.strip()).casefold()


def compact(value):
    return re.sub(r"[\s'’·-]+", "", normalized(value))


def neutral(value):
    return unicodedata.normalize(
        "NFC",
        "".join(
            c
            for c in unicodedata.normalize("NFD", value)
            if c not in "\u0304\u0301\u030c\u0300"
        ),
    )


def align(word, pinyin, options, source_options=None):
    """Match exact spellings first; neutral tone and erhua remain review candidates."""
    target = compact(pinyin)
    paths = [(0, (), 0)]
    for i, char in enumerate(word):
        values = {r: 0 for r in options[char] if r != "r"}
        for r in list(values):
            n = neutral(r)
            if n != r:
                values.setdefault(n, 1)
        if char == "儿" and i == len(word) - 1 and i > 0:
            values["r"] = 2
        next_paths = []
        for offset, parts, cost in paths:
            for value, penalty in sorted(values.items()):
                if target.startswith(value, offset):
                    next_paths.append(
                        (offset + len(value), (*parts, value), cost + penalty)
                    )
                    if len(next_paths) > 4096:
                        return None, "AMBIGUOUS"
        paths = next_paths
    exact = [(parts, cost) for offset, parts, cost in paths if offset == len(target)]
    if not exact:
        return None, "UNRESOLVED"
    minimum = min(cost for _, cost in exact)
    best = {parts for parts, cost in exact if cost == minimum}
    if len(best) != 1:
        return None, "AMBIGUOUS"
    parts = next(iter(best))
    original = source_options if source_options is not None else options
    if "r" in parts:
        return parts, "ERHUA"
    novel = [(c, p) for c, p in zip(word, parts, strict=True) if p not in original[c]]
    if any(p not in {neutral(r) for r in original[c]} for c, p in novel):
        return parts, "ADDED_READING"
    return parts, "NEUTRAL_TONE" if novel else "EXACT"


def gloss_text(value, limit):
    if not isinstance(value, str) or len(value) > limit:
        raise PipelineError("Invalid curation gloss")
    return unicodedata.normalize("NFC", value.strip())


def curate(records, report, template, glossary):
    """Caller reconstructs report and template from the actual prepared input/index."""
    stamp = fingerprint(report)
    if (
        template.get("schemaVersion") != "character-metadata-review-1"
        or template.get("enrichmentFingerprint") != stamp
        or glossary.get("schemaVersion") != "character-curation-glossary-1"
        or glossary.get("enrichmentFingerprint") != stamp
        or not isinstance(glossary.get("items"), dict)
    ):
        raise PipelineError("Curation inputs must bind the exact enrichment snapshot")
    chars = {r["hanzi"]: r for r in report["characters"]}
    rows = {r["hanzi"]: r for r in template["items"]}
    gloss = glossary["items"]
    if (
        len(chars) != len(report["characters"])
        or len(rows) != len(template["items"])
        or set(rows) != set(chars)
        or not set(gloss) <= set(chars)
    ):
        raise PipelineError("Invalid curation character sets")
    if len({r.source_id for r in records}) != len(records):
        raise PipelineError("Duplicate source ID")
    expected = {
        (r.source_id, i, c, r.hanzi, r.pinyin, r.source_row)
        for r in records
        for i, c in enumerate(r.hanzi)
    }
    actual = [
        (o["sourceId"], o["position"], c, o["word"], o["wordPinyin"], o["sourceRow"])
        for c, row in chars.items()
        for o in row["occurrences"]
    ]
    if len(actual) != len(set(actual)) or set(actual) != expected:
        raise PipelineError("Occurrence mismatch or non-Han input")
    direct = defaultdict(dict)
    for w in records:
        if len(w.hanzi) == 1:
            direct[w.hanzi].setdefault(normalized(w.pinyin), []).append(w)
    options, source_options = {}, {}
    for c, row in chars.items():
        if (
            not HAN.fullmatch(c)
            or rows[c]["approved"] is not False
            or rows[c]["candidates"] != row["metadataCandidates"]
        ):
            raise PipelineError("Use original unapproved metadata template")
        source_options[c] = {
            normalized(x["pinyin"]) for x in row["metadataCandidates"]["readings"]
        }
        g = gloss.get(c, {})
        if not isinstance(g, dict) or not isinstance(g.get("readings", {}), dict):
            raise PipelineError("Invalid glossary entry")
        additions = set(g.get("readings", {}))
        if any(
            not p or p != normalized(p) or len(p) > 100 or (p == "r" and c != "儿")
            for p in additions
        ):
            raise PipelineError("Invalid glossary reading")
        options[c] = source_options[c] | set(direct[c]) | additions
    contexts, counts, used = [], Counter(), defaultdict(set)
    for w in records:
        parts, status = align(w.hanzi, w.pinyin, options, source_options)
        counts[status] += 1
        if parts:
            for c, p in zip(w.hanzi, parts, strict=True):
                used[c].add(p)
        contexts.append(
            {
                "sourceId": w.source_id,
                "hanzi": w.hanzi,
                "pinyin": w.pinyin,
                "approved": False,
                "status": status,
                "readings": [
                    {
                        "position": i,
                        "hanzi": c,
                        "reading": parts[i] if parts else "",
                        "evidence": f"HSK candidate alignment sourceId={w.source_id}; {status}; operator review required."
                        if parts
                        else "",
                    }
                    for i, c in enumerate(w.hanzi)
                ],
            }
        )
    metadata, issues = [], []
    for c, row in sorted(chars.items()):
        candidate = row["metadataCandidates"]
        g = gloss.get(c, {})
        flags = list(row["conflicts"])
        direct_rows = [w for ws in direct[c].values() for w in ws]
        if len(direct_rows) > 1:
            flags.append("MULTIPLE_DIRECT_GLOSSES")
        readings = []
        all_readings = options[c] | used[c]
        for p in sorted(all_readings):
            vi = g.get("readings", {}).get(p, "")
            if not vi:
                vi = "; ".join(
                    dict.fromkeys(w.meaning_vi.strip() for w in direct[c].get(p, []))
                )
            vi = gloss_text(vi, 500)
            if not vi:
                flags.append(f"MISSING_READING_GLOSS:{p}")
            readings.append({"pinyin": p, "meaningVi": vi})
        general = gloss_text(
            g.get("meaningVi")
            or "; ".join(dict.fromkeys(w.meaning_vi.strip() for w in direct_rows)),
            1000,
        )
        if not general:
            flags.append("MISSING_GENERAL_GLOSS")
        traditional = [v for v in candidate["traditionalVariants"] if v != c]
        selected = g.get("traditional", traditional[0] if len(traditional) == 1 else "")
        if selected and selected not in traditional:
            raise PipelineError("Traditional override not in source candidates")
        if len(traditional) > 1:
            flags.append("TRADITIONAL_VARIANT_REVIEW")
        stroke = row["sourceEvidence"]["stroke"]
        count = stroke.get("strokeCount") if stroke["status"] == "CANDIDATE" else None
        if not count or count not in candidate["strokeCounts"]:
            flags.append("STROKE_REVIEW_REQUIRED")
        if all_readings - source_options[c]:
            flags.append("CONTEXT_READING_ADDED")
        if len(all_readings) > 1:
            flags.append("MULTIPLE_READINGS_REVIEW")
        if c == "儿" and "r" in used[c]:
            flags.append("ERHUA_REPRESENTATION_REVIEW")
        evidence = "Unapproved source candidates; "
        if direct_rows:
            evidence += (
                "HSK single-character sourceIds="
                + ",".join(w.source_id for w in direct_rows)
                + "; "
            )
        if g:
            evidence += "local glossary draft; "
        evidence += "operator review required."
        metadata.append(
            {
                **rows[c],
                "approved": False,
                "evidence": evidence,
                "metadata": {
                    "traditional": selected,
                    "readings": readings,
                    "strokeCount": count,
                    "radical": candidate["radical"] or "",
                    "meaningVi": general,
                    "notes": gloss_text(g.get("notes", ""), 2000),
                },
                "curationFlags": flags,
            }
        )
        if flags:
            issues.append({"hanzi": c, "flags": flags})
    draft = {**template, "items": metadata}
    context = {
        "schemaVersion": "character-context-candidates-1",
        "preparedChecksum": report["preparedChecksum"],
        "metadataCandidateFingerprint": fingerprint(draft),
        "items": contexts,
    }
    summary = {
        "schemaVersion": "character-curation-summary-1",
        "characters": len(chars),
        "words": len(records),
        "positions": len(expected),
        "directCharacters": sum(bool(direct[c]) for c in chars),
        "compoundOnlyCharacters": sum(not direct[c] for c in chars),
        "contextStatuses": dict(counts),
        "proposedPositions": sum(
            bool(r["reading"]) for w in contexts for r in w["readings"]
        ),
        "missingGeneralGlosses": sum(not r["metadata"]["meaningVi"] for r in metadata),
        "missingReadingGlosses": sum(
            not p["meaningVi"] for r in metadata for p in r["metadata"]["readings"]
        ),
        "readingCandidates": sum(len(r["metadata"]["readings"]) for r in metadata),
        "approvedCharacters": 0,
        "approvedWords": 0,
        "issues": issues,
    }
    return draft, context, summary


def prefill_context(template, candidates, prepared_checksum):
    """Only copy supported readings into a fresh, approved-plan-bound template."""
    if (
        template.get("schemaVersion") != "character-context-review-1"
        or candidates.get("schemaVersion") != "character-context-candidates-1"
        or candidates.get("preparedChecksum") != prepared_checksum
    ):
        raise PipelineError("Context candidates do not match prepared input")
    template = deepcopy(template)
    by_id = {w["sourceId"]: w for w in candidates["items"]}
    if len(by_id) != len(candidates["items"]):
        raise PipelineError("Duplicate candidate source ID")
    for w in template["items"]:
        if w["approved"] is not False or any(
            r["reading"] or r["evidence"] for r in w["readings"]
        ):
            raise PipelineError("Use fresh context template")
        source = by_id.get(w["sourceId"])
        if (
            not source
            or source.get("approved") is not False
            or any(source[k] != w[k] for k in ("hanzi", "pinyin"))
        ):
            raise PipelineError("Context identity mismatch")
        by_pos = {r["position"]: r for r in source["readings"]}
        if len(by_pos) != len(source["readings"]) or set(by_pos) != {
            r["position"] for r in w["readings"]
        }:
            raise PipelineError("Context position mismatch")
        for r in w["readings"]:
            s = by_pos[r["position"]]
            if s["hanzi"] != r["hanzi"]:
                raise PipelineError("Context character mismatch")
            if s["reading"] and s["reading"] in r["candidates"]:
                r["reading"] = s["reading"]
                r["evidence"] = gloss_text(s["evidence"], 2000)
    return template
