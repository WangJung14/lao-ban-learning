import argparse
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.hybrid.cli import (
    add_hybrid_commands,
    hybrid_command,
    report_directory,
)


class HybridCliTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.data = self.root / "data"
        self.data.mkdir()
        self.prepared = self.data / "prepared.json"
        self.manifest = self.data / "manifest.json"
        self.prepared.touch()
        self.manifest.touch()

    def test_report_directory_cannot_overwrite_or_write_into_inputs(self):
        with self.assertRaises(PipelineError):
            report_directory(self.data / "report", self.prepared, self.manifest)
        output = self.root / "report"
        self.assertEqual(report_directory(output, self.prepared), output)
        with self.assertRaises(FileExistsError):
            report_directory(output, self.prepared)

    def test_offline_validation_never_opens_backend(self):
        parser = argparse.ArgumentParser()
        add_hybrid_commands(parser.add_subparsers(required=True))
        args = parser.parse_args(
            [
                "hybrid",
                "validate",
                "--prepared",
                str(self.prepared),
                "--manifest",
                str(self.manifest),
                "--id-mode",
                "raw",
                "--output",
                str(self.root / "report"),
            ]
        )
        report = {
            "valid": True,
            "validAudio": 1,
            "totalVocabulary": 1,
            "native": 1,
            "tts": 0,
            "errors": [],
        }
        module = "laoban_pipeline.media.hybrid.cli"
        with (
            patch(module + ".inspect_manifest", return_value=report),
            patch(module + ".BackendClient") as client,
        ):
            self.assertEqual(hybrid_command(args), 0)
        client.assert_not_called()
        self.assertTrue((args.output / "validation.json").is_file())
