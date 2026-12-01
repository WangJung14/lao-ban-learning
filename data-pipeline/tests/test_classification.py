import unittest

from laoban_pipeline.classification import classify
from laoban_pipeline.dataset import Dataset, PipelineError, Vocabulary


class ClassificationTests(unittest.TestCase):
    def test_multiple_topics_and_explicit_empty_assignment(self):
        dataset = Dataset(
            "hash",
            (
                Vocabulary("1", 1, "爸爸", "bàba", "Bố"),
                Vocabulary("2", 2, "我", "wǒ", "Tôi"),
            ),
            (),
        )
        classified = classify(dataset, {"1": ("FAMILY", "PEOPLE"), "2": ()})
        self.assertEqual(("FAMILY", "PEOPLE"), classified.records[0].topic_codes)
        self.assertFalse(classified.diagnostics)
        self.assertEqual(
            "TOPIC_UNCLASSIFIED", classify(dataset, {}).diagnostics[0].code
        )
        with self.assertRaises(PipelineError):
            classify(dataset, {"3": ("FAMILY",)})
