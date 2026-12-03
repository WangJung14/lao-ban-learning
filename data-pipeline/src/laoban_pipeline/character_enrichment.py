"""Conservative merge of character candidates; no linguistic approval."""

import re
import unicodedata

from .character_index_validation import validate_entry, validate_sources
from .characters import HAN
from .dataset import PipelineError


def readings(values):
    return {
        unicodedata.normalize("NFC", p.strip()).casefold() for p in values if p.strip()
    }


def enrich_item(item: dict, entry: dict) -> dict:
    dictionary = entry["dictionary"] or {}
    unihan = entry["unihan"]
    stroke = entry["stroke"]
    vi = entry["vietnamese"]
    mmh = readings(dictionary.get("pinyin", []))
    mandarin = readings(
        p for value in unihan.get("kMandarin", []) for p in value.split()
    )
    candidates = mmh | mandarin
    conflicts = []
    missing = []
    review = ["CONTEXTUAL_READING_REVIEW"]
    if mmh and mandarin and not mmh.intersection(mandarin):
        conflicts.append("MANDARIN_SOURCE_CONFLICT")
    if not candidates:
        missing.append("PINYIN")
    if len(candidates) > 1:
        review.append("MULTIPLE_READINGS")
    counts = {
        int(v)
        for value in unihan.get("kTotalStrokes", [])
        for v in value.split()
        if v.isascii() and v.isdecimal() and 1 <= int(v) <= 64
    }
    stroke_count = stroke.get("strokeCount")
    if stroke["status"] == "CANDIDATE":
        counts.add(stroke_count)
        review.append("STROKE_CANDIDATE_NOT_FULLY_VALIDATED")
    else:
        missing.append("STROKE_DATA")
    raw_counts = [v for value in unihan.get("kTotalStrokes", []) for v in value.split()]
    if any(
        not (v.isascii() and v.isdecimal() and 1 <= int(v) <= 64) for v in raw_counts
    ):
        conflicts.append("INVALID_SOURCE_STROKE_COUNT")
    if len(counts) > 1:
        conflicts.append("STROKE_COUNT_CONFLICT")
    if not counts:
        missing.append("STROKE_COUNT")
    radical = dictionary.get("radical")
    if not radical:
        missing.append("RADICAL")
    variants = set()
    for value in unihan.get("kTraditionalVariant", []):
        for token in value.split():
            match = re.fullmatch(r"U\+([0-9A-F]{4,6})(?:<[^ ]+)?", token)
            if match:
                codepoint = int(match.group(1), 16)
                if codepoint <= 0x10FFFF and HAN.fullmatch(chr(codepoint)):
                    variants.add(chr(codepoint))
    if len(variants) > 1:
        review.append("MULTIPLE_TRADITIONAL_VARIANTS")
    gloss = None
    vi_readings = {}
    if isinstance(vi, dict):
        value = vi.get("meaningVi")
        if isinstance(value, str) and value.strip():
            gloss = value.strip()
        rows = vi.get("readings", [])
        if isinstance(rows, list):
            for row in rows:
                if not isinstance(row, dict):
                    continue
                p = row.get("pinyin")
                meaning = row.get("meaningVi")
                if (
                    isinstance(p, str)
                    and p.strip()
                    and isinstance(meaning, str)
                    and meaning.strip()
                ):
                    key = unicodedata.normalize("NFC", p.strip()).casefold()
                    vi_readings.setdefault(key, set()).add(meaning.strip())
    if not gloss:
        missing.append("MEANING_VI")
    if any(len(values) > 1 for values in vi_readings.values()):
        conflicts.append("VI_READING_GLOSS_CONFLICT")
    if not candidates or any(p not in vi_readings for p in candidates):
        missing.append("READING_MEANING_VI")
    if set(vi_readings) - candidates:
        review.append("VI_READING_NOT_IN_SOURCE_CANDIDATES")
    status = "CONFLICT" if conflicts else "MISSING" if missing else "NEEDS_REVIEW"
    return {
        **item,
        "enrichmentStatus": status,
        "metadataCandidates": {
            "readings": [
                {"pinyin": p, "meaningViCandidates": sorted(vi_readings.get(p, []))}
                for p in sorted(candidates)
            ],
            "meaningVi": gloss,
            "radical": radical,
            "strokeCounts": sorted(counts),
            "traditionalVariants": sorted(variants),
        },
        "sourceEvidence": entry,
        "conflicts": conflicts,
        "missing": missing,
        "reviewReasons": review,
    }


def enrich(inventory: dict, index: dict) -> dict:
    if (
        not isinstance(index, dict)
        or index.get("schemaVersion") != "character-source-index-1"
        or index.get("preparedChecksum") != inventory["preparedChecksum"]
    ):
        raise PipelineError("Character source index does not match prepared input")
    entries = index.get("entries")
    targets = {item["hanzi"] for item in inventory["characters"]}
    if not isinstance(entries, dict) or set(entries) != targets:
        raise PipelineError("Character index must cover every target exactly")
    validate_sources(index.get("sources"))
    for entry in entries.values():
        validate_entry(entry, index["sources"].get("vietnamese") is not None)
    try:
        items = [
            enrich_item(item, entries[item["hanzi"]])
            for item in inventory["characters"]
        ]
    except (KeyError, TypeError, AttributeError, ValueError):
        raise PipelineError("Invalid character source index structure") from None
    counts = {
        status: sum(c["enrichmentStatus"] == status for c in items)
        for status in ("CONFLICT", "MISSING", "NEEDS_REVIEW")
    }
    return {
        **inventory,
        "schemaVersion": "character-enrichment-1",
        "sources": index.get("sources"),
        "statusCounts": counts,
        "readyForImport": False,
        "characters": items,
    }
