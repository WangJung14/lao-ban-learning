"""Detect exact candidates without conflating different readings."""

from .dataset import Diagnostic, Vocabulary


def duplicate_key(record: Vocabulary) -> tuple[str, str, str]:
    return (
        record.hanzi,
        "".join(record.pinyin.lower().split()),
        record.meaning_vi.lower(),
    )


def find_duplicates(records: tuple[Vocabulary, ...]) -> list[Diagnostic]:
    seen = {}
    issues = []
    for record in records:
        key = duplicate_key(record)
        if key in seen:
            issues.append(
                Diagnostic(
                    record.source_id,
                    record.source_row,
                    "item",
                    "EXACT_DUPLICATE",
                    f"Duplicate candidate of source row {seen[key]}",
                )
            )
        else:
            seen[key] = record.source_row
    return issues
