"""Read-only character inventory derived from a validated prepared dataset."""

import hashlib
from pathlib import Path

from .characters import HAN, extract_characters
from .dataset import PipelineError
from .payloads import load_prepared
from .reader import read_json


def analyze(path: Path) -> dict:
    raw, _ = read_json(path)
    checksum, records, warnings = load_prepared(path)
    after, _ = read_json(path)
    if raw != after:
        raise PipelineError("Prepared dataset changed during extraction")
    words = {record.source_id: record for record in records}
    characters = extract_characters(records)
    for item in characters:
        item["unicode"] = f"U+{ord(item['hanzi']):04X}"
        item["occurrenceCount"] = len(item["occurrences"])
        for occurrence in item["occurrences"]:
            word = words[occurrence["sourceId"]]
            occurrence["wordPinyin"] = word.pinyin
            occurrence["readingStatus"] = "NEEDS_REVIEW"
    non_han = [
        {
            "sourceId": record.source_id,
            "sourceRow": record.source_row,
            "position": position,
            "character": char,
        }
        for record in records
        for position, char in enumerate(record.hanzi)
        if not HAN.fullmatch(char)
    ]
    return {
        "schemaVersion": "character-inventory-1",
        "sourceChecksum": checksum,
        "preparedChecksum": hashlib.sha256(raw).hexdigest(),
        "preparedWarnings": warnings,
        "wordCount": len(records),
        "uniqueCharacterCount": len(characters),
        "hanOccurrenceCount": sum(c["occurrenceCount"] for c in characters),
        "nonHanOccurrences": non_han,
        "wordsWithoutHan": [
            r.source_id for r in records if not any(HAN.fullmatch(c) for c in r.hanzi)
        ],
        "characters": characters,
    }
