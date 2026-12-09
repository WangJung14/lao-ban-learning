"""Independent restricted JSON profile, not a general RFC 8785 implementation."""

import hashlib
import json
import sys
import unicodedata
from pathlib import Path

MAX = 262144
TOTAL = 33554432
SAFE = 9007199254740991


def fail(*_):
    raise ValueError("REJECT")


def integer(s):
    if s == "-0" or len(s) > 17:
        fail()
    n = int(s)
    if abs(n) > SAFE:
        fail()
    return n


def pairs(items):
    out = {}
    for k, v in items:
        if k in out:
            fail()
        out[k] = v
    return out


def string(s):
    if any(0xD800 <= ord(c) <= 0xDFFF for c in s):
        fail()
    if unicodedata.normalize("NFC", s) != s:
        fail()
    return json.dumps(s, ensure_ascii=False, separators=(",", ":"))


def canonical(x, depth=0):
    if depth > 32:
        fail()
    if x is None or type(x) in (bool, int):
        return json.dumps(x)
    if type(x) is str:
        return string(x)
    if type(x) is list:
        return "[" + ",".join(canonical(v, depth + 1) for v in x) + "]"
    if type(x) is dict:
        return (
            "{"
            + ",".join(
                string(k) + ":" + canonical(x[k], depth + 1)
                for k in sorted(x, key=lambda s: s.encode("utf-16-be"))
            )
            + "}"
        )
    fail()


def parse(raw):
    if len(raw) > MAX:
        fail()
    return canonical(
        json.loads(
            raw.decode("utf-8", "strict"),
            object_pairs_hook=pairs,
            parse_int=integer,
            parse_float=fail,
            parse_constant=fail,
        )
    ).encode("utf-8")


def check(raw):
    try:
        return hashlib.sha256(parse(raw)).hexdigest()
    except (ValueError, UnicodeError, RecursionError):
        return "REJECT"


def main(folder):
    for path in sorted((folder / "vectors").glob("*.json")):
        print(path.stem, check(path.read_bytes()))
    path = folder / "records.ndjson"
    if path.stat().st_size > TOTAL:
        fail()
    h = hashlib.sha256()
    n = 0
    with path.open("rb") as f:
        while line := f.readline(MAX + 2):
            if not line.endswith(b"\n") or len(line) > MAX + 1:
                fail()
            v = parse(line[:-1])
            if v != line[:-1]:
                fail()
            h.update(v + b"\n")
            n += 1
    print("RECORDS", n, h.hexdigest())


if __name__ == "__main__":
    main(Path(sys.argv[1]))
