"""Independent static OpenAPI/JSON Schema verification, no runtime routes."""

import copy
import json
import re
import sys
from pathlib import Path
from jsonschema import Draft202012Validator, FormatChecker
from openapi_spec_validator import validate_spec

HERE = Path(__file__).resolve().parent
api = json.loads((HERE / "learning-v2.openapi.json").read_text())
matrix = json.loads((HERE / "acceptance-matrix.json").read_text())
d = api["components"]["schemas"]
validate_spec(api)


def validator(name):
    return Draft202012Validator(
        {"components": {"schemas": d}, "$ref": "#/components/schemas/" + name},
        format_checker=FormatChecker(),
    )


def check(name, value, ok=True):
    assert validator(name).is_valid(value) == ok, (
        name,
        ok,
        list(validator(name).iter_errors(value))[:1],
    )


def refs(x):
    if isinstance(x, dict):
        if "$ref" in x:
            assert x["$ref"].startswith("#/components/schemas/")
            assert x["$ref"].split("/")[-1] in d
        for v in x.values():
            refs(v)
    elif isinstance(x, list):
        for v in x:
            refs(v)


refs(api)
for name in d:
    Draft202012Validator.check_schema(d[name])
operations = []
for path, methods in api["paths"].items():
    assert path.startswith("/api/v2/")
    assert not any(
        x in path
        for x in (
            "/progress",
            "/attempts",
            "/mastery",
            "/review-events",
            "/sync",
            "/backup",
        )
    )
    for method, op in methods.items():
        operations.append(op["operationId"])
        assert op["security"] == [{"bearerAuth": []}]
        assert op["x-implementation-status"] == "HOLD"
        assert op["x-required-duty"]
        assert set(re.findall(r"\{(\w+)\}", path)) == {
            p["name"] for p in op["parameters"] if p["in"] == "path" and p["required"]
        }
        if method == "post":
            assert op["x-max-request-bytes"] == 262144
assert len(operations) == len(set(operations)) == len(matrix["operations"]) == 19
assert {x["operationId"] for x in matrix["operations"]} == set(operations)
assert all(
    x["status"] == "HOLD" and x["independentSignoff"] is None for x in matrix["gates"]
)
assert len(matrix["gates"]) == 9 and matrix["independentReviewer"] is None
assert (
    matrix["implementation"] == matrix["merge"] == "HOLD"
    and matrix["production"] == "DISABLED"
)
# Independent compare of V2 shape to the previously tested profile roots.
sys.path.insert(0, str(HERE.parent / "final"))
from profile_schema import schema  # noqa: E402

old = schema()["$defs"]
for name in (
    "CoreDefinitions",
    "TrustContext",
    "Reading",
    "Rubric",
    "Syllable",
    "Occurrence",
    "Descriptor",
    "Grant",
):
    assert (
        json.loads(json.dumps(old[name]).replace("#/$defs/", "#/components/schemas/"))
        == d[name]
    ), name
assert "Manifest" not in d and "DraftCommand" not in d
fixture = json.loads(Path(sys.argv[1]).read_text())
check("CoreDefinitions", fixture["input"])
check("TrustContext", fixture["ctx"])
manifest = json.loads((Path(sys.argv[2]) / "learning-manifest.json").read_text())
check("V2Manifest", manifest)
assert [x["path"] for x in manifest["entries"]] == ["manifest.json", "header.json"] + [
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
u = "10000000-0000-4000-8000-000000000001"
h = "a" * 64
target = copy.deepcopy(fixture["input"]["targets"][0])
target.pop("review")
cmd = {"collection": "targets", "op": "APPEND", "value": target}
apply = {"requestId": u, "expectedDraftVersion": 1, "commands": [cmd]}
check("ApplyV2", apply)
neg = 0


def reject(name, value):
    global neg
    check(name, value, False)
    neg += 1


bad = copy.deepcopy(apply)
bad["commands"][0]["value"]["review"] = {"reviewId": u, "reviewDigest": h}
reject("ApplyV2", bad)
template = copy.deepcopy(fixture["input"]["templates"][0])
template.pop("review")
for b in template["bundles"]:
    b.pop("review")
check("AuthorTemplate", template)
bad = copy.deepcopy(template)
bad["bundles"][0]["review"] = {"reviewId": u, "reviewDigest": h}
reject("AuthorTemplate", bad)
reject("ApplyV2", {**apply, "commands": [cmd] * 101})
reject("ApplyV2", {**apply, "expectedDraftVersion": 0})
reject("ApplyV2", {**apply, "commands": [{**cmd, "collection": "essay"}]})
bad = copy.deepcopy(fixture["input"]["readings"][0])
bad.pop("review")
check("AuthorReading", bad)
bad["syllables"][0].pop("erhua")
reject("AuthorReading", bad)
negotiation = {
    "platform": "android",
    "appVersion": manifest["minAppVersion"]["android"],
    "supportedFormats": [2],
    "capabilities": ["CORE_DEFINITIONS_V2_FRAMED"],
    "policyVersions": manifest["policyVersions"],
}
check("V2Negotiation", negotiation)
for patch in (
    {"supportedFormats": [2, 2]},
    {"supportedFormats": [3]},
    {"platform": "web"},
    {"appVersion": {"major": -1, "minor": 0, "patch": 0}},
):
    reject("V2Negotiation", {**negotiation, **patch})
reject("V2Manifest", {**manifest, "schemaVersion": 1})
review = {
    "requestId": u,
    "expectedDraftVersion": 1,
    "dependency": manifest["dependency"],
    "contextDigest": h,
    "item": {"kind": "targets", "subject": target["ref"]},
    "bodyDigest": h,
    "result": "APPROVED",
    "evidenceRef": "synthetic",
}
check("ReviewV2", review)
reject("ReviewV2", {**review, "reviewerId": u})
reject("ReviewV2", {**review, "reviewDigest": h})
rights = {
    "requestId": u,
    "contentDigest": h,
    "expectedDecisionId": None,
    "offlineAllowed": True,
    "status": "CLEARED",
    "evidenceRef": "synthetic",
}
check("RightsV2", rights)
reject("RightsV2", {**rights, "status": "RESTRICTED"})
publish = {
    "requestId": u,
    "expectedDraftVersion": 1,
    "expectedActiveReleaseId": None,
    "validationDigest": h,
    "validationReportDigest": h,
    "reason": "synthetic",
    "contentDigest": h,
    "contextDigest": h,
    "reviewSetDigest": h,
    "rightsDigest": h,
    "expectedValidationDecisionId": u,
    "policyVersions": manifest["policyVersions"],
}
check("PublishV2", publish)
for k in (
    "requestId",
    "expectedActiveReleaseId",
    "rightsDigest",
    "expectedValidationDecisionId",
    "validationReportDigest",
):
    bad = copy.deepcopy(publish)
    bad.pop(k)
    reject("PublishV2", bad)
validation = {
    "valid": True,
    "contentDigest": h,
    "validationReportDigest": h,
    "issues": [],
    "totalIssues": 0,
    "truncated": False,
    "draftVersion": 1,
    "dependency": manifest["dependency"],
    "contextDigest": h,
    "reviewSetDigest": h,
    "rightsDigest": h,
    "policyVersions": manifest["policyVersions"],
}
check("ValidationV2", validation)
reject("ValidationV2", {**validation, "valid": False, "totalIssues": 1})
check(
    "ValidationV2",
    {
        **validation,
        "valid": False,
        "validationReportDigest": None,
        "totalIssues": 1,
        "issues": [
            {"code": "INVALID_CONTENT", "reference": "target", "message": "synthetic"}
        ],
    },
)
reject(
    "ValidationV2",
    {**validation, "valid": False, "validationReportDigest": None, "totalIssues": 1},
)
va = {
    "requestId": u,
    "expectedDraftVersion": 1,
    "validationReportDigest": h,
    "result": "APPROVED",
    "evidenceRef": "synthetic",
}
check("ValidationApproval", va)
reject("ValidationApproval", {**va, "validationDigest": h})
receipt = {
    "decisionId": u,
    "validationReportDigest": h,
    "validationDigest": "b" * 64,
    "result": "APPROVED",
    "draftVersion": 1,
}
check("ValidationApprovalReceipt", receipt)
reject("ValidationApprovalReceipt", {**receipt, "result": "REJECTED"})
reject("ValidationApprovalReceipt", {**receipt, "validationDigest": None})
check(
    "ValidationApprovalReceipt",
    {**receipt, "result": "REJECTED", "validationDigest": None},
)
view = {
    "collection": "targets",
    "value": target,
    "reviewSubjects": [
        {
            "item": {"kind": "targets", "subject": target["ref"]},
            "bodyDigest": h,
            "state": "PENDING",
            "currentReview": None,
        }
    ],
}
check("DraftItem", view)
reject("DraftItem", {**view, "reviewSubjects": []})
challenge = {
    "descriptorDigest": h,
    "installId": u,
    "deviceKeyThumbprint": h,
    "policyVersion": "test",
    "devicePublicKeySpkiBase64url": "YWJj",
}
check("ChallengeRequest", challenge)
reject("ChallengeRequest", {**challenge, "ownerId": u})
check("TimeRequest", {"installId": u, "grantDigest": h, "requestNonce": h})
reject(
    "TimeRequest", {"installId": u, "grantDigest": h, "requestNonce": h, "serverAt": 0}
)
enroll = {
    "installId": u,
    "deviceKeyThumbprint": h,
    "devicePublicKeySpkiBase64url": "YWJj",
}
check("EnrollmentRequest", enroll)
reject("EnrollmentRequest", {**enroll, "ownerId": u})
reject("EnrollmentRequest", {**enroll, "privateKey": "not-allowed"})
print(
    json.dumps(
        {
            "status": "PASS",
            "openapiOperations": len(operations),
            "schemas": len(d),
            "negativeShapeCases": neg,
            "gateCount": len(matrix["gates"]),
            "scope": "static candidate shape only; no registered API or independent signoff",
        }
    )
)
