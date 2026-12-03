import unittest
from laoban_pipeline.validate import validate


class ValidationTests(unittest.TestCase):
    def test_valid(self):
        self.assertEqual(
            [],
            validate([{"hanzi": "你好", "pinyin": "nǐ hǎo", "meaning_vi": "Xin chào"}]),
        )

    def test_invalid(self):
        self.assertTrue(validate({"items": []}))
        self.assertTrue(validate([{"hanzi": "你好"}]))

    def test_duplicate(self):
        row = {"hanzi": "你好", "pinyin": "nǐ hǎo", "meaning_vi": "Xin chào"}
        self.assertTrue(validate([row, row.copy()]))
