import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

from laoban_pipeline.checkpoint import Checkpoint
from laoban_pipeline.dataset import PipelineError, Vocabulary
from laoban_pipeline.payloads import build_batches
from laoban_pipeline.source_mapping import export_mappings

ACTOR = "00000000-0000-4000-8000-000000000001"
DRAFT = "00000000-0000-4000-8000-000000000002"
JOB = "00000000-0000-4000-8000-000000000003"
WORD = "00000000-0000-4000-8000-000000000004"
BASE = "http://127.0.0.1:8080"


class SourceMappingTests(unittest.TestCase):
    def test_export_checks_source_identity_and_job(self):
        batches = build_batches(
            (Vocabulary("0001", 5, "你", "nǐ", "Bạn"),), DRAFT, "demo", "internal", {}
        )
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            with Checkpoint(root / "state.sqlite") as store:
                run = store.create(BASE, ACTOR, DRAFT, DRAFT, "a", "b", False, batches)
                store.observe(store.batches(run.id)[0], JOB, "COMPLETED")
                client = Mock(base_url=BASE, actor_id=ACTOR)
                client.job.return_value = {
                    "id": JOB,
                    "draftId": DRAFT,
                    "actorId": ACTOR,
                    "sourceName": "demo",
                    "status": "COMPLETED",
                    "totalItems": 1,
                    "committedItems": 1,
                }
                row = {
                    "sourceName": "demo",
                    "sourceId": "0001",
                    "wordId": WORD,
                    "revisionNo": 1,
                    "importJobId": JOB,
                    "rowNumber": 1,
                    "hanzi": "你",
                    "pinyin": "nǐ",
                }
                client.source_mappings.return_value = [row]
                output = root / "mapping.json"
                self.assertEqual(1, export_mappings(client, store, run, output))
                data = json.loads(output.read_text(encoding="utf-8"))
                self.assertEqual("0001", data["items"][0]["sourceId"])
                self.assertEqual(WORD, data["items"][0]["wordId"])
                self.assertEqual(5, data["items"][0]["sourceRow"])

                for bad in (
                    [],
                    [{**row, "pinyin": "nì"}],
                    [{**row, "sourceId": "1"}],
                    [{**row, "rowNumber": 2}],
                ):
                    client.source_mappings.return_value = bad
                    with self.assertRaises(PipelineError):
                        export_mappings(client, store, run, root / "bad.json")
                    self.assertFalse((root / "bad.json").exists())
