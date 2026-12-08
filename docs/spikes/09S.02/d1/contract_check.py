"""Check reference integrity of candidate OpenAPI and generated V2 profile.

No new route or approval; legacy V1 manifest/negotiation remains distinct.
"""

import json
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "final"))
from profile_schema import schema, validator  # noqa: E402

legacy = json.loads((HERE.parent / "cf03/core-candidate.schema.json").read_text())
api = json.loads((HERE.parent / "cf03/learning-candidate.openapi.json").read_text())
v2 = schema()
ops = set()
refs = 0


def walk(x):
    global refs
    if isinstance(x, dict):
        if "$ref" in x:
            ref = x["$ref"]
            prefix = "./core-candidate.schema.json#/$defs/"
            assert ref.startswith(prefix), ref
            assert ref[len(prefix) :] in legacy["$defs"], ref
            refs += 1
        for value in x.values():
            walk(value)
    elif isinstance(x, list):
        for value in x:
            walk(value)


walk(api)
for path, methods in api["paths"].items():
    for method, op in methods.items():
        assert method in ("get", "post")
        assert op["operationId"] not in ops
        ops.add(op["operationId"])
        assert not any(
            s in path for s in ("/progress", "/attempts", "/mastery", "/review-events")
        )
        assert op.get("security")
        assert any(code.startswith("2") for code in op["responses"])
        placeholders = {s.split("}")[0] for s in path.split("{")[1:]}
        assert placeholders == {
            p["name"] for p in op["parameters"] if p["in"] == "path" and p["required"]
        }

# V2 is a separate research profile; do not treat derived legacy definitions
# as a usable API until a new manifest + capabilities contract is reviewed.
assert legacy["$defs"]["CoreDefinitions"]["properties"]["schemaVersion"]["const"] == 1
assert v2["$defs"]["CoreDefinitions"]["properties"]["schemaVersion"]["const"] == 2
assert legacy["$defs"]["Manifest"]["properties"]["schemaVersion"]["const"] == 1
assert (
    legacy["$defs"]["AppNegotiation"]["properties"]["supportedFormats"]["items"][
        "const"
    ]
    == 1
)
fixture = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
validator(v2, "CoreDefinitions").validate(fixture["input"])
validator(v2, "TrustContext").validate(fixture["ctx"])
print(
    json.dumps(
        {
            "status": "PASS",
            "legacyOperations": len(ops),
            "externalRefs": refs,
            "v2ClosureShape": "PASS",
            "wireV2": "NOT_APPROVED",
            "scope": "reference/shape checks, not full OpenAPI conformance or runtime",
        }
    )
)
