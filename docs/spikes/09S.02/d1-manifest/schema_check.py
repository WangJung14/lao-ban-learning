"""Independent V2 manifest/negotiation shape, separate from CF03 V1."""

import json
import sys
from pathlib import Path
from jsonschema import Draft202012Validator, FormatChecker

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "final"))
from profile_schema import schema, validator  # noqa: E402

s = schema()
d = s["$defs"]


def ref(name):
    return {"$ref": "#/$defs/" + name}


def obj(props):
    return {
        "type": "object",
        "properties": props,
        "required": list(props),
        "additionalProperties": False,
    }


def arr(item, lo, hi):
    return {"type": "array", "items": item, "minItems": lo, "maxItems": hi}


paths = ["manifest.json", "header.json"] + [
    x + ".ndjson"
    for x in (
        "targets",
        "readings",
        "rubrics",
        "templates",
        "cards",
        "policies",
        "compatibility",
        "words",
        "occurrences",
        "assets",
        "attestations",
    )
]
d["V2Entry"] = obj(
    {
        "path": {"enum": paths},
        "sha256": ref("Digest"),
        "sizeBytes": {"type": "integer", "minimum": 0, "maximum": 33554432},
    }
)
d["V2Manifest"] = obj(
    {
        "kind": {"const": "LEARNING"},
        "schemaVersion": {"const": 2},
        "packageId": ref("Id"),
        "learningReleaseId": ref("Id"),
        "contentVersion": ref("Version"),
        "dependency": ref("CatalogDependency"),
        **{
            k: ref("Digest")
            for k in (
                "contextDigest",
                "contentDigest",
                "reviewSetDigest",
                "validationDigest",
                "frameManifestSha256",
            )
        },
        "capabilities": arr({"const": "CORE_DEFINITIONS_V2_FRAMED"}, 1, 1),
        "minAppVersion": d["Manifest"]["properties"]["minAppVersion"],
        "policyVersions": d["Manifest"]["properties"]["policyVersions"],
        "createdAt": d["Manifest"]["properties"]["createdAt"],
        "entries": arr(ref("V2Entry"), len(paths), len(paths)),
    }
)
d["V2Negotiation"] = obj(
    {
        **d["AppNegotiation"]["properties"],
        "supportedFormats": {**arr({"enum": [1, 2]}, 1, 2), "uniqueItems": True},
        "capabilities": {
            **arr({"enum": ["CORE_DEFINITIONS", "CORE_DEFINITIONS_V2_FRAMED"]}, 0, 2),
            "uniqueItems": True,
        },
    }
)
Draft202012Validator.check_schema(s)
folder = Path(sys.argv[1])
m = json.loads((folder / "learning-manifest.json").read_text(encoding="utf-8"))
v = Draft202012Validator(
    {"$defs": d, "$ref": "#/$defs/V2Manifest"}, format_checker=FormatChecker()
)
v.validate(m)
assert [e["path"] for e in m["entries"]] == paths
header = json.loads((folder / "header.json").read_text(encoding="utf-8"))
c = {"schemaVersion": header["schemaVersion"], "dependency": header["dependency"]}
ctx = {"dependency": header["contextDependency"], "kinds": header["kinds"]}
for k in paths[2:]:
    name = k[:-7]
    dest = ctx if name in ("words", "occurrences", "assets", "attestations") else c
    dest[name] = [
        json.loads(line)
        for line in (folder / k).read_text(encoding="utf-8").splitlines()
    ]
validator(s, "CoreDefinitions").validate(c)
validator(s, "TrustContext").validate(ctx)
print(
    json.dumps(
        {
            "status": "PASS",
            "manifestEntries": len(paths),
            "targets": len(c["targets"]),
            "templates": len(c["templates"]),
            "scope": "schema only",
        }
    )
)
