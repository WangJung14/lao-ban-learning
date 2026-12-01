"""Foundation validation of raw vocabulary input, not a final catalog contract."""

import argparse
import json
import unicodedata
from pathlib import Path


def validate(rows: object) -> list[str]:
    if not isinstance(rows, list):
        return ["Root must be an array"]
    issues = []
    seen = set()
    for i, row in enumerate(rows):
        if not isinstance(row, dict):
            issues.append(f"Row {i}: expected object")
            continue
        required = ("hanzi", "pinyin", "meaning_vi")
        if any(not isinstance(row.get(k), str) or not row[k].strip() for k in required):
            issues.append(f"Row {i}: missing required text")
            continue
        key = tuple(
            unicodedata.normalize("NFC", row[k].strip()).casefold() for k in required
        )
        if key in seen:
            issues.append(f"Row {i}: exact duplicate candidate")
        seen.add(key)
    return issues


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("path", type=Path)
    args = parser.parse_args()
    try:
        issues = validate(json.loads(args.path.read_text(encoding="utf-8")))
    except (OSError, ValueError):
        parser.exit(2, "Unable to read valid UTF-8 JSON\n")
    if issues:
        parser.exit(1, "\n".join(issues) + "\n")
    print("Validation passed (structural checks only)")


if __name__ == "__main__":
    main()
