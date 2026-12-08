import hashlib
import json
from pathlib import Path
from jsonschema import Draft202012Validator, FormatChecker

HERE = Path(__file__).resolve().parent


def pairs(items):
    result = {}
    for key, value in items:
        if key in result:
            raise ValueError("duplicate property")
        result[key] = value
    return result


def load(name):
    return json.loads(
        (HERE / name).read_text(encoding="utf-8"), object_pairs_hook=pairs
    )


schema = load("core-candidate.schema.json")
Draft202012Validator.check_schema(schema)


def valid(kind, value):
    root = {"$defs": schema["$defs"], "$ref": "#/$defs/" + kind}
    return Draft202012Validator(root, format_checker=FormatChecker()).is_valid(value)


inv = load("inventory.json")["bases"]
assert all(valid("Syllable", {"base": base, "tone": 1}) for base in inv)
for invalid in ["biong", "jü", "huar", "ê", "ng"]:
    assert not valid("Syllable", {"base": invalid, "tone": 1})
assert not valid("Syllable", {"base": "ma", "tone": 5})
config = load("scheduler-config.json")["config"]
assert valid("SchedulerConfig", config)
assert not valid("SchedulerConfig", {**config, "weights": config["weights"][:-1]})
assert not valid("SchedulerConfig", {**config, "requestRetention": 0.9})
assert valid(
    "Apply",
    {
        "expectedDraftVersion": 1,
        "requestId": "00000000-0000-4000-8000-000000000001",
        "commands": [
            {
                "collection": "targets",
                "op": "REMOVE",
                "expected": {
                    "id": "00000000-0000-4000-8000-000000000002",
                    "revision": 1,
                },
            }
        ],
    },
)
assert not valid(
    "Apply",
    {
        "expectedDraftVersion": 1,
        "requestId": "00000000-0000-4000-8000-000000000001",
        "commands": [],
    },
)
try:
    json.loads('{"a":1,"a":2}', object_pairs_hook=pairs)
except ValueError:
    pass
else:
    raise AssertionError("duplicate key accepted")
# Restricted canonical config: ASCII keys, decimal strings, safe integers; not general JCS.
encoded = json.dumps(
    config, ensure_ascii=False, sort_keys=True, separators=(",", ":")
).encode()
print(
    json.dumps(
        {
            "status": "PASS",
            "inventory": len(inv),
            "configDigest": hashlib.sha256(encoded).hexdigest(),
            "weightsDigest": hashlib.sha256(
                json.dumps(config["weights"], separators=(",", ":")).encode()
            ).hexdigest(),
        }
    )
)

closure = load("closure-vectors.json")["cases"]
assert valid("CoreDefinitions", closure[0]["input"])
assert not valid(
    "CoreDefinitions", next(c["input"] for c in closure if c["name"] == "illegal-base")
)

# CF06 live DDL alignment: AUDIO position/altText/strokeVersion are null.
row = closure[0]["context"]["assets"][0]
assert valid("CatalogAudioTuple", row)
for patch in [
    {"position": 0},
    {"reading": None},
    {"locale": None},
    {"altText": "invalid"},
    {"strokeVersion": "invalid"},
    {"reading": "a" * 301},
    {"locale": "bad_locale"},
    {"sizeBytes": 2097153},
    {"revisionNo": 2147483648},
]:
    assert not valid("CatalogAudioTuple", {**row, **patch}), patch
assert valid("CatalogAudioTuple", {**row, "reading": "a" * 300, "sizeBytes": 2097152})
