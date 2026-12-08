"""Independent bounded archive verification for the V2 research staging fixture."""

import hashlib
import json
import stat
import sys
import zipfile
from pathlib import Path

CAP = 33554432
MANIFEST = "learning-manifest.json"
NAMES = ["manifest.json", "header.json"] + [
    k + ".ndjson"
    for k in (
        "targets",
        "readings",
        "rubrics",
        "templates",
        "cards",
        "policies",
        "compatibility",
        "words",
        "occurrences",
        "assets",
        "attestations",
    )
]


def sha(b):
    return hashlib.sha256(b).hexdigest()


def require(ok):
    if not ok:
        raise ValueError("ZIP_REJECT")


def verify(path, expected_manifest):
    require(path.stat().st_size <= CAP)
    with zipfile.ZipFile(path) as z:
        rows = z.infolist()
        require(len(rows) == len(NAMES) + 1)
        require(set(x.filename for x in rows) == set(NAMES + [MANIFEST]))
        require(len({x.filename for x in rows}) == len(rows))
        require(sum(x.file_size for x in rows) <= CAP)
        for x in rows:
            require(not x.is_dir() and not stat.S_ISLNK(x.external_attr >> 16))
            require(
                not x.flag_bits & 1
                and x.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED)
            )

        def bounded(name, n):
            info = z.getinfo(name)
            require(info.file_size == n)
            with z.open(info) as f:
                data = f.read(n + 1)
            require(len(data) == n)
            return data

        info = z.getinfo(MANIFEST)
        require(info.file_size <= 262144)
        raw = bounded(MANIFEST, info.file_size)
        require(sha(raw) == expected_manifest)
        m = json.loads(raw)
        require([x["path"] for x in m["entries"]] == NAMES)
        for e in m["entries"]:
            require(sha(bounded(e["path"], e["sizeBytes"])) == e["sha256"])
        return sum(x.file_size for x in rows)


def main(directory, output):
    with zipfile.ZipFile(output, "x", compression=zipfile.ZIP_DEFLATED) as z:
        for name in [MANIFEST] + NAMES:
            z.write(directory / name, name)
    pin = sha((directory / MANIFEST).read_bytes())
    expanded = verify(output, pin)
    failures = 0
    for name, extra in (
        ("extra", "extra.txt"),
        ("traversal", "../outside"),
        ("duplicate", "header.json"),
    ):
        bad = output.with_name(name + ".zip")
        with zipfile.ZipFile(bad, "x") as z:
            for n in [MANIFEST] + NAMES:
                z.write(directory / n, n)
            z.writestr(extra, "x")
        try:
            verify(bad, pin)
        except ValueError:
            failures += 1
        else:
            raise AssertionError("accepted " + name)
    try:
        verify(output, "0" * 64)
    except ValueError:
        failures += 1
    else:
        raise AssertionError("accepted wrong pin")
    print(
        json.dumps(
            {
                "status": "PASS",
                "entries": len(NAMES) + 1,
                "expandedBytes": expanded,
                "negativeZipCases": failures,
            }
        )
    )


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
