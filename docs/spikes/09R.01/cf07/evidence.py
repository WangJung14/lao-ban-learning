"""Read-only report reconciliation and independent archive comparison. Not rights clearance."""

import argparse
import collections
import json
import sys
import uuid
import zipfile
from pathlib import Path
from source_audit import source, read, digest, require, nfc

REPO = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(REPO / "scripts/offline"))
from verify_package import verify, bounded_entry, unique_json, LIMIT  # noqa: E402


def uid(s):
    require(isinstance(s, str) and str(uuid.UUID(s)) == s, "UUID")
    return s


def positive(x):
    return type(x) is int and x > 0


def sha(s):
    return (
        isinstance(s, str) and len(s) == 64 and all(c in "0123456789abcdef" for c in s)
    )


def reconcile(rows, audio_path, character_path):
    raw, a = read(audio_path)
    char_raw, c = read(character_path)
    byid = {str(x["id"]): x for x in rows}
    chars = {ch for x in rows for ch in x["hanzi"]}
    require(
        a["schemaVersion"] == "hybrid-verification-1"
        and c["schemaVersion"] == "character-coverage-1",
        "REPORT_SCHEMA",
    )
    require(
        all(
            a[k] is True
            for k in (
                "fullAcceptance",
                "scopePassed",
                "backendCoverageMatchesMappedScope",
            )
        ),
        "AUDIO_SCOPE",
    )
    require(
        all(
            c[k] is True
            for k in (
                "fullAcceptance",
                "scopePassed",
                "completed",
                "backendCoverageAgrees",
            )
        )
        and c["scope"] == "full"
        and c["failures"] == [],
        "CHARACTER_SCOPE",
    )
    require(
        all(
            a[k] == len(rows)
            for k in ("totalMapped", "authorized", "verifiedAuthorized")
        ),
        "AUDIO_COUNT",
    )
    require(
        a["levelId"] == c["levelId"] and a["draftId"] == c["draftId"],
        "REPORT_SCOPE_PIN",
    )
    uid(a["levelId"])
    uid(a["draftId"])
    uid(a["runId"])
    require(c["task06ReportChecksum"] == digest(raw), "REPORT_CHECKSUM")
    require(
        positive(c["draftRowVersionBefore"])
        and c["draftRowVersionBefore"] == c["draftRowVersionAfter"],
        "DRAFT_VERSION",
    )
    require(
        c["expected"]
        == c["selected"]
        == {
            "characters": len(chars),
            "words": len(rows),
            "links": sum(len(x["hanzi"]) for x in rows),
        },
        "REPORT_DENOMINATOR",
    )
    require(
        set(c["characters"]) == chars and set(c["words"]) == set(byid),
        "REPORT_MEMBERSHIP",
    )
    items = a["items"]
    require(
        isinstance(items, list)
        and len(items) == len(rows)
        and {x["sourceId"] for x in items} == set(byid),
        "AUDIO_IDS",
    )
    wordids = set()
    charids = set()
    defaults = collections.Counter()
    for item in items:
        x = byid[item["sourceId"]]
        w = c["words"][item["sourceId"]]
        require(
            item["hanzi"] == x["hanzi"] and nfc(item["pinyin"]) == nfc(x["pinyin"]),
            "SOURCE_MAPPING",
        )
        require(
            item["status"] == "VERIFIED"
            and item["linked"] is True
            and item["defaultVerified"] is True
            and item["reviewStatus"] == "APPROVED"
            and item["rightsStatus"] in ("CLEARED", "PENDING"),
            "AUDIO_STATE",
        )
        require(
            uid(item["wordId"]) == uid(w["wordId"]) and item["wordId"] not in wordids,
            "WORD_ID",
        )
        wordids.add(item["wordId"])
        uid(item["assetId"])
        require(
            positive(item["revisionNo"])
            and w["task06RevisionNo"] == item["revisionNo"]
            and positive(w["revisionNo"])
            and w["revisionNo"] >= item["revisionNo"]
            and w["linksVerified"] == len(x["hanzi"]),
            "REVISION_LINK",
        )
        require(
            w["defaultType"] == item["defaultType"]
            and item["defaultType"] in ("NATIVE", "TTS", "EXTERNAL", "MANUAL"),
            "DEFAULT_TYPE",
        )
        defaults[item["defaultType"]] += 1
        assets = w["audioAssets"]
        require(
            isinstance(assets, list)
            and assets
            and len({e["assetId"] for e in assets}) == len(assets),
            "AUDIO_ASSETS",
        )
        require(item["assetId"] in {e["assetId"] for e in assets}, "AUDIO_PRESERVATION")
        for e in assets:
            uid(e["assetId"])
            require(
                sha(e["sha256"])
                and positive(e["rowVersion"])
                and positive(e["sizeBytes"])
                and e["sizeBytes"] <= 2097152,
                "AUDIO_PIN",
            )
    for e in c["characters"].values():
        ident = uid(e["id"])
        require(ident not in charids, "CHARACTER_ID")
        charids.add(ident)
        uid(e["assetId"])
        require(
            positive(e["revisionNo"])
            and positive(e["assetRowVersion"])
            and sha(e["sha256"]),
            "STROKE_PIN",
        )
    require(dict(defaults) == a["verifiedDefaultCounts"], "DEFAULT_COUNTS")
    require(
        c["verified"]
        == {
            "charactersWithMetadataAndStroke": len(chars),
            "wordsWithLinksAndPreservedAudio": len(rows),
            "links": sum(len(x["hanzi"]) for x in rows),
        },
        "VERIFIED_COUNTS",
    )
    return {
        "status": "REPORT_CONSISTENCY_PASS",
        "defaults": dict(defaults),
        "audioReportSha256": digest(raw),
        "characterReportSha256": digest(char_raw),
        "warning": "Historical report reconciliation only; not a fresh byte or database verification and not legal clearance.",
    }


def compare_package(rows, path, expected_archive, expected_release, expected_content):
    result = verify(Path(path), expected_archive)
    # Re-read bounded bytes and recheck hash to avoid switching archive between validators.
    with Path(path).open("rb") as f:
        raw = f.read(LIMIT + 1)
    require(len(raw) <= LIMIT and digest(raw) == expected_archive, "ARCHIVE_CHANGED")
    import io

    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        budget = LIMIT

        def get(name):
            nonlocal budget
            b = bounded_entry(raw, z.getinfo(name), budget)
            budget -= len(b)
            return b

        m = unique_json(get("manifest.json"))
        require(
            m["releaseId"] == uid(expected_release)
            and m["contentDigest"] == expected_content
            and sha(expected_content),
            "PACKAGE_RELEASE_PIN",
        )
        words = unique_json(get("words.json"))
        chars = unique_json(get("characters.json"))
        links = unique_json(get("links.json"))
        media = unique_json(get("media-manifest.json"))
        source_map = {x["hanzi"]: x for x in rows}
        require(
            len(words) == len(rows) and {w["hanzi"] for w in words} == set(source_map),
            "PACKAGE_WORD_SET",
        )
        require(
            len(chars) == len({c for x in rows for c in x["hanzi"]})
            and {c["hanzi"] for c in chars} == {c for x in rows for c in x["hanzi"]},
            "PACKAGE_CHARACTER_SET",
        )
        wids = {w["id"]: w for w in words}
        cids = {c["id"]: c for c in chars}
        require(len(links) == sum(len(x["hanzi"]) for x in rows), "PACKAGE_LINK_COUNT")
        changed = 0
        for w in words:
            src = source_map[w["hanzi"]]
            if any(
                nfc(w[k]) != nfc(src[sk])
                for k, sk in (
                    ("pinyin", "pinyin"),
                    ("meaningVi", "meaning_vi"),
                    ("meaningEn", "meaning_en"),
                )
                if isinstance(w.get(k), str)
            ) or any(
                not isinstance(w.get(k), str)
                for k in ("pinyin", "meaningVi", "meaningEn")
            ):
                changed += 1
        audio = collections.Counter()
        stroke = collections.Counter()
        slots = set()
        stroke_paths = {}
        for e in media:
            slot = (
                e["entityType"],
                e["entityId"],
                e["assetId"],
                e["mediaType"],
                e.get("reading"),
                e.get("position"),
            )
            require(slot not in slots, "PACKAGE_DUPLICATE_MEDIA")
            slots.add(slot)
            if (
                e["entityType"] == "WORD"
                and e["mediaType"] == "AUDIO"
                and e["isDefault"] is True
            ):
                require(
                    e["format"] == "MP3"
                    and e.get("position") is None
                    and e.get("altText") is None
                    and 0 < e["sizeBytes"] <= 2097152
                    and isinstance(e.get("reading"), str)
                    and e["reading"].strip(),
                    "PACKAGE_AUDIO_SHAPE",
                )
                audio[e["entityId"]] += 1
            if e["entityType"] == "CHARACTER" and e["mediaType"] == "STROKE_DATA":
                require(
                    e["format"] == "HANZI_WRITER_JSON"
                    and 0 < e["sizeBytes"] <= 524288
                    and isinstance(e.get("strokeVersion"), str)
                    and e["strokeVersion"].strip(),
                    "PACKAGE_STROKE_SHAPE",
                )
                stroke[e["entityId"]] += 1
                stroke_paths.setdefault(e["path"], []).append(e["entityId"])
        require(
            audio == collections.Counter({k: 1 for k in wids})
            and stroke == collections.Counter({k: 1 for k in cids}),
            "PACKAGE_MEDIA_CARDINALITY",
        )
        for path, ids in stroke_paths.items():
            s = unique_json(get(path))
            require(
                isinstance(s, dict)
                and isinstance(s.get("strokes"), list)
                and isinstance(s.get("medians"), list)
                and 1 <= len(s["strokes"]) == len(s["medians"]) <= 64,
                "STROKE_STRUCTURE",
            )
            require(
                all(isinstance(x, str) and x.strip() for x in s["strokes"]),
                "STROKE_PATH",
            )
            require(
                all(
                    isinstance(line, list)
                    and len(line) >= 2
                    and all(
                        isinstance(p, list)
                        and len(p) == 2
                        and all(
                            type(q) in (int, float) and __import__("math").isfinite(q)
                            for q in p
                        )
                        for p in line
                    )
                    for line in s["medians"]
                ),
                "STROKE_MEDIANS",
            )
            require(
                all(cids[x].get("strokeCount") == len(s["strokes"]) for x in ids),
                "STROKE_COUNT",
            )
    return {
        "status": "PACKAGE_STRUCTURE_PASS_REVIEW_REQUIRED",
        "archiveSha256": expected_archive,
        "counts": result["counts"],
        "defaultAudio": sum(audio.values()),
        "stroke": sum(stroke.values()),
        "sourceTextDifferences": changed,
        "warning": "Hash/shape/coverage only. MP3 decoding, pronunciation, glyph, rights and actual signed entitlement are not established.",
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("source", type=Path)
    p.add_argument("--audio-report", type=Path)
    p.add_argument("--character-report", type=Path)
    p.add_argument("--archive", type=Path)
    p.add_argument("--archive-sha256")
    p.add_argument("--release-id")
    p.add_argument("--content-digest")
    args = p.parse_args()
    try:
        rows, report = source(args.source)
        out = {
            "source": report,
            "reports": {"status": "BLOCKED_MISSING_INPUT"},
            "package": {"status": "BLOCKED_MISSING_INPUT"},
            "rights": "BLOCKED_REVIEW",
            "learning": "BLOCKED_REVIEW",
            "recovery": "BLOCKED_REAL_RESTORE",
            "acceptance": "HOLD",
        }
        if args.audio_report or args.character_report:
            require(
                args.audio_report and args.character_report, "BOTH_REPORTS_REQUIRED"
            )
            out["reports"] = reconcile(rows, args.audio_report, args.character_report)
        if args.archive:
            require(
                args.archive_sha256 and args.release_id and args.content_digest,
                "TRUSTED_PACKAGE_PINS_REQUIRED",
            )
            out["package"] = compare_package(
                rows,
                args.archive,
                args.archive_sha256,
                args.release_id,
                args.content_digest,
            )
        print(json.dumps(out, ensure_ascii=False, sort_keys=True))
        return 0
    except (
        ValueError,
        TypeError,
        KeyError,
        IndexError,
        OSError,
        RuntimeError,
        zipfile.BadZipFile,
        OverflowError,
    ) as e:
        print(json.dumps({"acceptance": "HOLD", "status": "FAIL", "error": str(e)}))
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
