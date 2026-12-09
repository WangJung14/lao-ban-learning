"""Standard shape validation only; closure/NFC/raw transport and semantic rights remain separate."""

import json
from pathlib import Path
from jsonschema import Draft202012Validator

root = Path(__file__).resolve().parent
schema = json.loads((root / "core-candidate.schema.json").read_text(encoding="utf-8"))
Draft202012Validator.check_schema(schema)
cases = json.loads((root / "contract-vectors.json").read_text(encoding="utf-8"))[
    "fixtures"
]
for case in cases:
    # Preserve root definitions and validate selected entry point.
    selected = dict(schema)
    selected["$ref"] = "#/$defs/" + case["def"]
    errors = list(Draft202012Validator(selected).iter_errors(case["input"]))
    assert bool(errors) == (case["expected"] == "SHAPE"), (case["name"], errors)
print(
    json.dumps(
        {
            "validator": "Draft202012Validator",
            "shape_cases": len(cases),
            "status": "MATCH",
            "closure_not_validated": True,
        }
    )
)
