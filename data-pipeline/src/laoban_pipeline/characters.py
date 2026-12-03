"""Extract Unicode Han code points and preserve every occurrence."""

from collections import defaultdict

import regex

from .dataset import Vocabulary

HAN = regex.compile(r"\p{Script=Han}")


def extract_characters(records: tuple[Vocabulary, ...]) -> list[dict]:
    occurrences = defaultdict(list)
    for record in records:
        for position, char in enumerate(record.hanzi):
            if HAN.fullmatch(char):
                occurrences[char].append(
                    {
                        "sourceId": record.source_id,
                        "sourceRow": record.source_row,
                        "position": position,
                        "word": record.hanzi,
                    }
                )
    return [
        {
            "hanzi": char,
            "occurrences": positions,
            "enrichmentStatus": "PENDING",
        }
        for char, positions in sorted(occurrences.items())
    ]
