"""Apply operator-reviewed topic assignments, not inferred translations."""

import re
from dataclasses import replace
from pathlib import Path

from .dataset import Dataset, Diagnostic, PipelineError
from .reader import read_json

TOPIC_CODE = re.compile(r"[A-Z0-9_]{2,32}")


def load_assignments(path: Path) -> dict[str, tuple[str, ...]]:
    _, value = read_json(path)
    if not isinstance(value, dict):
        raise PipelineError("Topic assignments must be a source ID to codes object")
    assignments = {}
    for source_id, codes in value.items():
        if not isinstance(codes, list) or len(codes) > 50:
            raise PipelineError("Each assignment must contain up to 50 topic codes")
        if any(
            not isinstance(code, str) or not TOPIC_CODE.fullmatch(code)
            for code in codes
        ):
            raise PipelineError("Invalid topic code")
        if len(set(codes)) != len(codes):
            raise PipelineError("Duplicate topic code in assignment")
        assignments[source_id] = tuple(codes)
    return assignments


def classify(dataset: Dataset, assignments: dict[str, tuple[str, ...]]) -> Dataset:
    unknown = set(assignments) - {record.source_id for record in dataset.records}
    if unknown:
        raise PipelineError("Topic mapping contains unknown or invalid source IDs")

    diagnostics = list(dataset.diagnostics)
    records = []
    for record in dataset.records:
        codes = assignments.get(record.source_id, ())
        records.append(replace(record, topic_codes=codes))
        if record.source_id not in assignments:
            diagnostics.append(
                Diagnostic(
                    record.source_id,
                    record.source_row,
                    "topicCodes",
                    "TOPIC_UNCLASSIFIED",
                    "Review topic assignment or approve an empty assignment",
                    "WARNING",
                )
            )
    return Dataset(dataset.checksum, tuple(records), tuple(diagnostics))
