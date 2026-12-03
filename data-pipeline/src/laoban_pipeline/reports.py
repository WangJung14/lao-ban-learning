"""Write local JSON and spreadsheet-safe CSV diagnostics."""

import csv
import json
import os
import tempfile
from dataclasses import asdict
from pathlib import Path

from .dataset import Dataset


def write_json(path: Path, value: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="w",
            encoding="utf-8",
            dir=path.parent,
            delete=False,
        ) as stream:
            temporary = Path(stream.name)
            json.dump(value, stream, ensure_ascii=False, indent=2, allow_nan=False)
            stream.write("\n")
        os.replace(temporary, path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def csv_safe(value: object) -> object:
    if isinstance(value, str) and value.lstrip().startswith(("=", "+", "-", "@")):
        return "'" + value
    return value


def write_quality_report(folder: Path, dataset: Dataset) -> None:
    errors = [issue for issue in dataset.diagnostics if issue.severity == "ERROR"]
    warnings = [issue for issue in dataset.diagnostics if issue.severity == "WARNING"]
    report = {
        "sourceChecksum": dataset.checksum,
        "validForReview": not errors,
        "records": len(dataset.records),
        "errorRows": len({issue.source_row for issue in errors}),
        "warningRows": len({issue.source_row for issue in warnings}),
        "diagnostics": [asdict(issue) for issue in dataset.diagnostics],
    }
    write_json(folder / "quality.json", report)
    with (folder / "quality.csv").open("w", encoding="utf-8-sig", newline="") as stream:
        fields = ["source_id", "source_row", "field", "code", "message", "severity"]
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        for issue in dataset.diagnostics:
            writer.writerow({key: csv_safe(val) for key, val in asdict(issue).items()})
