"""Strict private raw-input audit. No copied source, no automatic editorial approval."""

import argparse
import collections
import hashlib
import json
import unicodedata as ud
from pathlib import Path

PIN = "f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2"
EXPECTED = {"words": 504, "characters": 300, "links": 828}


def require(ok, code):
    if not ok:
        raise ValueError(code)


def unique_pairs(items):
    out = {}
    for k, v in items:
        require(k not in out, "DUPLICATE_JSON_KEY")
        out[k] = v
    return out


def read(path, limit=32 * 1024 * 1024):
    with Path(path).open("rb") as f:
        b = f.read(limit + 1)
    require(0 < len(b) <= limit, "INPUT_SIZE")
    return b, json.loads(
        b.decode("utf-8"),
        object_pairs_hook=unique_pairs,
        parse_constant=lambda _: require(False, "NONFINITE"),
    )


def digest(b):
    return hashlib.sha256(b).hexdigest()


def han(c):
    return c == "〇" or ud.name(c, "").startswith(
        ("CJK UNIFIED IDEOGRAPH", "CJK COMPATIBILITY IDEOGRAPH")
    )


def nfc(s):
    return ud.normalize("NFC", s)


def collision(rows, key):
    counts = collections.Counter(nfc(x[key]).strip().casefold() for x in rows)
    return {
        "groups": sum(v > 1 for v in counts.values()),
        "rows": sum(v for v in counts.values() if v > 1),
    }


def source(path, expected_sha=PIN, expected=EXPECTED):
    raw, rows = read(path)
    require(digest(raw) == expected_sha, "SOURCE_SHA")
    require(isinstance(rows, list) and len(rows) == expected["words"], "WORD_COUNT")
    for x in rows:
        require(
            isinstance(x, dict)
            and set(x) == {"id", "hanzi", "pinyin", "meaning_vi", "meaning_en"},
            "SOURCE_FIELDS",
        )
        require(type(x["id"]) is int and x["id"] > 0, "SOURCE_ID")
        require(
            all(
                isinstance(x[k], str)
                and x[k].strip()
                and not any(0xD800 <= ord(c) <= 0xDFFF for c in x[k])
                for k in ("hanzi", "pinyin", "meaning_vi", "meaning_en")
            ),
            "SOURCE_VALUE",
        )
        require(
            nfc(x["hanzi"]) == x["hanzi"] and all(han(c) for c in x["hanzi"]), "HANZI"
        )
    require({x["id"] for x in rows} == set(range(1, len(rows) + 1)), "SOURCE_IDS")
    require(len({x["hanzi"] for x in rows}) == len(rows), "DUPLICATE_HANZI")
    chars = {c for x in rows for c in x["hanzi"]}
    counts = {
        "words": len(rows),
        "characters": len(chars),
        "links": sum(len(x["hanzi"]) for x in rows),
    }
    require(counts == expected, "HAN_COVERAGE")
    return rows, {
        "sourceSha256": digest(raw),
        "bytes": len(raw),
        "counts": counts,
        "nfcDifferences": {
            k: sum(nfc(x[k]) != x[k] for x in rows)
            for k in ("hanzi", "pinyin", "meaning_vi", "meaning_en")
        },
        "literalCollisionCandidates": {
            k: collision(rows, k) for k in ("pinyin", "meaning_vi", "meaning_en")
        },
        "status": "SOURCE_STRUCTURE_PASS",
        "rights": "NOT_VERIFIED",
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("source", type=Path)
    args = p.parse_args()
    try:
        _, report = source(args.source)
        print(json.dumps(report, ensure_ascii=False, sort_keys=True))
        return 0
    except (ValueError, TypeError, KeyError, OSError) as e:
        print(json.dumps({"status": "FAIL", "error": str(e)}))
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
