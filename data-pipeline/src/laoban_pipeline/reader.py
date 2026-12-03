"""Read private UTF-8 JSON without silently dropping invalid records."""

import hashlib
import json
import unicodedata
from pathlib import Path

from .dataset import Dataset, Diagnostic, PipelineError, Vocabulary

MAX_SOURCE_BYTES = 50 * 1024 * 1024
MAX_SOURCE_ROWS = 100_000


def unique_object(pairs: list[tuple[str, object]]) -> dict:
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON key")
        result[key] = value
    return result


def reject_constant(value: str) -> None:
    raise ValueError("Non-finite JSON number")


def read_json(path: Path) -> tuple[bytes, object]:
    try:
        with path.open("rb") as stream:
            raw = stream.read(MAX_SOURCE_BYTES + 1)
        if len(raw) > MAX_SOURCE_BYTES:
            raise PipelineError("Source file exceeds 50 MiB")
        data = json.loads(
            raw.decode("utf-8-sig"),
            object_pairs_hook=unique_object,
            parse_constant=reject_constant,
        )
    except (OSError, ValueError, RecursionError):
        raise PipelineError("Cannot read valid UTF-8 JSON") from None
    return raw, data


def read_dataset(path: Path) -> Dataset:
    raw, data = read_json(path)
    if not isinstance(data, list) or not 1 <= len(data) <= MAX_SOURCE_ROWS:
        raise PipelineError("Source must contain 1–100000 JSON rows")

    records = []
    diagnostics = []
    seen = set()
    for number, row in enumerate(data, start=1):
        source_id = str(number)
        if isinstance(row, dict):
            value = row.get("id")
            if valid_source_id(value):
                source_id = str(value).strip()
        try:
            record = parse_row(row, number, source_id)
            if record.source_id in seen:
                raise PipelineError("Duplicate source ID")
            seen.add(record.source_id)
            records.append(record)
        except PipelineError as exc:
            diagnostics.append(
                Diagnostic(source_id, number, "item", "INVALID_ROW", str(exc))
            )
    return Dataset(
        hashlib.sha256(raw).hexdigest(),
        tuple(records),
        tuple(diagnostics),
    )


def valid_source_id(value: object) -> bool:
    if type(value) not in (str, int):
        return False
    text = str(value).strip()
    return bool(text) and not any(
        unicodedata.category(char) in {"Cc", "Cs"} for char in text
    )


def parse_row(row: object, number: int, source_id: str) -> Vocabulary:
    if not isinstance(row, dict):
        raise PipelineError("Expected an object")
    value = row.get("id")
    if not valid_source_id(value):
        raise PipelineError("Source ID must be nonblank safe text or an integer")
    fields = ("hanzi", "pinyin", "meaning_vi")
    for field in fields:
        if not isinstance(row.get(field), str) or not row[field].strip():
            raise PipelineError(f"{field} must be nonblank text")
    english = row.get("meaning_en")
    if english is not None and not isinstance(english, str):
        raise PipelineError("meaning_en must be text")
    return Vocabulary(
        source_id,
        number,
        row["hanzi"],
        row["pinyin"],
        row["meaning_vi"],
        english or "",
    )
