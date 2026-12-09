"""Read-only source marker inventory. Not a static call graph or proof of lock freedom."""

import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

PIN = "5f6b862aa961df7717cbb3747ba3cda89970f56f"
root = Path(sys.argv[1])
out = Path(sys.argv[2])
assert (
    subprocess.check_output(
        ["git", "-C", str(root), "rev-parse", "HEAD"], text=True
    ).strip()
    == PIN
)
base = root / "backend/src/main"
modules = (
    "audit",
    "identity",
    "content",
    "ingestion",
    "media",
    "release",
    "offline",
    "catalog",
)
pattern = re.compile(
    r"@Transactional|FOR\s+(?:NO KEY UPDATE|KEY SHARE|UPDATE|SHARE)|SKIP LOCKED|TransactionTemplate|lock[A-Z]\w*\(|requireAdmin\("
)
records = []
for module in modules:
    for path in sorted((base / "java/com/laoban" / module).rglob("*.java")):
        raw = path.read_bytes()
        hits = [
            {"line": n, "text": line.strip()}
            for n, line in enumerate(raw.decode().splitlines(), 1)
            if pattern.search(line)
        ]
        if hits:
            records.append(
                {
                    "path": str(path.relative_to(root)),
                    "sha256": hashlib.sha256(raw).hexdigest(),
                    "markers": hits,
                }
            )
for path in sorted((base / "resources/db/migration").glob("*.sql")):
    raw = path.read_bytes()
    hits = [
        {"line": n, "text": line.strip()}
        for n, line in enumerate(raw.decode().splitlines(), 1)
        if re.search(
            r"FOR (UPDATE|SHARE|KEY SHARE|NO KEY UPDATE)|CREATE (CONSTRAINT )?TRIGGER|REFERENCES ",
            line,
        )
    ]
    if hits:
        records.append(
            {
                "path": str(path.relative_to(root)),
                "sha256": hashlib.sha256(raw).hexdigest(),
                "markers": hits,
            }
        )
assert records
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(
    json.dumps(
        {
            "baseline": PIN,
            "scope": "lexical source markers; not exhaustive semantic graph",
            "files": records,
        },
        indent=2,
    )
    + "\n"
)
print(
    json.dumps(
        {
            "sourceFiles": len(records),
            "markers": sum(len(r["markers"]) for r in records),
        }
    )
)
