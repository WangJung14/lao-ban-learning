"""Regression cases for Phase 1 review findings."""

import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.character_analysis import analyze
from laoban_pipeline.character_enrichment import enrich
from laoban_pipeline.character_sources import dictionary_index, unihan_index
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.prepare import prepare
from laoban_pipeline.reader import read_json


class PhaseOneRegressionTests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.inventory = {
            "preparedChecksum": "a" * 64,
            "characters": [{"hanzi": "行"}],
        }
        self.index = {
            "schemaVersion": "character-source-index-1",
            "preparedChecksum": "a" * 64,
            "sources": {
                "dictionary": {"version": "test", "sha256": "b" * 64},
                "unihan": {
                    "version": "test",
                    "files": [{"file": "test.txt", "sha256": "c" * 64}],
                },
                "strokes": {"version": "test"},
                "vietnamese": None,
            },
            "entries": {
                "行": {
                    "dictionary": {
                        "pinyin": ["xíng"],
                        "radical": "行",
                        "definitionEn": "",
                    },
                    "unihan": {"kMandarin": ["XÍNG"], "kTotalStrokes": ["6"]},
                    "stroke": {
                        "status": "CANDIDATE",
                        "sha256": "d" * 64,
                        "sizeBytes": 20,
                        "strokeCount": 6,
                    },
                    "vietnamese": None,
                }
            },
        }

    def test_checksum_and_records_use_one_snapshot(self):
        source = self.root / "source.json"
        output = self.root / "prepared.json"
        source.write_text(
            json.dumps(
                [{"id": "001", "hanzi": "行", "pinyin": "xíng", "meaning_vi": "Đi"}]
            ),
            encoding="utf-8",
        )
        prepare(source, output)
        with patch(
            "laoban_pipeline.character_analysis.read_json", wraps=read_json
        ) as reader:
            report = analyze(output)
        self.assertEqual(1, reader.call_count)
        self.assertEqual(
            hashlib.sha256(output.read_bytes()).hexdigest(), report["preparedChecksum"]
        )

    def test_missing_optional_dictionary_metadata_does_not_abort(self):
        path = self.root / "dictionary.txt"
        path.write_text(
            '{"character":"行","pinyin":[],"radical":null}\n', encoding="utf-8-sig"
        )
        entries, digest = dictionary_index(path, {"行"})
        self.assertEqual("", entries["行"]["radical"])
        self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), digest)

    def test_invalid_unihan_scalar_rejected(self):
        path = self.root / "unihan.txt"
        path.write_text("U+D800\tkMandarin\txíng\n", encoding="utf-8")
        with self.assertRaises(PipelineError):
            unihan_index([path], {"行"})

    def test_invalid_index_pinyin_type_rejected(self):
        self.index["entries"]["行"]["dictionary"]["pinyin"] = "xíng"
        with self.assertRaises(PipelineError):
            enrich(self.inventory, self.index)

    def test_missing_source_provenance_rejected(self):
        del self.index["sources"]
        with self.assertRaises(PipelineError):
            enrich(self.inventory, self.index)

    def test_invalid_stroke_count_rejected(self):
        self.index["entries"]["行"]["stroke"]["strokeCount"] = True
        with self.assertRaises(PipelineError):
            enrich(self.inventory, self.index)

    def test_case_only_reading_difference_not_conflict(self):
        result = enrich(self.inventory, self.index)["characters"][0]
        self.assertNotIn("MANDARIN_SOURCE_CONFLICT", result["conflicts"])
        self.assertEqual(
            ["xíng"], [r["pinyin"] for r in result["metadataCandidates"]["readings"]]
        )

    def test_malformed_source_stroke_count_reported(self):
        self.index["entries"]["行"]["unihan"]["kTotalStrokes"] = ["6 invalid"]
        result = enrich(self.inventory, self.index)["characters"][0]
        self.assertIn("INVALID_SOURCE_STROKE_COUNT", result["conflicts"])

    def test_vietnamese_without_provenance_rejected(self):
        self.index["entries"]["行"]["vietnamese"] = {"meaningVi": "Đi"}
        with self.assertRaises(PipelineError):
            enrich(self.inventory, self.index)

    def test_vietnamese_case_matches_normalized_reading(self):
        self.index["sources"]["vietnamese"] = {
            "version": "test",
            "reference": "synthetic",
            "sha256": "e" * 64,
        }
        self.index["entries"]["行"]["vietnamese"] = {
            "meaningVi": "Đi",
            "readings": [{"pinyin": "XÍNG", "meaningVi": "Đi"}],
        }
        result = enrich(self.inventory, self.index)["characters"][0]
        self.assertNotIn("READING_MEANING_VI", result["missing"])
        self.assertEqual("NEEDS_REVIEW", result["enrichmentStatus"])

    def test_dictionary_parent_symlink_is_rejected(self):
        source = self.root / "real"
        source.mkdir()
        (source / "dict.txt").write_text(
            '{"character":"行","pinyin":[]}\n', encoding="utf-8"
        )
        alias = self.root / "alias"
        try:
            alias.symlink_to(source, target_is_directory=True)
        except OSError:
            self.skipTest("Symlink creation unavailable")
        with self.assertRaises(PipelineError):
            dictionary_index(alias / "dict.txt", {"行"})

    def test_malformed_dictionary_json_is_pipeline_error(self):
        path = self.root / "dictionary.txt"
        path.write_text('{"character":"行","pinyin":["xíng"]\n', encoding="utf-8")
        with self.assertRaisesRegex(PipelineError, "Invalid dictionary JSON line"):
            dictionary_index(path, {"行"})

    def test_duplicate_dictionary_json_key_is_pipeline_error(self):
        path = self.root / "dictionary.txt"
        path.write_text(
            '{"character":"行","character":"行","pinyin":[]}\n', encoding="utf-8"
        )
        with self.assertRaisesRegex(PipelineError, "Invalid dictionary JSON line"):
            dictionary_index(path, {"行"})

    def test_invalid_utf8_source_is_pipeline_error(self):
        path = self.root / "unihan.txt"
        path.write_bytes(b"# valid first line\nU+884C\tkMandarin\t\xff\xfe\n")
        with self.assertRaisesRegex(PipelineError, "must be valid UTF-8"):
            unihan_index([path], {"行"})
        path.write_bytes(b"\xff\xfe\n")
        with self.assertRaisesRegex(PipelineError, "must be valid UTF-8"):
            dictionary_index(path, {"行"})
