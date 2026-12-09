"""Derive an isolated V2 research schema, never overwrite the CF03 wire schema."""

import json
from pathlib import Path
from jsonschema import Draft202012Validator

HERE = Path(__file__).resolve().parent


def schema():
    s = json.loads((HERE.parent / "cf03/core-candidate.schema.json").read_text())
    d = s["$defs"]
    d["Syllable"]["properties"]["erhua"] = {"type": "boolean"}
    d["Syllable"]["required"].append("erhua")
    d["Syllable"]["allOf"] = [
        {
            "if": {"properties": {"erhua": {"const": True}}},
            "then": {"properties": {"base": {"not": {"const": "er"}}}},
        }
    ]
    d["Occurrence"]["properties"]["hanzi"] = {
        "type": "string",
        "minLength": 1,
        "maxLength": 1,
    }
    d["Occurrence"]["required"].append("hanzi")
    d["Reading"]["properties"]["alignment"] = {
        "type": "array",
        "minItems": 1,
        "maxItems": 32,
        "items": {
            "type": "object",
            "required": ["syllableIndex", "positions"],
            "additionalProperties": False,
            "properties": {
                "syllableIndex": {"type": "integer", "minimum": 0, "maximum": 31},
                "positions": {
                    "type": "array",
                    "minItems": 1,
                    "maxItems": 2,
                    "uniqueItems": True,
                    "items": {"type": "integer", "minimum": 0, "maximum": 63},
                },
            },
        },
    }
    d["Reading"]["required"].append("alignment")
    d["Reading"]["properties"]["normalizationVersion"] = {
        "const": "PINYIN_CONTEXT_V2_CANDIDATE"
    }
    d["Rubric"]["properties"]["normalizationVersion"] = {
        "const": "PINYIN_CONTEXT_V2_CANDIDATE"
    }
    d["CoreDefinitions"]["properties"]["schemaVersion"] = {"const": 2}
    d["CoreDefinitions"]["properties"]["targets"]["maxItems"] = 504
    d["CoreDefinitions"]["properties"]["cards"]["maxItems"] = 504
    d["CoreDefinitions"]["properties"]["readings"]["maxItems"] = 4096
    d["CoreDefinitions"]["properties"]["rubrics"]["maxItems"] = 8192
    d["CoreDefinitions"]["properties"]["templates"]["maxItems"] = 8192
    d["CoreDefinitions"]["properties"]["compatibility"]["maxItems"] = 4096
    d["ContextWord"] = {
        "type": "object",
        "required": ["id", "revision", "hanzi"],
        "additionalProperties": False,
        "properties": {
            "id": {"$ref": "#/$defs/Id"},
            "revision": {"$ref": "#/$defs/Revision"},
            "hanzi": {"type": "string", "minLength": 1, "maxLength": 64},
        },
    }
    d["TrustContext"] = {
        "type": "object",
        "required": [
            "dependency",
            "kinds",
            "words",
            "occurrences",
            "assets",
            "attestations",
        ],
        "additionalProperties": False,
        "properties": {
            "dependency": {"$ref": "#/$defs/CatalogDependency"},
            "kinds": {
                "type": "array",
                "minItems": 4,
                "maxItems": 4,
                "uniqueItems": True,
                "items": {"$ref": "#/$defs/Kind"},
            },
            "words": {
                "type": "array",
                "minItems": 504,
                "maxItems": 504,
                "items": {"$ref": "#/$defs/ContextWord"},
            },
            "occurrences": {
                "type": "array",
                "minItems": 828,
                "maxItems": 828,
                "items": {"$ref": "#/$defs/Occurrence"},
            },
            "assets": {
                "type": "array",
                "maxItems": 8192,
                "items": {"$ref": "#/$defs/CatalogAudioTuple"},
            },
            "attestations": {
                "type": "array",
                "maxItems": 8192,
                "items": {"$ref": "#/$defs/AssetRef"},
            },
        },
    }

    # Validate only the two research roots. Other legacy defs are retained for references, not API use.
    def refs(x):
        if isinstance(x, dict):
            if "$ref" in x:
                ref = x["$ref"]
                if ref.startswith("#/$defs/") and ref.split("/")[-1] not in d:
                    raise ValueError("Unresolved local reference: " + ref)
            for y in x.values():
                refs(y)
        elif isinstance(x, list):
            for y in x:
                refs(y)

    refs(s)
    Draft202012Validator.check_schema(s)
    return s


def validator(s, kind):
    return Draft202012Validator({"$defs": s["$defs"], "$ref": "#/$defs/" + kind})


if __name__ == "__main__":
    import sys

    x = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    s = schema()
    validator(s, "CoreDefinitions").validate(x["input"])
    validator(s, "TrustContext").validate(x["ctx"])
    print(
        json.dumps(
            {
                "status": "PASS",
                "schema": "V2 research profile",
                "targets": len(x["input"]["targets"]),
                "templates": len(x["input"]["templates"]),
                "contextOccurrences": len(x["ctx"]["occurrences"]),
            }
        )
    )
