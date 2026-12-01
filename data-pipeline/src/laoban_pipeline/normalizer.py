"""Normalize formatting without changing translations or tone marks."""

import re
import unicodedata
from dataclasses import replace

from .dataset import Dataset, Diagnostic, PipelineError, Vocabulary


def normalize_text(value: str, *, meaning: bool = False) -> str:
    value = unicodedata.normalize("NFC", value)
    for char in value:
        if unicodedata.category(char) in {"Cc", "Cs"} and char not in "\r\n\t":
            raise PipelineError("Unsupported control character")
    value = value.strip()
    if meaning:
        value = re.sub(r"\s*(?:\r\n|\r|\n)+\s*", "; ", value)
    return " ".join(value.split())


def normalize_record(record: Vocabulary) -> Vocabulary:
    return replace(
        record,
        hanzi=normalize_text(record.hanzi),
        pinyin=normalize_text(record.pinyin),
        meaning_vi=normalize_text(record.meaning_vi, meaning=True),
        meaning_en=normalize_text(record.meaning_en, meaning=True),
    )


def normalize_dataset(dataset: Dataset) -> Dataset:
    records = []
    diagnostics = list(dataset.diagnostics)
    for record in dataset.records:
        try:
            records.append(normalize_record(record))
        except PipelineError as exc:
            diagnostics.append(
                Diagnostic(
                    record.source_id,
                    record.source_row,
                    "item",
                    "INVALID_UNICODE",
                    str(exc),
                )
            )
    return Dataset(dataset.checksum, tuple(records), tuple(diagnostics))
