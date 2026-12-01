"""Validated inputs for local audio generation."""

import re
import unicodedata
from dataclasses import dataclass
from pathlib import Path
from typing import Protocol

from laoban_pipeline.dataset import PipelineError

CASE_ID = re.compile(r"[A-Za-z0-9_-]{1,64}")
SAMPLE_RATE = 24000


@dataclass(frozen=True)
class AudioRequest:
    id: str
    hanzi: str
    pinyin: str
    category: str = "vocabulary"
    phonemes: str | None = None

    def __post_init__(self):
        if not isinstance(self.id, str) or not CASE_ID.fullmatch(self.id):
            raise PipelineError("Invalid audio request ID")
        for name, maximum in (("hanzi", 100), ("pinyin", 300), ("category", 50)):
            value = getattr(self, name)
            if (
                not isinstance(value, str)
                or not value.strip()
                or len(value) > maximum
                or any(unicodedata.category(c) in {"Cc", "Cs"} for c in value)
            ):
                raise PipelineError(f"Invalid audio request {name}")
            object.__setattr__(self, name, unicodedata.normalize("NFC", value.strip()))
        if self.phonemes is not None:
            if (
                not isinstance(self.phonemes, str)
                or not self.phonemes.strip()
                or len(self.phonemes) > 510
                or any(
                    unicodedata.category(c) in {"Cc", "Cs"} for c in self.phonemes
                )
            ):
                raise PipelineError("Invalid explicit phoneme sequence")


@dataclass(frozen=True)
class SynthesisResult:
    phonemes: str
    pronunciation_mode: str


class AudioProvider(Protocol):
    def fingerprint(self) -> dict:
        """Describe the exact provider configuration used for caching."""
        ...

    def generate(self, request: AudioRequest, destination: Path) -> SynthesisResult:
        """Write 24 kHz mono WAV; never claim linguistic approval."""
        ...
