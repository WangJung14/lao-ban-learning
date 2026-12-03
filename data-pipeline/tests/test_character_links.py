import tempfile
import unittest
from pathlib import Path

from laoban_pipeline.character_links import contextual_decisions
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.checkpoint import fingerprint
from laoban_pipeline.reports import write_json


class ContextReviewTests(unittest.TestCase):
    def test_repeated_han_positions_require_independent_readings(self):
        plan = {
            "items": {
                "妈": {"metadata": {"readings": [{"pinyin": "mā"}, {"pinyin": "ma"}]}}
            }
        }
        validation = {"items": [{"sourceId": "01", "hanzi": "妈妈", "pinyin": "māma"}]}
        row = {
            "sourceId": "01",
            "hanzi": "妈妈",
            "pinyin": "māma",
            "approved": True,
            "readings": [
                {"position": 0, "hanzi": "妈", "reading": "mā", "evidence": "Fixture"},
                {"position": 1, "hanzi": "妈", "reading": "ma", "evidence": "Fixture"},
            ],
        }
        document = {
            "schemaVersion": "character-context-review-1",
            "planFingerprint": fingerprint(plan),
            "items": [row],
        }
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "context.json"
            write_json(path, document)
            result = contextual_decisions(validation, plan, path)
            self.assertEqual([x["reading"] for x in result["01"]], ["mā", "ma"])
            row["readings"].pop()
            write_json(path, document)
            with self.assertRaises(PipelineError):
                contextual_decisions(validation, plan, path)
