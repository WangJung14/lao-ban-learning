"""One private, single-writer SQLite checkpoint per import scope."""

import json
import sqlite3
from pathlib import Path
from uuid import uuid4

from laoban_pipeline.client import uuid_text
from laoban_pipeline.dataset import PipelineError

from .manifest import checksum, ordinary_path

SCHEMA = """
CREATE TABLE IF NOT EXISTS hybrid_run (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    identity TEXT NOT NULL,
    identity_hash TEXT NOT NULL,
    id TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS hybrid_items (
    source_id TEXT PRIMARY KEY,
    declaration TEXT NOT NULL,
    declaration_hash TEXT NOT NULL,
    key TEXT UNIQUE,
    upload_id TEXT,
    asset_id TEXT,
    status TEXT NOT NULL DEFAULT 'NEW',
    attempt INTEGER NOT NULL DEFAULT 0,
    error TEXT
);
CREATE TABLE IF NOT EXISTS hybrid_attempts (
    source_id TEXT NOT NULL REFERENCES hybrid_items(source_id),
    number INTEGER NOT NULL,
    key TEXT NOT NULL UNIQUE,
    upload_id TEXT,
    terminal_status TEXT,
    PRIMARY KEY(source_id, number)
);
CREATE TABLE IF NOT EXISTS hybrid_decisions (
    id TEXT PRIMARY KEY,
    source_id TEXT NOT NULL REFERENCES hybrid_items(source_id),
    payload TEXT NOT NULL,
    applied INTEGER NOT NULL DEFAULT 0 CHECK(applied IN (0,1))
);
CREATE TABLE IF NOT EXISTS hybrid_associations (
    source_id TEXT PRIMARY KEY REFERENCES hybrid_items(source_id),
    payload TEXT NOT NULL,
    payload_hash TEXT NOT NULL,
    verified_revision INTEGER
);
"""


def canonical(value) -> str:
    return json.dumps(
        value,
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
        allow_nan=False,
    )


def fingerprint(value) -> str:
    return checksum(canonical(value).encode("utf-8"))


def safe_database(path: Path) -> Path:
    parent = ordinary_path(path.parent, directory=True)
    path = parent / path.name
    if path.exists() or path.is_symlink():
        ordinary_path(path)
    # SQLite sidecars must also be ordinary files.
    for suffix in ("-journal", "-wal", "-shm"):
        sidecar = Path(str(path) + suffix)
        if sidecar.exists() or sidecar.is_symlink():
            ordinary_path(sidecar)
    return path


class HybridCheckpoint:
    def __init__(self, path: Path):
        self.path = path
        self.db = None
        self.lock = None

    def __enter__(self):
        try:
            if self.path.suffix != ".sqlite":
                raise PipelineError("Hybrid checkpoint requires .sqlite extension")
            self.path = safe_database(self.path)
            self.lock = sqlite3.connect(
                safe_database(Path(str(self.path) + ".lock")), timeout=0
            )
            self.lock.execute("BEGIN IMMEDIATE")
            self.db = sqlite3.connect(self.path, timeout=0)
            self.db.row_factory = sqlite3.Row
            tables = {
                row[0]
                for row in self.db.execute(
                    "SELECT name FROM sqlite_master WHERE type='table'"
                )
            }
            if tables and "hybrid_run" not in tables:
                raise PipelineError("Checkpoint belongs to another workflow")
            self.db.execute("PRAGMA foreign_keys=ON")
            self.db.execute("PRAGMA synchronous=FULL")
            self.db.executescript(SCHEMA)
        except PipelineError:
            self.__exit__()
            raise
        except sqlite3.Error as exc:
            self.__exit__()
            code = getattr(exc, "sqlite_errorname", "SQLITE_ERROR")
            raise PipelineError(f"Hybrid checkpoint SQLite failure ({code})") from None
        except OSError:
            self.__exit__()
            raise PipelineError("Hybrid checkpoint filesystem unavailable") from None
        return self

    def __exit__(self, *args):
        if self.db is not None:
            self.db.close()
            self.db = None
        if self.lock is not None:
            self.lock.close()
            self.lock = None

    def bind(
        self, identity: dict, declarations: dict[str, dict], *, extend=False
    ) -> str:
        if not declarations:
            raise PipelineError("No authorized upload items")
        raw = canonical(identity)
        with self.db:
            row = self.db.execute("SELECT * FROM hybrid_run").fetchone()
            if row is None:
                run_id = str(uuid4())
                self.db.execute(
                    "INSERT INTO hybrid_run VALUES (1,?,?,?)",
                    (raw, fingerprint(identity), run_id),
                )
                for ident, declaration in declarations.items():
                    self.db.execute(
                        """INSERT INTO hybrid_items
                           (source_id,declaration,declaration_hash) VALUES (?,?,?)""",
                        (ident, canonical(declaration), fingerprint(declaration)),
                    )
            else:
                run_id = uuid_text(row["id"])
                if row["identity"] != raw or row["identity_hash"] != fingerprint(
                    identity
                ):
                    raise PipelineError("Checkpoint scope changed; refuse resume")
                saved = self.rows()
                saved_ids = {item["source_id"] for item in saved}
                if not saved_ids <= set(declarations) or (
                    not extend and saved_ids != set(declarations)
                ):
                    raise PipelineError("Checkpoint item set changed")
                for item in saved:
                    declaration = declarations[item["source_id"]]
                    if item["declaration"] != canonical(declaration) or item[
                        "declaration_hash"
                    ] != fingerprint(declaration):
                        raise PipelineError("Checkpoint declaration changed")
                for ident in sorted(set(declarations) - saved_ids):
                    declaration = declarations[ident]
                    self.db.execute(
                        """INSERT INTO hybrid_items
                           (source_id,declaration,declaration_hash) VALUES (?,?,?)""",
                        (ident, canonical(declaration), fingerprint(declaration)),
                    )
        return run_id

    def require_run(self):
        row = self.db.execute("SELECT * FROM hybrid_run").fetchone()
        if row is None:
            raise PipelineError("Checkpoint has no bound run")
        return uuid_text(row["id"])

    def rows(self):
        return [
            dict(row)
            for row in self.db.execute("SELECT * FROM hybrid_items ORDER BY source_id")
        ]

    def item(self, ident: str) -> dict:
        row = self.db.execute(
            "SELECT * FROM hybrid_items WHERE source_id=?", (ident,)
        ).fetchone()
        if row is None:
            raise PipelineError("Unknown checkpoint item")
        return dict(row)

    def begin_attempt(self, ident: str, *, terminal: str | None = None) -> str:
        row = self.item(ident)
        if row["asset_id"]:
            raise PipelineError("Completed asset cannot start another upload")
        if row["key"] is not None and terminal not in {"FAILED", "EXPIRED"}:
            return uuid_text(row["key"])
        if terminal and (
            row["status"] != terminal or not row["key"] or not row["upload_id"]
        ):
            raise PipelineError("New attempt requires confirmed terminal upload")
        key = str(uuid4())
        number = row["attempt"] + 1
        with self.db:
            if terminal:
                self.db.execute(
                    """UPDATE hybrid_attempts SET terminal_status=?
                       WHERE source_id=? AND number=?""",
                    (terminal, ident, row["attempt"]),
                )
            self.db.execute(
                """INSERT INTO hybrid_attempts(source_id,number,key)
                   VALUES (?,?,?)""",
                (ident, number, key),
            )
            self.db.execute(
                """UPDATE hybrid_items SET key=?, attempt=?, upload_id=NULL,
                   status='NEW', error=NULL WHERE source_id=?""",
                (key, number, ident),
            )
        return key

    def observe(self, ident: str, upload_id: str, status: str) -> None:
        row = self.item(ident)
        upload_id = uuid_text(upload_id)
        if not row["key"] or row["upload_id"] not in (None, upload_id):
            raise PipelineError("Upload identity changed")
        allowed = {
            "NEW": {"INITIATED", "UPLOADED", "COMPLETED", "FAILED", "EXPIRED"},
            "INITIATED": {"INITIATED", "UPLOADED", "COMPLETED", "FAILED", "EXPIRED"},
            "UPLOADED": {"UPLOADED", "COMPLETED", "FAILED", "EXPIRED"},
            "COMPLETED": {"COMPLETED"},
            "FAILED": {"FAILED"},
            "EXPIRED": {"EXPIRED"},
        }
        if status not in allowed.get(row["status"], set()):
            raise PipelineError("Unexpected or regressed upload state")
        with self.db:
            self.db.execute(
                """UPDATE hybrid_items SET upload_id=?,status=?,error=NULL
                   WHERE source_id=?""",
                (upload_id, status, ident),
            )
            self.db.execute(
                """UPDATE hybrid_attempts SET upload_id=?
                   WHERE source_id=? AND number=?""",
                (upload_id, ident, row["attempt"]),
            )

    def verified_asset(self, ident: str, asset_id: str) -> None:
        row = self.item(ident)
        asset_id = uuid_text(asset_id)
        if row["asset_id"] not in (None, asset_id):
            raise PipelineError("Asset identity changed")
        with self.db:
            self.db.execute(
                """UPDATE hybrid_items SET asset_id=?,status='ASSET_CREATED',
                   error=NULL WHERE source_id=?""",
                (asset_id, ident),
            )

    def decision_intent(self, ident: str, payload: dict) -> tuple[str, bool]:
        key = fingerprint(payload)
        with self.db:
            self.db.execute(
                """INSERT INTO hybrid_decisions(id,source_id,payload) VALUES (?,?,?)
                   ON CONFLICT(id) DO NOTHING""",
                (key, ident, canonical(payload)),
            )
            row = self.db.execute(
                "SELECT * FROM hybrid_decisions WHERE id=?", (key,)
            ).fetchone()
            if row["source_id"] != ident or row["payload"] != canonical(payload):
                raise PipelineError("Decision checkpoint identity changed")
        return key, bool(row["applied"])

    def decision_applied(self, key: str) -> None:
        with self.db:
            cursor = self.db.execute(
                "UPDATE hybrid_decisions SET applied=1 WHERE id=?", (key,)
            )
            if cursor.rowcount != 1:
                raise PipelineError("Missing decision intent")

    def association(self, ident: str):
        row = self.db.execute(
            "SELECT * FROM hybrid_associations WHERE source_id=?", (ident,)
        ).fetchone()
        if row is None:
            return None
        payload = json.loads(row["payload"])
        if fingerprint(payload) != row["payload_hash"]:
            raise PipelineError("Association intent checksum mismatch")
        return payload, row["verified_revision"]

    def association_intent(self, ident: str, payload: dict) -> None:
        with self.db:
            self.db.execute(
                """INSERT INTO hybrid_associations(source_id,payload,payload_hash)
                   VALUES (?,?,?) ON CONFLICT(source_id) DO NOTHING""",
                (ident, canonical(payload), fingerprint(payload)),
            )
            if self.association(ident)[0] != payload:
                raise PipelineError("Association intent changed")

    def association_verified(self, ident: str, revision: int) -> None:
        with self.db:
            cursor = self.db.execute(
                "UPDATE hybrid_associations SET verified_revision=? WHERE source_id=?",
                (revision, ident),
            )
            if cursor.rowcount != 1:
                raise PipelineError("Missing association intent")

    def metadata_identity(self, ident: str):
        # Only character metadata checkpoints use this additional table.
        self.db.execute(
            """CREATE TABLE IF NOT EXISTS character_metadata_identity (
                source_id TEXT PRIMARY KEY REFERENCES hybrid_associations(source_id),
                character_id TEXT NOT NULL, revision INTEGER NOT NULL
            )"""
        )
        row = self.db.execute(
            "SELECT character_id,revision FROM character_metadata_identity WHERE source_id=?",
            (ident,),
        ).fetchone()
        return (
            None if row is None else (uuid_text(row["character_id"]), row["revision"])
        )

    def metadata_verified(self, ident: str, character_id: str, revision: int):
        character_id = uuid_text(character_id)
        with self.db:
            prior = self.metadata_identity(ident)
            if prior is not None and prior != (character_id, revision):
                raise PipelineError("Verified character identity changed")
            self.db.execute(
                """INSERT INTO character_metadata_identity VALUES (?,?,?)
                   ON CONFLICT(source_id) DO NOTHING""",
                (ident, character_id, revision),
            )
            cursor = self.db.execute(
                "UPDATE hybrid_associations SET verified_revision=? WHERE source_id=?",
                (revision, ident),
            )
            if cursor.rowcount != 1:
                raise PipelineError("Missing metadata intent")

    def clear_failure(self, ident: str) -> None:
        with self.db:
            self.db.execute(
                "UPDATE hybrid_items SET error=NULL WHERE source_id=?", (ident,)
            )

    def failure(self, ident: str, message: str) -> None:
        with self.db:
            self.db.execute(
                "UPDATE hybrid_items SET error=? WHERE source_id=?",
                (message[:300], ident),
            )

    def summary(self) -> dict:
        rows = self.rows()
        return {
            "total": len(rows),
            "verifiedAssets": sum(
                row["status"] == "ASSET_CREATED" and not row["error"] for row in rows
            ),
            "associatedLocal": self.db.execute(
                "SELECT count(*) FROM hybrid_associations "
                "WHERE verified_revision IS NOT NULL"
            ).fetchone()[0],
            "errors": sum(bool(row["error"]) for row in rows),
            "items": [
                {
                    key: row[key]
                    for key in (
                        "source_id",
                        "upload_id",
                        "asset_id",
                        "status",
                        "attempt",
                        "error",
                    )
                }
                for row in rows
            ],
        }
