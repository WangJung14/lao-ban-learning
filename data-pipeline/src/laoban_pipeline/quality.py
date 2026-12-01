"""Local quality checks and validation against the repository contract."""

import unicodedata
from pathlib import Path

from jsonschema import Draft202012Validator, FormatChecker

from .characters import HAN
from .dataset import Diagnostic, PipelineError, Vocabulary
from .reader import read_json

DEFAULT_SCHEMA = (
    Path(__file__).resolve().parents[3]
    / "contracts"
    / "schemas"
    / "content-import.schema.json"
)


def utf16_length(value: str) -> int:
    return len(value.encode("utf-16-le")) // 2


def validate_record(record: Vocabulary) -> list[Diagnostic]:
    issues = []
    fields = {
        "hanzi": (record.hanzi, 100, True),
        "pinyin": (record.pinyin, 300, True),
        "meaning_vi": (record.meaning_vi, 2000, True),
        "meaning_en": (record.meaning_en, 2000, False),
    }
    for field, (value, maximum, required) in fields.items():
        invalid = (
            (required and not value.strip())
            or any(unicodedata.category(c) in {"Cc", "Cs"} for c in value)
        )
        if invalid or utf16_length(value) > maximum:
            issues.append(
                Diagnostic(
                    record.source_id,
                    record.source_row,
                    field,
                    "INVALID_TEXT",
                    "Missing, too long or invalid Unicode text",
                )
            )
    if not HAN.search(record.hanzi):
        issues.append(
            Diagnostic(
                record.source_id,
                record.source_row,
                "hanzi",
                "NO_HAN",
                "Hanzi must contain a Han character",
            )
        )
    normalized = unicodedata.normalize("NFD", record.pinyin)
    if not any(
        not char.isspace() and not unicodedata.category(char).startswith("M")
        for char in normalized
    ):
        issues.append(
            Diagnostic(
                record.source_id,
                record.source_row,
                "pinyin",
                "INVALID_PINYIN",
                "Pinyin must contain non-mark text",
            )
        )
    return issues


def require_valid_payload(payload: dict, schema_path: Path = DEFAULT_SCHEMA) -> None:
    _, schema = read_json(schema_path)
    Draft202012Validator.check_schema(schema)
    validator = Draft202012Validator(schema, format_checker=FormatChecker())
    error = next(validator.iter_errors(payload), None)
    if error is not None:
        location = ".".join(str(part) for part in error.absolute_path)
        raise PipelineError(f"Payload violates import schema at {location or 'root'}")
