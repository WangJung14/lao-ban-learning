import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.cli import main

ID = "00000000-0000-4000-8000-000000000001"


class CliTests(unittest.TestCase):
    def test_prepare_validate_and_dry_run_never_connect(self):
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "source.json"
            output = Path(folder) / "prepared.json"
            source.write_text(
                json.dumps(
                    [{"id": 1, "hanzi": "你", "pinyin": "nǐ", "meaning_vi": "Bạn"}]
                ),
                encoding="utf-8",
            )
            with patch("laoban_pipeline.cli.BackendClient") as client:
                self.assertEqual(
                    0,
                    main(["prepare", "--input", str(source), "--output", str(output)]),
                )
                self.assertEqual(0, main(["validate", str(output)]))
                self.assertEqual(
                    0,
                    main(
                        [
                            "import",
                            "--input",
                            str(output),
                            "--level-id",
                            ID,
                            "--draft-id",
                            ID,
                            "--source",
                            "demo",
                            "--license-reference",
                            "synthetic",
                            "--dry-run",
                        ]
                    ),
                )
                client.assert_not_called()

    def test_prepare_cannot_overwrite_source(self):
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "source.json"
            source.write_text("[]", encoding="utf-8")
            self.assertEqual(
                1, main(["prepare", "--input", str(source), "--output", str(source)])
            )
            self.assertEqual("[]", source.read_text(encoding="utf-8"))
