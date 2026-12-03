"""Synthetic fixtures only; never use private media or real vocabulary."""

import hashlib
import json
import shutil
import subprocess
import tempfile
import unittest
from dataclasses import asdict
from pathlib import Path

from laoban_pipeline.dataset import PipelineError, Vocabulary
from laoban_pipeline.media.hybrid.manifest import (
    classify,
    decode_mp3,
    inspect_manifest,
    ordinary_path,
    read_clip,
)


class HybridManifestTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.prepared = self.root / "prepared.json"
        self.manifest = self.root / "manifest.json"
        (self.root / "clips").mkdir()
        self.raw = b"synthetic-clip-not-a-real-mp3"
        self.digest = hashlib.sha256(self.raw).hexdigest()
        (self.root / "clips" / f"{self.digest}.mp3").write_bytes(self.raw)
        self.records = [
            Vocabulary("001", 1, "行", "xíng", "Đi", ""),
            Vocabulary("002", 2, "行", "háng", "Hàng", ""),
        ]
        self.prepared.write_text(
            json.dumps(
                {
                    "schemaVersion": "prepared-1",
                    "sourceChecksum": "a" * 64,
                    "records": [asdict(row) for row in self.records],
                    "diagnostics": [],
                }
            ),
            encoding="utf-8",
        )
        self.rows = [
            {
                "request": {
                    "id": row.source_id,
                    "hanzi": row.hanzi,
                    "pinyin": row.pinyin,
                },
                "downloadStatus": "DOWNLOADED",
                "selected": {"provider": "AUDIO_CMN", "blob": "b" * 40},
                "sha256": self.digest,
                "file": f"clips/{self.digest}.mp3",
            }
            for row in self.records
        ]

    def inspect(self, mode="raw"):
        self.manifest.write_text(
            json.dumps(
                {
                    "schemaVersion": "native-audio-merged-1",
                    "publicationApproved": False,
                    "items": self.rows,
                }
            ),
            encoding="utf-8",
        )
        return inspect_manifest(
            self.prepared, self.manifest, mode, decoder=lambda raw: None
        )

    def test_exact_identity_and_deduplicated_bytes(self):
        report = self.inspect()
        self.assertTrue(report["valid"])
        self.assertEqual(report["native"], 2)
        self.assertEqual(report["uniqueClips"], 1)
        self.assertEqual([row["sourceId"] for row in report["items"]], ["001", "002"])
        self.assertEqual(report["items"][0]["rightsStatus"], "PENDING")

    def test_hashed_mode_is_explicit(self):
        for row in self.rows:
            request = row["request"]
            request["id"] = hashlib.sha256(request["id"].encode()).hexdigest()
        self.assertFalse(self.inspect()["valid"])
        self.assertTrue(self.inspect("hashed")["valid"])

    def test_wrong_reading_duplicate_and_missing(self):
        self.rows[0]["request"]["pinyin"] = "háng"
        self.rows[1]["request"]["id"] = "001"
        report = self.inspect()
        self.assertFalse(report["valid"])
        self.assertEqual(len(report["errors"]), 3)

    def test_bad_paths_and_digest(self):
        self.rows[0]["file"] = "../other.mp3"
        self.rows[1]["sha256"] = "c" * 64
        self.assertFalse(self.inspect()["valid"])
        with self.assertRaises(PipelineError):
            read_clip(self.root, "../other.mp3", self.digest)
        with self.assertRaises(PipelineError):
            ordinary_path(self.root / "clips", directory=False)

    def test_changed_clip_is_rejected(self):
        (self.root / "clips" / f"{self.digest}.mp3").write_bytes(b"changed")
        self.assertFalse(self.inspect()["valid"])

    def test_symlink_is_rejected(self):
        link = self.root / "redirect"
        try:
            link.symlink_to(self.root / "clips", target_is_directory=True)
        except OSError:
            self.skipTest("Symlink creation unavailable")
        with self.assertRaises(PipelineError):
            ordinary_path(link, directory=True)

    def test_invalid_unicode_and_nonfinite_provenance_are_rejected(self):
        for metadata in (
            {"bad": "\u0000"},
            {"bad": "\ud800"},
        ):
            with self.subTest(metadata=repr(metadata)):
                self.rows[0]["sourceMetadata"] = metadata
                self.assertFalse(self.inspect()["valid"])
        with self.assertRaises(PipelineError):
            classify(
                {
                    "selected": {"provider": "AUDIO_CMN", "blob": "b" * 40},
                    "sourceMetadata": {"bad": float("inf")},
                }
            )

    def test_provenance_classification(self):
        row = {
            "audioSourceType": "TTS",
            "selected": {"provider": "KOKORO_TTS", "speaker": "zf_001", "speed": 0.8},
            "sourceMetadata": {"provider": {"voiceId": "zf_001", "speed": 0.8}},
        }
        self.assertEqual(classify(row)[0], "TTS")
        row["audioSourceType"] = "NATIVE"
        with self.assertRaises(PipelineError):
            classify(row)
        with self.assertRaises(PipelineError):
            classify({"selected": {"provider": "UNKNOWN", "filename": "x"}})

    @unittest.skipUnless(
        shutil.which("ffmpeg") and shutil.which("ffprobe"), "FFmpeg required"
    )
    def test_real_decode_without_modifying_input(self):
        clip = self.root / "fixture.mp3"
        subprocess.run(
            [
                "ffmpeg",
                "-v",
                "error",
                "-f",
                "lavfi",
                "-i",
                "sine=frequency=500:duration=0.3",
                str(clip),
            ],
            check=True,
            capture_output=True,
            timeout=30,
        )
        raw = clip.read_bytes()
        decode_mp3(raw)
        self.assertEqual(clip.read_bytes(), raw)
        with self.assertRaises(PipelineError):
            decode_mp3(b"not mp3")
