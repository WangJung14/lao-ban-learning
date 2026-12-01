"""Durable private state; a separate SQLite lock prevents concurrent runners."""

import hashlib
import json
import sqlite3
from dataclasses import dataclass
from pathlib import Path
from uuid import uuid4

from .dataset import PipelineError
from .payloads import Batch

SCHEMA = """
CREATE TABLE IF NOT EXISTS runs (
    id TEXT PRIMARY KEY,
    base_url TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    level_id TEXT NOT NULL,
    draft_id TEXT NOT NULL,
    source_checksum TEXT NOT NULL,
    prepared_checksum TEXT NOT NULL,
    local_warnings INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS batches (
    run_id TEXT NOT NULL REFERENCES runs(id),
    number INTEGER NOT NULL,
    key TEXT NOT NULL UNIQUE,
    payload BLOB NOT NULL,
    checksum TEXT NOT NULL,
    source_rows TEXT NOT NULL,
    job_id TEXT,
    status TEXT NOT NULL DEFAULT 'NEW',
    PRIMARY KEY (run_id, number)
);
"""


@dataclass(frozen=True)
class Run:
    id: str
    base_url: str
    actor_id: str
    level_id: str
    draft_id: str
    source_checksum: str
    prepared_checksum: str
    local_warnings: int


@dataclass(frozen=True)
class SavedBatch:
    run_id: str
    number: int
    key: str
    payload: bytes
    checksum: str
    source_rows: tuple[tuple[str, int], ...]
    job_id: str | None
    status: str


class Checkpoint:
    def __init__(self, path: Path):
        self.path = path
        self.connection = None
        self.lock = None

    def __enter__(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        try:
            self.lock = sqlite3.connect(str(self.path) + ".lock", timeout=0)
            self.lock.execute("BEGIN IMMEDIATE")
            self.connection = sqlite3.connect(self.path)
            self.connection.row_factory = sqlite3.Row
            self.connection.execute("PRAGMA foreign_keys = ON")
            self.connection.executescript(SCHEMA)
        except sqlite3.Error:
            self.__exit__()
            raise PipelineError("Checkpoint is unavailable or already in use") from None
        return self

    def __exit__(self, *args):
        if self.connection is not None:
            self.connection.close()
        if self.lock is not None:
            self.lock.close()

    def create(
        self,
        base_url: str,
        actor_id: str,
        level_id: str,
        draft_id: str,
        source_checksum: str,
        prepared_checksum: str,
        local_warnings: bool,
        batches: list[Batch],
    ) -> Run:
        run_id = str(uuid4())
        with self.connection:
            self.connection.execute(
                "INSERT INTO runs VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                (
                    run_id,
                    base_url,
                    actor_id,
                    level_id,
                    draft_id,
                    source_checksum,
                    prepared_checksum,
                    int(local_warnings),
                ),
            )
            for number, batch in enumerate(batches, start=1):
                self.connection.execute(
                    """
                    INSERT INTO batches
                    (run_id, number, key, payload, checksum, source_rows)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    (
                        run_id,
                        number,
                        str(uuid4()),
                        batch.payload,
                        batch.checksum,
                        json.dumps(batch.source_rows),
                    ),
                )
        return self.get(run_id)

    def get(self, run_id: str) -> Run:
        row = self.connection.execute(
            "SELECT * FROM runs WHERE id = ?", (run_id,)
        ).fetchone()
        if row is None:
            raise PipelineError("Unknown checkpoint run ID")
        return Run(**dict(row))

    def batches(self, run_id: str) -> list[SavedBatch]:
        rows = self.connection.execute(
            "SELECT * FROM batches WHERE run_id = ? ORDER BY number", (run_id,)
        )
        batches = []
        for row in rows:
            data = dict(row)
            data["source_rows"] = tuple(
                (source_id, number)
                for source_id, number in json.loads(data["source_rows"])
            )
            batch = SavedBatch(**data)
            if hashlib.sha256(batch.payload).hexdigest() != batch.checksum:
                raise PipelineError("Checkpoint payload checksum mismatch")
            batches.append(batch)
        if not batches:
            raise PipelineError("Checkpoint contains no batches")
        return batches

    def observe(self, batch: SavedBatch, job_id: str, status: str) -> None:
        if batch.job_id is not None and batch.job_id != job_id:
            raise PipelineError("Checkpoint job identity changed")
        with self.connection:
            cursor = self.connection.execute(
                """
                UPDATE batches SET job_id = ?, status = ?
                WHERE run_id = ? AND number = ?
                AND (job_id IS NULL OR job_id = ?)
                """,
                (job_id, status, batch.run_id, batch.number, job_id),
            )
            if cursor.rowcount != 1:
                raise PipelineError("Checkpoint update conflict")
