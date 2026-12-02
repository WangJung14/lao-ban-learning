import sqlite3
import tempfile
import unittest
from pathlib import Path
from uuid import UUID

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint

UPLOAD = str(UUID(int=2))
ASSET = str(UUID(int=3))


class HybridCheckpointTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.path = Path(temp.name).resolve() / "hybrid.sqlite"
        self.identity = {"actor": "synthetic"}
        self.declarations = {"001": {"sha256": "a" * 64}}

    def test_attempt_survives_reopen_and_completion(self):
        with HybridCheckpoint(self.path) as store:
            run = store.bind(self.identity, self.declarations)
            key = store.begin_attempt("001")
            store.observe("001", UPLOAD, "UPLOADED")
        with HybridCheckpoint(self.path) as store:
            self.assertEqual(store.bind(self.identity, self.declarations), run)
            self.assertEqual(store.begin_attempt("001"), key)
            self.assertEqual(store.item("001")["upload_id"], UPLOAD)
            store.observe("001", UPLOAD, "COMPLETED")
            store.verified_asset("001", ASSET)
            self.assertEqual(store.summary()["verifiedAssets"], 1)
            with self.assertRaises(PipelineError):
                store.begin_attempt("001")

    def test_reject_changed_scope_and_declaration(self):
        with HybridCheckpoint(self.path) as store:
            store.bind(self.identity, self.declarations)
            with self.assertRaises(PipelineError):
                store.bind({"actor": "other"}, self.declarations)
            with self.assertRaises(PipelineError):
                store.bind(self.identity, {"001": {"sha256": "b" * 64}})

    def test_reject_foreign_checkpoint(self):
        db = sqlite3.connect(self.path)
        try:
            db.execute("CREATE TABLE runs(id TEXT)")
            db.commit()
        finally:
            db.close()
        with self.assertRaises(PipelineError):
            with HybridCheckpoint(self.path):
                self.fail("Opened vocabulary checkpoint")

    def test_exclusive_lock(self):
        with HybridCheckpoint(self.path):
            with self.assertRaises(PipelineError):
                with HybridCheckpoint(self.path):
                    self.fail("Concurrent writer acquired lock")

    def test_retry_requires_observed_terminal(self):
        with HybridCheckpoint(self.path) as store:
            store.bind(self.identity, self.declarations)
            key = store.begin_attempt("001")
            with self.assertRaises(PipelineError):
                store.begin_attempt("001", terminal="EXPIRED")
            store.observe("001", UPLOAD, "EXPIRED")
            self.assertNotEqual(store.begin_attempt("001", terminal="EXPIRED"), key)
            self.assertEqual(store.item("001")["attempt"], 2)
            self.assertIsNone(store.item("001")["upload_id"])
