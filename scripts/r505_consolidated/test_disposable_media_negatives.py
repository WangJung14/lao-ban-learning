"""Unit tests for disposable media integrity and NTFS junction negative verifier."""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from verify_disposable_media_negatives import run_disposable_media_negatives


class DisposableMediaNegativesTest(unittest.TestCase):
    def test_synthetic_fixture_rejects_tamper_missing_and_junction_or_symlink(
        self,
    ) -> None:
        report = run_disposable_media_negatives(source_media_root=None)
        self.assertTrue(report["allPassed"])
        self.assertTrue(report["disposableWorkspaceRemoved"])
        self.assertTrue(report["checks"]["validCopyAccepted"]["passed"])
        self.assertTrue(report["checks"]["oneByteTamperRejected"]["passed"])
        self.assertEqual(
            report["checks"]["oneByteTamperRejected"]["actualError"], "MEDIA_HASH"
        )
        self.assertTrue(report["checks"]["missingFileRejected"]["passed"])
        link_check = report["checks"]["reparseOrLinkRejectedByVerifier"]
        self.assertTrue(link_check["passed"])
        if os.name == "nt":
            self.assertEqual(link_check["mechanism"], "WINDOWS_NTFS_JUNCTION")
            self.assertTrue(link_check["windowsNtfsJunctionVerified"])
            self.assertIn(link_check["verifyObjectError"], ("REPARSE_POINT", "SYMLINK"))
        else:
            self.assertEqual(link_check["mechanism"], "POSIX_SYMLINK")
            self.assertFalse(link_check["windowsNtfsJunctionVerified"])
            self.assertEqual(link_check["verifyObjectError"], "SYMLINK")

    def test_read_only_source_copy_never_mutates_source_and_cli_exits_zero(
        self,
    ) -> None:
        script = (
            Path(__file__).resolve().parent / "verify_disposable_media_negatives.py"
        )
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            source_root = tmp_dir / "source-media"
            raw = b'{"synthetic":"read-only-source"}'
            digest = hashlib.sha256(raw).hexdigest()
            obj_path = source_root / "strokes" / digest[:2] / f"{digest}.json"
            obj_path.parent.mkdir(parents=True)
            obj_path.write_bytes(raw)
            out_path = tmp_dir / "report.json"

            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--source-media-root",
                    str(source_root),
                    "--output",
                    str(out_path),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            payload = json.loads(out_path.read_text(encoding="utf-8"))
            self.assertTrue(payload["allPassed"])
            self.assertTrue(payload["disposableWorkspaceRemoved"])
            self.assertEqual(payload["sampleOrigin"], "SOURCE_MEDIA_COPY_READ_ONLY")
            # Source directory and bytes MUST remain completely untouched.
            self.assertEqual(obj_path.read_bytes(), raw)


if __name__ == "__main__":
    unittest.main()
