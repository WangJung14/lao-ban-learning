import unittest

from laoban_pipeline.dataset import Vocabulary
from laoban_pipeline.deduplication import find_duplicates


class DeduplicationTests(unittest.TestCase):
    def test_distinguishes_tones_and_ignores_pinyin_spaces(self):
        records = (
            Vocabulary("1", 1, "学习", "xué xí", "Học"),
            Vocabulary("2", 2, "学习", "xuéxí", "Học"),
            Vocabulary("3", 3, "行", "xíng", "Đi"),
            Vocabulary("4", 4, "行", "háng", "Đi"),
        )
        issues = find_duplicates(records)
        self.assertEqual(["2"], [issue.source_id for issue in issues])
