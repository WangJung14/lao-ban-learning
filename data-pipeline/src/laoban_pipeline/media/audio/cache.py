"""Private SQLite cache, separate process lock and immutable audio files."""

import json
import sqlite3
from pathlib import Path

from laoban_pipeline.dataset import PipelineError


class AudioCache:
    def __init__(self, root: Path):
        self.root = root
        self.connection = None
        self.lock = None

    def __enter__(self):
        self.root.mkdir(parents=True, exist_ok=True)
        try:
            self.lock = sqlite3.connect(self.root / "audio.lock", timeout=0)
            self.lock.execute("BEGIN IMMEDIATE")
            self.connection = sqlite3.connect(self.root / "audio-cache.sqlite")
            self.connection.execute(
                """
                CREATE TABLE IF NOT EXISTS audio_cache (
                    cache_key TEXT PRIMARY KEY,
                    record TEXT NOT NULL
                )
                """
            )
        except sqlite3.Error:
            self.__exit__()
            raise PipelineError(
                "Audio cache is unavailable or already in use"
            ) from None
        return self

    def __exit__(self, *args):
        if self.connection is not None:
            self.connection.close()
        if self.lock is not None:
            self.lock.close()

    def get(self, key: str) -> dict | None:
        row = self.connection.execute(
            "SELECT record FROM audio_cache WHERE cache_key = ?", (key,)
        ).fetchone()
        return json.loads(row[0]) if row else None

    def save(self, key: str, record: dict) -> None:
        with self.connection:
            self.connection.execute(
                """
                INSERT INTO audio_cache(cache_key, record) VALUES (?, ?)
                ON CONFLICT(cache_key) DO UPDATE SET record = excluded.record
                """,
                (key, json.dumps(record, ensure_ascii=False, allow_nan=False)),
            )
