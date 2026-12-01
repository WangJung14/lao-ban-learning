from typing import Protocol


class TtsProvider(Protocol):
    """A future provider returns audio bytes for an approved voice and pronunciation."""

    def synthesize(self, text: str, pinyin: str, voice_id: str) -> bytes: ...
