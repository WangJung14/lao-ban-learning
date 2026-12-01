import json
import unittest
from unittest.mock import patch

from laoban_pipeline.dataset import PipelineError, Vocabulary
from laoban_pipeline.normalizer import normalize_text
from laoban_pipeline.payloads import build_batches

DRAFT = "00000000-0000-4000-8000-000000000010"


class LimitTests(unittest.TestCase):
    def test_split_by_utf8_bytes_not_character_count(self):
        records = (
            Vocabulary("1", 1, "你好", "nǐ hǎo", "ế" * 100),
            Vocabulary("2", 2, "谢谢", "xièxie", "ế" * 100),
        )
        args = (records, DRAFT, "demo", "internal", {})
        payload = build_batches(*args)[0].payload
        limit = len(payload) - 1
        with patch("laoban_pipeline.payloads.MAX_BYTES", limit):
            batches = build_batches(*args)
        self.assertEqual(2, len(batches))
        self.assertTrue(all(len(batch.payload) <= limit for batch in batches))
        self.assertEqual(
            ["你好", "谢谢"],
            [json.loads(batch.payload)["items"][0]["hanzi"] for batch in batches],
        )

    def test_rejects_single_oversize_item(self):
        record = Vocabulary("1", 1, "你", "nǐ", "Bạn")
        with patch("laoban_pipeline.payloads.MAX_BYTES", 10):
            with self.assertRaises(PipelineError):
                build_batches((record,), DRAFT, "demo", "internal", {})

    def test_normalization_does_not_add_separator_at_edges(self):
        self.assertEqual("Học", normalize_text("\n Học \n", meaning=True))
