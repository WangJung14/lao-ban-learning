"""Typed source records and diagnostics used throughout the pipeline."""

from dataclasses import dataclass


class PipelineError(Exception):
    """An actionable failure that is safe to report without credentials."""


@dataclass(frozen=True)
class Diagnostic:
    source_id: str
    source_row: int
    field: str
    code: str
    message: str
    severity: str = "ERROR"


@dataclass(frozen=True)
class Vocabulary:
    source_id: str
    source_row: int
    hanzi: str
    pinyin: str
    meaning_vi: str
    meaning_en: str = ""
    topic_codes: tuple[str, ...] = ()


@dataclass(frozen=True)
class Dataset:
    checksum: str
    records: tuple[Vocabulary, ...]
    diagnostics: tuple[Diagnostic, ...]
