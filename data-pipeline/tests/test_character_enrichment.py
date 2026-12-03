import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

from laoban_pipeline.character_enrichment import enrich
from laoban_pipeline.character_sources import build_index, stroke_candidate
from laoban_pipeline.dataset import PipelineError


class CharacterEnrichmentTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.dictionary = self.root / "dictionary.txt"
        self.dictionary.write_text(
            json.dumps(
                {"character": "行", "pinyin": ["xíng", "háng"], "radical": "行"}
            )
            + "\n",
            encoding="utf-8",
        )
        self.unihan = self.root / "Unihan.txt"
        self.unihan.write_text(
            "U+884C\tkMandarin\txíng\nU+884C\tkTotalStrokes\t6\n",
            encoding="utf-8",
        )
        self.strokes = self.root / "strokes"
        self.strokes.mkdir()
        self.args = SimpleNamespace(
            dictionary=self.dictionary,
            dictionary_version="synthetic",
            unihan=[self.unihan],
            unihan_version="synthetic",
            strokes=self.strokes,
            stroke_version="synthetic",
            vietnamese=None,
        )
        self.inventory = {
            "preparedChecksum": "a" * 64,
            "characters": [{"hanzi": "行"}, {"hanzi": "好"}],
        }

    def test_missing_preserved_and_multiple_readings_not_guessed(self):
        index = build_index(self.inventory, self.args)
        result = enrich(self.inventory, index)
        items = {item["hanzi"]: item for item in result["characters"]}
        self.assertEqual(2, result["statusCounts"]["MISSING"])
        self.assertFalse(result["readyForImport"])
        self.assertIn("MULTIPLE_READINGS", items["行"]["reviewReasons"])
        self.assertIn("MEANING_VI", items["行"]["missing"])
        self.assertIn("PINYIN", items["好"]["missing"])
        self.assertEqual(index, build_index(self.inventory, self.args))

    def test_stroke_conflict_and_invalid_json(self):
        path = self.strokes / "行.json"
        path.write_text(
            '{"strokes":["M 0 0 Z"],"medians":[[[0,0]]]}', encoding="utf-8"
        )
        result = enrich(self.inventory, build_index(self.inventory, self.args))
        self.assertIn("STROKE_COUNT_CONFLICT", result["characters"][0]["conflicts"])
        path.write_text('{"strokes":[],"strokes":[]}', encoding="utf-8")
        self.assertEqual("INVALID", stroke_candidate(path)["status"])

    def test_index_checksum_or_missing_target_rejected(self):
        index = build_index(self.inventory, self.args)
        index["preparedChecksum"] = "b" * 64
        with self.assertRaises(PipelineError):
            enrich(self.inventory, index)
        index["preparedChecksum"] = self.inventory["preparedChecksum"]
        del index["entries"]["好"]
        with self.assertRaises(PipelineError):
            enrich(self.inventory, index)

    def test_dictionary_duplicate_target_fails(self):
        row = self.dictionary.read_text(encoding="utf-8")
        self.dictionary.write_text(row + row, encoding="utf-8")
        with self.assertRaises(PipelineError):
            build_index(self.inventory, self.args)

    def test_vietnamese_readings_are_not_meanings(self):
        with self.unihan.open("a", encoding="utf-8") as stream:
            stream.write("U+884C\tkVietnamese\thành hàng\n")
        result = enrich(self.inventory, build_index(self.inventory, self.args))
        self.assertIn("MEANING_VI", result["characters"][0]["missing"])
