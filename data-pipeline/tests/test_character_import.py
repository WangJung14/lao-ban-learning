import tempfile
import unittest
from pathlib import Path

from laoban_pipeline.character_import import import_metadata, metadata
from laoban_pipeline.client import UncertainRequest
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import HybridCheckpoint

ID = "00000000-0000-4000-8000-000000000001"
ACTOR = "00000000-0000-4000-8000-000000000002"
LEVEL = "00000000-0000-4000-8000-000000000003"
DRAFT = "00000000-0000-4000-8000-000000000004"
CONTENT = {
    "traditional": "",
    "readings": [{"pinyin": "yī", "meaningVi": "Một"}],
    "strokeCount": 1,
    "radical": "一",
    "meaningVi": "Một",
    "notes": "",
}
PLAN = {
    "items": {
        "一": {"metadata": CONTENT, "expectedRevisionNo": None, "evidence": "Fixture"}
    }
}


class FakeClient:
    base_url = "http://localhost:8080"
    actor_id = ACTOR

    def __init__(self):
        self.row = None
        self.writes = 0
        self.lose = True

    def verify_target(self, level, draft):
        pass

    def lookup(self, hanzi):
        return {"一": self.row} if self.row else {}

    def character(self, ident):
        return self.row

    def create_character(self, hanzi, content):
        self.writes += 1
        self.row = {"id": ID, "hanzi": hanzi, "revisionNo": 1, **content}
        if self.lose:
            raise UncertainRequest("Lost response")
        return self.row


class MetadataImportTests(unittest.TestCase):
    def test_lost_create_response_reconciles_and_replay_does_not_write(self):
        client = FakeClient()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "metadata.sqlite"
            with HybridCheckpoint(path) as store:
                with self.assertRaises(UncertainRequest):
                    import_metadata(client, store, PLAN, LEVEL, DRAFT)
            with HybridCheckpoint(path) as store:
                result = import_metadata(client, store, PLAN, LEVEL, DRAFT)
                self.assertEqual(result["items"]["一"]["id"], ID)
                import_metadata(client, store, PLAN, LEVEL, DRAFT)
            self.assertEqual(client.writes, 1)

    def test_existing_mismatch_stops_without_explicit_update(self):
        client = FakeClient()
        client.row = {
            "id": ID,
            "hanzi": "一",
            "revisionNo": 1,
            **CONTENT,
            "meaningVi": "Other",
        }
        with tempfile.TemporaryDirectory() as folder:
            with HybridCheckpoint(Path(folder) / "metadata.sqlite") as store:
                with self.assertRaises(PipelineError):
                    import_metadata(client, store, PLAN, LEVEL, DRAFT)
        self.assertEqual(client.writes, 0)

    def test_boolean_stroke_count_and_duplicate_reading_rejected(self):
        for invalid in (
            {**CONTENT, "strokeCount": True},
            {**CONTENT, "readings": CONTENT["readings"] * 2},
        ):
            with self.assertRaises(PipelineError):
                metadata(invalid)

    def test_verified_create_cannot_resume_with_a_different_uuid(self):
        client = FakeClient()
        client.lose = False
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "metadata.sqlite"
            with HybridCheckpoint(path) as store:
                import_metadata(client, store, PLAN, LEVEL, DRAFT)
                self.assertEqual(store.metadata_identity("一"), (ID, 1))
            client.row = {**client.row, "id": ACTOR}
            with HybridCheckpoint(path) as store:
                with self.assertRaisesRegex(
                    PipelineError, "identity missing or changed"
                ):
                    import_metadata(client, store, PLAN, LEVEL, DRAFT)
        self.assertEqual(client.writes, 1)
