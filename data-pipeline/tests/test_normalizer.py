import unittest

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.normalizer import normalize_text


class NormalizerTests(unittest.TestCase):
    def test_preserves_meaning_and_tones(self):
        self.assertEqual("Học; tập", normalize_text("Ho\u0323c\n tập", meaning=True))
        self.assertEqual("xué xí", normalize_text("  xue\u0301   xí "))
        self.assertEqual("a; b", normalize_text("a\r\nb", meaning=True))

    def test_is_idempotent(self):
        value = normalize_text("  Học\n  tập ", meaning=True)
        self.assertEqual(value, normalize_text(value, meaning=True))

    def test_rejects_control_characters(self):
        with self.assertRaises(PipelineError):
            normalize_text("a\x00b")
