import json
import unittest

from laoban_pipeline.character_stroke import stroke_count, valid_path
from laoban_pipeline.dataset import PipelineError


class StrokePreflightTests(unittest.TestCase):
    def test_svg_commands_and_bounds(self):
        self.assertTrue(valid_path("M 0 0 Q 3 4 5 6 L 9 9 Z"))
        for value in ("M 0", "M 0 0 L 1", "M 0 0 L 1e999 0", "M 0 0"):
            self.assertFalse(valid_path(value))

    def test_stroke_structure_and_duplicate_radical_index(self):
        value = {
            "strokes": ["M 0 0 L 1 1"],
            "medians": [[[0, 0], [1, 1]]],
            "radStrokes": [0],
        }
        self.assertEqual(stroke_count(json.dumps(value).encode()), 1)
        for invalid in (
            {**value, "radStrokes": [0, 0]},
            {**value, "medians": [[[0, 0], [True, 1]]]},
            {**value, "medians": [[[0, 0], [10001, 1]]]},
        ):
            with self.assertRaises(PipelineError):
                stroke_count(json.dumps(invalid).encode())

    def test_stroke_encoding_requires_bom_free_utf8(self):
        document = json.dumps(
            {"strokes": ["M 0 0 L 1 1"], "medians": [[[0, 0], [1, 1]]]}
        )
        self.assertEqual(stroke_count(document.encode("utf-8")), 1)
        for encoding in ("utf-8-sig", "utf-16-le", "utf-16-be"):
            with self.subTest(encoding=encoding), self.assertRaises(PipelineError):
                stroke_count(document.encode(encoding))
        with self.assertRaises(PipelineError):
            stroke_count(b"\xff\xfe")
