import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator

schema = json.loads(Path(sys.argv[1]).read_text())
row = json.loads(Path(sys.argv[2]).read_text())
v = Draft202012Validator(
    {"$defs": schema["$defs"], "$ref": "#/$defs/CatalogAudioTuple"}
)
v.validate(row)
assert (
    row["position"] is None and row["altText"] is None and row["strokeVersion"] is None
)
for patch in (
    {"position": 0},
    {"reading": None},
    {"locale": None},
    {"sizeBytes": 2097153},
):
    assert not v.is_valid({**row, **patch})
print(json.dumps({"status": "PASS", "realPostgresAudioTuple": 1, "negative": 4}))
