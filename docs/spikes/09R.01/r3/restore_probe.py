"""Host SQLite atomic empty-target restore probe, synthetic only."""

import json
import sqlite3
import sys
from pathlib import Path

fixture = json.loads(Path(sys.argv[1]).read_text())
db = sqlite3.connect(":memory:", isolation_level=None)
db.executescript("""
CREATE TABLE owner(id TEXT PRIMARY KEY, sequence INTEGER NOT NULL, locked INTEGER NOT NULL);
CREATE TABLE events(owner TEXT NOT NULL REFERENCES owner(id), id TEXT NOT NULL, seq INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY(owner,id), UNIQUE(owner,seq));
PRAGMA foreign_keys=ON;
""")
owner = fixture["header"]["ownerId"]
events = fixture["events"]


def restore(fail_at=None):
    db.execute("BEGIN IMMEDIATE")
    try:
        if db.execute("SELECT 1 FROM owner WHERE id=?", (owner,)).fetchone():
            raise ValueError("EXISTING_HISTORY")
        db.execute(
            "INSERT INTO owner VALUES (?,?,1)", (owner, fixture["header"]["sequence"])
        )
        for i, event in enumerate(events):
            if fail_at == i:
                raise ValueError("FAULT")
            db.execute(
                "INSERT INTO events VALUES (?,?,?,?)",
                (
                    owner,
                    event["eventId"],
                    event["sequence"],
                    json.dumps(event, sort_keys=True),
                ),
            )
        db.execute("COMMIT")
    except BaseException:
        db.execute("ROLLBACK")
        raise


try:
    restore(500)
except ValueError as e:
    assert str(e) == "FAULT"
else:
    raise AssertionError("expected fault")
assert db.execute("SELECT count(*) FROM owner").fetchone()[0] == 0
assert db.execute("SELECT count(*) FROM events").fetchone()[0] == 0
restore()
assert db.execute("SELECT locked FROM owner WHERE id=?", (owner,)).fetchone()[0] == 1
actual = [
    json.loads(x[0])
    for x in db.execute("SELECT body FROM events WHERE owner=? ORDER BY seq", (owner,))
]
assert actual == events
try:
    restore()
except ValueError as e:
    assert str(e) == "EXISTING_HISTORY"
else:
    raise AssertionError("existing target overwritten")
assert db.execute("SELECT count(*) FROM events").fetchone()[0] == len(events)
print(
    json.dumps(
        {
            "status": "PASS",
            "restoredEvents": len(events),
            "checks": 3,
            "scope": "host SQLite, empty-target restore, no existing history merge or native integration",
        }
    )
)
