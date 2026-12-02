"""Synthetic tests: no model downloads or audio synthesis required."""

import hashlib
import json
import tempfile
import unittest
from dataclasses import asdict
from pathlib import Path
from unittest.mock import patch

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio import tts_fallback as tts
from laoban_pipeline.media.audio.kokoro_provider import KokoroProvider
from laoban_pipeline.media.audio.models import AudioRequest


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")


class TtsFallbackTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.base = self.root / "native" / "manifest.json"
        self.native_request = asdict(AudioRequest("1", "你好", "nǐ hǎo"))
        self.missing_request = asdict(AudioRequest("2", "再见", "zài jiàn"))
        self.failed_request = asdict(AudioRequest("3", "谢谢", "xiè xie"))
        self.audio = b"synthetic native fixture"
        self.sha = hashlib.sha256(self.audio).hexdigest()
        path = self.base.parent / "clips" / (self.sha + ".mp3")
        path.parent.mkdir(parents=True)
        path.write_bytes(self.audio)
        write_json(
            self.base,
            {
                "schemaVersion": tts.v4.BASE_SCHEMA,
                "items": [
                    {
                        "request": self.native_request,
                        "downloadStatus": "DOWNLOADED",
                        "pipelineVersion": 1,
                        "sha256": self.sha,
                        "file": f"clips/{self.sha}.mp3",
                    },
                    {"request": self.missing_request, "downloadStatus": "MISSING"},
                    {"request": self.failed_request, "downloadStatus": "FAILED"},
                ],
            },
        )
        self.before = self.base.read_bytes()

    def fake_generate(self, requests, provider, encoder, engine):
        self.assertEqual([r.id for r in requests], ["2", "3"][: len(requests)])
        audio = b"synthetic generated fixture"
        sha = hashlib.sha256(audio).hexdigest()
        clip = engine / "clips" / (sha + ".mp3")
        clip.parent.mkdir(parents=True, exist_ok=True)
        clip.write_bytes(audio)
        return {
            "configuration": {"provider": {"voiceId": "zf_001", "speed": 0.8}},
            "items": [
                {
                    "request": asdict(req),
                    "generationStatus": "GENERATED",
                    "file": f"clips/{sha}.mp3",
                    "sha256": sha,
                    "metrics": {},
                    "phonemes": "fixture",
                    "pronunciationMode": "AUTO_G2P",
                }
                for req in requests
            ],
        }

    def test_only_unresolved_requests(self):
        self.assertEqual([r.id for r in tts.unresolved(self.base)], ["2", "3"])

    def test_sample_cannot_merge(self):
        output = self.root / "sample"
        with patch.object(tts, "generate_batch", side_effect=self.fake_generate):
            result = tts.supplement(self.base, output, None, None, limit=1)
        self.assertTrue(result["sampleOnly"])
        self.assertEqual(result["downloaded"], 1)
        with self.assertRaises(ValueError):
            tts.merge(self.base, output / "manifest.json", self.root / "final")

    def test_full_generation_merge_preserves_native(self):
        output = self.root / "tts"
        with patch.object(tts, "generate_batch", side_effect=self.fake_generate):
            result = tts.supplement(self.base, output, None, None)
        self.assertEqual(result["downloaded"], 2)
        self.assertTrue(all(row["audioSourceType"] == "TTS" for row in result["items"]))
        final = self.root / "final"
        tts.merge(self.base, output / "manifest.json", final)
        merged = tts.v3.read(final / "manifest.json")
        self.assertEqual(merged["downloaded"], 3)
        self.assertEqual(merged["items"][0]["sha256"], self.sha)
        self.assertEqual(merged["items"][0]["pipelineVersion"], 1)
        self.assertEqual(merged["items"][1]["pipelineVersion"], 5)
        self.assertFalse(merged["publicationApproved"])
        self.assertEqual(self.base.read_bytes(), self.before)

    def test_invalid_speed_rejected_before_loading_model(self):
        for speed in (0, 1.5, float("nan")):
            with self.assertRaises(PipelineError):
                KokoroProvider(speed=speed)

    def test_refuse_base_output(self):
        with self.assertRaises(ValueError):
            tts.supplement(self.base, self.base.parent, None, None)


if __name__ == "__main__":
    unittest.main()
