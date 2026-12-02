import unittest

from laoban_pipeline.dataset import PipelineError, Vocabulary
from laoban_pipeline.quality import require_valid_payload, validate_record


class QualityTests(unittest.TestCase):
    def test_checks_han_and_utf16_limit(self):
        self.assertTrue(validate_record(Vocabulary("1", 1, "abc", "a", "Demo")))
        self.assertTrue(validate_record(Vocabulary("1", 1, "𠀀" * 51, "a", "Demo")))
        self.assertFalse(validate_record(Vocabulary("1", 1, "你好", "nǐ hǎo", "Chào")))

    def test_shared_schema_rejects_unknown_fields(self):
        payload = {
            "schemaVersion": "1.0",
            "draftId": "00000000-0000-4000-8000-000000000010",
            "mode": "CREATE_ONLY",
            "source": {"name": "synthetic", "licenseReference": "internal"},
            "items": [{"hanzi": "你", "pinyin": "nǐ", "meaning_vi": "Bạn"}],
        }
        require_valid_payload(payload)
        payload["items"][0]["sourceId"] = "0001"
        require_valid_payload(payload)
        payload["items"][0]["sourceId"] = 1
        with self.assertRaises(PipelineError):
            require_valid_payload(payload)
        payload["items"][0]["sourceId"] = "0001"
        payload["items"][0]["unknownField"] = "1"
        with self.assertRaises(PipelineError):
            require_valid_payload(payload)
