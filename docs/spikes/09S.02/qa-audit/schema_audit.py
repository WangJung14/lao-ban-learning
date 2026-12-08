"""Audit known semantic gaps of current static API schemas, without pretending HTTP exists."""
import json
from pathlib import Path
from jsonschema import Draft202012Validator

root = Path(__file__).resolve().parent.parent / "d1-final"
api = json.loads((root / "learning-v2.openapi.json").read_text())
d = api["components"]["schemas"]
def accepts(name, value):
    return Draft202012Validator({"components":{"schemas":d},"$ref":"#/components/schemas/"+name}).is_valid(value)
u = "10000000-0000-4000-8000-000000000001"
h = "a"*64
pins = {"normalization":"test","quiz":"test","generator":"test","scheduler":"test"}
rights = {"decisionId":u,"contentDigest":h,"status":"CLEARED","offlineAllowed":True}
assert accepts("RightsReceipt", rights)
assert accepts("RightsReceipt", {**rights,"status":"RESTRICTED"})
view = {"item":{"kind":"targets","subject":{"id":u,"revision":1}},"bodyDigest":h,"state":"APPROVED","currentReview":None}
assert accepts("ReviewSubjectView", view)
report = {"valid":False,"contentDigest":h,"validationReportDigest":None,"issues":[{"code":"INVALID_CONTENT","reference":"target","message":"fixture"}],"totalIssues":1000,"truncated":False,"draftVersion":1,"dependency":{"levelId":u,"releaseId":u,"contentDigest":h},"contextDigest":h,"reviewSetDigest":None,"rightsDigest":None,"policyVersions":pins}
assert accepts("ValidationV2", report)
print(json.dumps({"status":"FINDINGS_REPRODUCED","observations":[
 {"id":"QA09-03","actual":"RESTRICTED RightsReceipt with offlineAllowed=true is schema-valid"},
 {"id":"QA09-04","actual":"APPROVED ReviewSubjectView with null currentReview is schema-valid"},
 {"id":"QA09-05","actual":"1 issue, totalIssues=1000, truncated=false is schema-valid"}
],"scope":"shape-only audit; semantic checks not implemented"}))
