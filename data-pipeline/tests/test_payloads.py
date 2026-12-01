import json
import unittest

from laoban_pipeline.dataset import PipelineError, Vocabulary
from laoban_pipeline.payloads import build_batches


class PayloadTests(unittest.TestCase):
    def test_batch_mapping_and_deterministic_bytes(self):
        records = tuple(Vocabulary(str(i), i, "你", "nǐ", str(i)) for i in range(1, 4))
        args = (records, "00000000-0000-4000-8000-000000000010", "demo", "internal", {})
        batches = build_batches(*args, limit=2)
        self.assertEqual([2, 1], [len(batch.source_rows) for batch in batches])
        self.assertEqual(batches, build_batches(*args, limit=2))
        self.assertNotIn("sourceId", json.loads(batches[0].payload)["items"][0])

    def test_unknown_topic_blocks_export(self):
        record = Vocabulary("1", 1, "你", "nǐ", "Bạn", topic_codes=("PEOPLE",))
        with self.assertRaises(PipelineError):
            build_batches(
                (record,),
                "00000000-0000-4000-8000-000000000010",
                "demo",
                "internal",
                {},
            )
