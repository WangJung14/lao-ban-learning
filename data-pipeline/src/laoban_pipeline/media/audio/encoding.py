"""Bounded FFmpeg encoding and technical validation (not pronunciation review)."""

import array
import math
import shutil
import subprocess
import wave
from dataclasses import dataclass
from pathlib import Path

from laoban_pipeline.dataset import PipelineError

from .models import SAMPLE_RATE

MAX_AUDIO_BYTES = 2 * 1024 * 1024
MAX_SECONDS = 30


@dataclass(frozen=True)
class AudioMetrics:
    duration_seconds: float
    rms_dbfs: float
    clipping_ratio: float
    silence_ratio: float
    size_bytes: int


def _run(arguments: list[str]) -> bytes:
    try:
        result = subprocess.run(
            arguments,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            timeout=60,
            check=True,
        )
    except (OSError, subprocess.SubprocessError):
        raise PipelineError("Audio encoder/decoder failed; check FFmpeg") from None
    return result.stdout


def check_samples(pcm: bytes, size_bytes: int) -> AudioMetrics:
    samples = array.array("h")
    if len(pcm) % 2:
        raise PipelineError("Invalid PCM samples")
    samples.frombytes(pcm)
    import sys

    if sys.byteorder != "little":
        samples.byteswap()
    count = len(samples)
    if not SAMPLE_RATE // 10 <= count <= SAMPLE_RATE * MAX_SECONDS:
        raise PipelineError("Audio duration outside 0.1–30 seconds")
    energy = sum(sample * sample for sample in samples) / count
    rms = 20 * math.log10(max(math.sqrt(energy) / 32768, 1e-12))
    clipping = sum(abs(sample) >= 32760 for sample in samples) / count
    silence = sum(abs(sample) < 100 for sample in samples) / count
    if rms < -45 or clipping > 0.01 or silence > 0.95:
        raise PipelineError("Audio is too quiet, clipped or excessively silent")
    return AudioMetrics(count / SAMPLE_RATE, rms, clipping, silence, size_bytes)


def validate_wav(path: Path) -> None:
    try:
        with wave.open(str(path), "rb") as stream:
            if (
                stream.getnchannels() != 1
                or stream.getsampwidth() != 2
                or stream.getframerate() != SAMPLE_RATE
                or stream.getnframes() > SAMPLE_RATE * MAX_SECONDS
            ):
                raise PipelineError("Expected bounded 24 kHz mono PCM16 WAV")
            pcm = stream.readframes(stream.getnframes())
            if len(pcm) != stream.getnframes() * 2:
                raise PipelineError("Truncated WAV")
            check_samples(pcm, path.stat().st_size)
    except (wave.Error, EOFError, OSError):
        raise PipelineError("Malformed WAV") from None


class Mp3Encoder:
    def __init__(self):
        ffmpeg = shutil.which("ffmpeg")
        if not ffmpeg:
            raise PipelineError("Install FFmpeg and add it to PATH")
        self._ffmpeg = ffmpeg
        self._version = _run([ffmpeg, "-version"]).decode().splitlines()[0]

    def fingerprint(self) -> dict:
        return {
            "encoder": self._version,
            "format": "mp3",
            "sampleRate": SAMPLE_RATE,
            "channels": 1,
            "bitrate": 48000,
            "validationVersion": 1,
        }

    def encode(self, wav: Path, mp3: Path) -> AudioMetrics:
        validate_wav(wav)
        _run(
            [
                self._ffmpeg,
                "-nostdin",
                "-v",
                "error",
                "-xerror",
                "-y",
                "-i",
                str(wav),
                "-map",
                "0:a:0",
                "-map_metadata",
                "-1",
                "-ac",
                "1",
                "-ar",
                str(SAMPLE_RATE),
                "-c:a",
                "libmp3lame",
                "-b:a",
                "48k",
                "-f",
                "mp3",
                str(mp3),
            ]
        )
        return self.validate(mp3)

    def validate(self, mp3: Path) -> AudioMetrics:
        size = mp3.stat().st_size
        if not 0 < size <= MAX_AUDIO_BYTES:
            raise PipelineError("MP3 size outside allowed limit")
        pcm = _run(
            [
                self._ffmpeg,
                "-nostdin",
                "-v",
                "error",
                "-xerror",
                "-f",
                "mp3",
                "-i",
                str(mp3),
                "-map",
                "0:a:0",
                "-t",
                str(MAX_SECONDS + 1),
                "-ac",
                "1",
                "-ar",
                str(SAMPLE_RATE),
                "-f",
                "s16le",
                "pipe:1",
            ]
        )
        return check_samples(pcm, size)
