"""Real local encoder test using a synthetic tone, not a TTS quality test."""

import array
import math
import tempfile
import unittest
import wave
from pathlib import Path

from laoban_pipeline.dataset import PipelineError
from laoban_pipeline.media.audio.encoding import Mp3Encoder


class AudioEncodingTests(unittest.TestCase):
    def test_real_ffmpeg_encodes_and_decodes_non_silent_pcm(self):
        with tempfile.TemporaryDirectory() as folder:
            wav = Path(folder) / "test.wav"
            mp3 = Path(folder) / "test.mp3"
            samples = array.array(
                "h",
                (
                    int(5000 * math.sin(2 * math.pi * 440 * i / 24000))
                    for i in range(24000)
                ),
            )
            import sys

            if sys.byteorder != "little":
                samples.byteswap()
            with wave.open(str(wav), "wb") as stream:
                stream.setnchannels(1)
                stream.setsampwidth(2)
                stream.setframerate(24000)
                stream.writeframes(samples.tobytes())
            encoder = Mp3Encoder()
            metrics = encoder.encode(wav, mp3)
            self.assertAlmostEqual(1.0, metrics.duration_seconds, delta=0.15)
            self.assertGreater(metrics.size_bytes, 0)
            mp3.write_bytes(b"not an mp3")
            with self.assertRaises(PipelineError):
                encoder.validate(mp3)
