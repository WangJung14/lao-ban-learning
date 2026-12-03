"""Compose pure processing stages and save reviewed artifacts."""

from dataclasses import asdict
from pathlib import Path

from .characters import extract_characters
from .classification import classify, load_assignments
from .dataset import Dataset
from .deduplication import find_duplicates
from .normalizer import normalize_dataset
from .quality import validate_record
from .reader import read_dataset
from .reports import write_json, write_quality_report


def prepare(source: Path, output: Path, topics: Path | None = None) -> Dataset:
    dataset = normalize_dataset(read_dataset(source))
    dataset = classify(dataset, load_assignments(topics) if topics else {})
    diagnostics = list(dataset.diagnostics)
    diagnostics.extend(find_duplicates(dataset.records))
    for record in dataset.records:
        diagnostics.extend(validate_record(record))
    result = Dataset(dataset.checksum, dataset.records, tuple(diagnostics))

    folder = output.parent / (output.stem + "-reports")
    write_quality_report(folder, result)
    write_json(folder / "characters.json", extract_characters(result.records))
    write_json(
        output,
        {
            "schemaVersion": "prepared-1",
            "sourceChecksum": result.checksum,
            "records": [asdict(record) for record in result.records],
            "diagnostics": [asdict(issue) for issue in result.diagnostics],
        },
    )
    return result
