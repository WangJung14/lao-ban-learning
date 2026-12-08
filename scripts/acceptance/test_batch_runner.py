import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from batch_runner import (
    REGISTER,
    build_report,
    check_register,
    verify_object,
    write_report,
)


class RunnerTest(unittest.TestCase):
    def test_register(self):
        data = json.loads(REGISTER.read_text(encoding="utf-8"))
        result = check_register(data)
        self.assertEqual(result["approved"], 14)
        self.assertEqual(len(result["gates"]), 9)
        data["decisions"][0]["status"] = "PENDING"
        with self.assertRaisesRegex(ValueError, "PRODUCT_APPROVAL"):
            check_register(data)

    def test_missing_inputs_never_pass(self):
        args = SimpleNamespace(
            source=None,
            audio_report=None,
            character_report=None,
            media_root=None,
            archive=None,
            archive_sha256=None,
            integration_worktree=None,
            release_id=None,
            content_digest=None,
            research_tests=False,
        )
        with (
            patch("batch_runner.git_value", side_effect=["a" * 40, ""]),
            patch(
                "batch_runner.run_command",
                return_value=(0, "a2c22b28cd17826fa5d71565a3f5b8c2d0386509"),
            ),
        ):
            report = build_report(args)
        self.assertEqual(report["acceptance"], "HOLD")
        states = {x["check"]: x["status"] for x in report["checks"]}
        self.assertEqual(states["integration-topology"], "BLOCKED")
        self.assertEqual(states["integration-checkout"], "BLOCKED")
        self.assertEqual(states["raw-source"], "BLOCKED")
        self.assertEqual(states["media-bytes"], "BLOCKED")
        self.assertEqual(states["offline-archive"], "BLOCKED")
        self.assertEqual(states["independent-review"], "NOT_RUN")

    def test_storage_hash_and_size(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            raw = b"synthetic-audio-not-a-real-mp3"
            digest = hashlib.sha256(raw).hexdigest()
            path = root / "audio" / digest[:2] / (digest + ".mp3")
            path.parent.mkdir(parents=True)
            path.write_bytes(raw)
            self.assertEqual(verify_object(root, "audio", digest, len(raw)), len(raw))
            with self.assertRaisesRegex(ValueError, "MEDIA_DECLARED_SIZE"):
                verify_object(root, "audio", digest, 2)
            path.write_bytes(b"x" * len(raw))
            with self.assertRaisesRegex(ValueError, "MEDIA_HASH"):
                verify_object(root, "audio", digest, len(raw))
            with self.assertRaisesRegex(ValueError, "MEDIA_DIGEST"):
                verify_object(root, "audio", "../escape")

    def test_symlink_rejected(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            raw = b"fixture"
            digest = hashlib.sha256(raw).hexdigest()
            target = root / "target"
            target.write_bytes(raw)
            path = root / "strokes" / digest[:2] / (digest + ".json")
            path.parent.mkdir(parents=True)
            try:
                path.symlink_to(target)
            except OSError:
                self.skipTest("Symlink permission unavailable")
            with self.assertRaisesRegex(ValueError, "SYMLINK|REPARSE_POINT"):
                verify_object(root, "strokes", digest)

    def test_never_overwrites(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "result.json"
            write_report(path, {"acceptance": "HOLD"})
            with self.assertRaises(FileExistsError):
                write_report(path, {"acceptance": "GO"})
            self.assertEqual(json.loads(path.read_text())["acceptance"], "HOLD")


if __name__ == "__main__":
    unittest.main()
