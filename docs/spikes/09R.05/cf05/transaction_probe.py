"""SQLite host transaction spike, not PostgreSQL issuer or Expo runtime."""

import sqlite3
import tempfile
import pathlib
import threading
import json

with tempfile.TemporaryDirectory() as tmp:
    path = pathlib.Path(tmp) / "test.db"
    db = sqlite3.connect(path)
    db.executescript("""
    CREATE TABLE challenge (id TEXT PRIMARY KEY, owner TEXT NOT NULL, consumed INTEGER NOT NULL);
    CREATE TABLE owner (id TEXT PRIMARY KEY, epoch INTEGER NOT NULL, locked INTEGER NOT NULL, expires INTEGER NOT NULL);
    CREATE TABLE event (id TEXT PRIMARY KEY, owner TEXT NOT NULL, opportunity TEXT NOT NULL, UNIQUE(owner,opportunity));
    INSERT INTO challenge VALUES ('c','a',0);
    INSERT INTO owner VALUES ('a',1,0,100);
    """)
    db.close()

    def consume():
        conn = sqlite3.connect(path, timeout=5)
        try:
            with conn:
                conn.execute("BEGIN IMMEDIATE")
                return conn.execute(
                    "UPDATE challenge SET consumed=1 WHERE id='c' AND owner='a' AND consumed=0"
                ).rowcount
        finally:
            conn.close()

    outcomes = []
    barrier = threading.Barrier(2)

    def compete():
        barrier.wait()
        outcomes.append(consume())

    threads = [threading.Thread(target=compete) for _ in range(2)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    assert sorted(outcomes) == [0, 1]
    db = sqlite3.connect(path)

    def commit(event, owner, epoch, at, crash=False):
        with db:
            db.execute("BEGIN IMMEDIATE")
            row = db.execute(
                "SELECT epoch,locked,expires FROM owner WHERE id=?", (owner,)
            ).fetchone()
            if row is None or row[0] != epoch or row[1] or at >= row[2]:
                return False
            db.execute("INSERT INTO event VALUES (?,?,?)", (event, owner, "opp"))
            if crash:
                raise RuntimeError("synthetic crash")
            return True

    try:
        commit("first", "a", 1, 99, True)
    except RuntimeError:
        pass
    assert db.execute("SELECT count(*) FROM event").fetchone()[0] == 0
    assert not commit("expired", "a", 1, 100)
    assert not commit("other", "b", 1, 99)
    assert commit("ok", "a", 1, 99)
    try:
        commit("dup", "a", 1, 99)
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError("duplicate opportunity")
    with db:
        db.execute("UPDATE owner SET epoch=epoch+1,locked=1 WHERE id='a'")
    assert not commit("old", "a", 1, 99)
    assert db.execute("SELECT count(*) FROM event").fetchone()[0] == 1
    db.close()
    print(
        json.dumps(
            {
                "status": "PASS",
                "challengeConcurrentWinners": 1,
                "cases": 7,
                "scope": "host SQLite transaction only; no durable device trust or server issuance",
            }
        )
    )
