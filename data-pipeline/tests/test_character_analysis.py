import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.character_analysis import analyze
from laoban_pipeline.cli import main
from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.prepare import prepare


class CharacterAnalysisTests(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        self.source = self.root / "source.json"
        self.prepared = self.root / "prepared.json"
        self.source.write_text(
            json.dumps(
                [
                    {
                        "id": "001",
                        "hanzi": "妈妈",
                        "pinyin": "māma",
                        "meaning_vi": "Mẹ",
                    },
                    {
                        "id": "002",
                        "hanzi": "银行",
                        "pinyin": "yínháng",
                        "meaning_vi": "NH",
                    },
                    {
                        "id": "003",
                        "hanzi": "行走",
                        "pinyin": "xíngzǒu",
                        "meaning_vi": "Đi",
                    },
                ]
            ),
            encoding="utf-8",
        )
        prepare(self.source, self.prepared)

    def test_repeat_context_and_determinism(self):
        report = analyze(self.prepared)
        self.assertEqual(report, analyze(self.prepared))
        self.assertEqual(3, report["wordCount"])
        self.assertEqual(4, report["uniqueCharacterCount"])
        self.assertEqual(6, report["hanOccurrenceCount"])
        chars = {item["hanzi"]: item for item in report["characters"]}
        self.assertEqual([0, 1], [o["position"] for o in chars["妈"]["occurrences"]])
        self.assertEqual("001", chars["妈"]["occurrences"][0]["sourceId"])
        self.assertEqual(
            ["yínháng", "xíngzǒu"],
            [o["wordPinyin"] for o in chars["行"]["occurrences"]],
        )
        self.assertTrue(
            all(
                o["readingStatus"] == "NEEDS_REVIEW" for o in chars["行"]["occurrences"]
            )
        )

    def test_cli_is_offline_and_refuses_existing_output(self):
        output = self.root / "out"
        args = [
            "character",
            "extract",
            "--input",
            str(self.prepared),
            "--output",
            str(output),
        ]
        with patch("laoban_pipeline.cli.BackendClient") as client:
            self.assertEqual(0, main(args))
            self.assertEqual(1, main(args))
            client.assert_not_called()
        self.assertTrue((output / "inventory.json").is_file())

    def test_invalid_prepared_fails(self):
        self.prepared.write_text("{}", encoding="utf-8")
        with self.assertRaises(PipelineError):
            analyze(self.prepared)
