"""Audit known semantic gaps of current static API schemas, without pretending HTTP exists."""

import json
from pathlib import Path
from jsonschema import Draft202012Validator

root = Path(__file__).resolve().parent.parent / "d1-final"
api = json.loads((root / "learning-v2.openapi.json").read_text())
d = api["components"]["schemas"]


def accepts(name, value):
    return Draft202012Validator(
        {"components": {"schemas": d}, "$ref": "#/components/schemas/" + name}
    ).is_valid(value)


u = "10000000-0000-4000-8000-000000000001"
h = "a" * 64
pins = {
    "normalization": "test",
    "quiz": "test",
    "generator": "test",
    "scheduler": "test",
}
rights = {
    "decisionId": u,
    "contentDigest": h,
    "status": "CLEARED",
    "offlineAllowed": True,
}
assert accepts("RightsReceipt", rights)
for status in ("PENDING", "RESTRICTED"):
    assert not accepts("RightsReceipt", {**rights, "status": status})
    assert accepts(
        "RightsReceipt", {**rights, "status": status, "offlineAllowed": False}
    )
view = {
    "item": {"kind": "targets", "subject": {"id": u, "revision": 1}},
    "bodyDigest": h,
    "state": "APPROVED",
    "currentReview": None,
}
for state in ("APPROVED", "REJECTED"):
    assert not accepts("ReviewSubjectView", {**view, "state": state})
    assert accepts(
        "ReviewSubjectView",
        {**view, "state": state, "currentReview": {"reviewId": u, "reviewDigest": h}},
    )
for state in ("PENDING", "STALE"):
    assert accepts("ReviewSubjectView", {**view, "state": state})
    assert not accepts(
        "ReviewSubjectView",
        {**view, "state": state, "currentReview": {"reviewId": u, "reviewDigest": h}},
    )
report = {
    "valid": False,
    "contentDigest": h,
    "validationReportDigest": None,
    "issues": [
        {"code": "INVALID_CONTENT", "reference": "target", "message": "fixture"}
    ],
    "totalIssues": 1000,
    "truncated": False,
    "draftVersion": 1,
    "dependency": {"levelId": u, "releaseId": u, "contentDigest": h},
    "contextDigest": h,
    "reviewSetDigest": None,
    "rightsDigest": None,
    "policyVersions": pins,
}
assert accepts("ValidationV2", report)
print(
    json.dumps(
        {
            "status": "REGRESSION_PASS",
            "checks": 13,
            "findings": ["QA09-03", "QA09-04"],
            "note": "QA09-05 cross-field semantics verified by separate Node regression; schema alone accepts mismatch",
        }
    )
)
