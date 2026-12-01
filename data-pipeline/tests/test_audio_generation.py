import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio.encoding import AudioMetrics, check_samples
from laoban_pipeline.media.audio.generator import generate_batch
from laoban_pipeline.media.audio.models import AudioRequest, SynthesisResult


class AudioGenerationTests(unittest.TestCase):
    def test_cache_resumes_and_regenerates_corrupted_file(self):
        provider = Mock()
        provider.fingerprint.return_value = {"revision": "test"}
        provider.generate.return_value = SynthesisResult("phones", "EXPLICIT_PHONEMES")
        encoder = Mock()
        encoder.fingerprint.return_value = {"format": "test"}
        metrics = AudioMetrics(1.0, -20.0, 0.0, 0.0, 4)

        def encode(wav, mp3):
            mp3.write_bytes(b"test")
            return metrics

        encoder.encode.side_effect = encode
        encoder.validate.return_value = metrics
        requests = [AudioRequest("a", "行", "háng", phonemes="phones")]
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            first = generate_batch(requests, provider, encoder, root)
            second = generate_batch(requests, provider, encoder, root)
            self.assertEqual(1, provider.generate.call_count)
            self.assertFalse(first["items"][0]["cacheHit"])
            self.assertTrue(second["items"][0]["cacheHit"])
            self.assertFalse(second["publicationApproved"])
            (root / first["items"][0]["file"]).write_bytes(b"corrupt")
            third = generate_batch(requests, provider, encoder, root)
            self.assertEqual(2, provider.generate.call_count)
            self.assertFalse(third["items"][0]["cacheHit"])
            self.assertEqual("PENDING_REVIEW", third["items"][0]["qualityStatus"])

    def test_reject_silence(self):
        with self.assertRaises(PipelineError):
            check_samples(bytes(24000 * 2), 48000)
