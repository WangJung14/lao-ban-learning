"""Static reconciliation integrity, not acceptance, sign-off or runtime validation."""

import json
from pathlib import Path

here = Path(__file__).resolve().parent
root = here.parents[3]
packet = json.loads((here / "freeze-review.json").read_text())
reg = json.loads(
    (root / "docs/sprint/TASK_09_FINAL_DECISION_REGISTER.json").read_text()
)
audit = json.loads((here.parent / "qa-audit/audit-register.json").read_text())
api = json.loads((here.parent / "d1-final/learning-v2.openapi.json").read_text())
backlog = (root / "docs/sprint/TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md").read_text()
assert len(reg["decisions"]) == 14 and all(
    d["status"] == "PO_APPROVED" for d in reg["decisions"]
)
assert reg["poReview"]["approvedCount"] == 14
assert (
    packet["integrationHead"]
    == reg["integrationHead"]
    == audit["auditedIntegrationHead"]
)
assert len(packet["gates"]) == len(reg["gates"]) == 9
assert {g["id"] for g in packet["gates"]} == {g["id"] for g in reg["gates"]}
assert all(g["status"] == "HOLD" for g in reg["gates"] + packet["gates"])
for k in ("freeze", "implementation", "merge", "production"):
    assert packet[k] == reg[k] == ("DISABLED" if k == "production" else "HOLD")
assert not packet["gateTransitionAuthorized"] and packet["independentReviewer"] is None
assert packet["proposal"]["status"] == "PROPOSED_NOT_APPROVED"
assert packet["localEvidence"]["status"] == "BLOCKED"
assert not packet["gamification"]["runtimeScope"]
old = {f["id"]: f for f in audit["findings"]}
assert len(old) == len(packet["findings"]) == 12
assert len({f["id"] for f in packet["findings"]}) == 12
for f in packet["findings"]:
    assert f["severity"] == old[f["id"]]["severity"]
    assert f["originalStatus"] == old[f["id"]]["status"]
    assert not f["closed"] and f["independentSignoff"] is None
assert sum(f["status"] == "RESEARCH_PASS" for f in packet["findings"]) == 5
assert sum(f["status"] == "PARTIAL" for f in packet["findings"]) == 7
for t in packet["firstTasks"]:
    assert t["status"] == "BLOCKED"
    assert "### " + t["id"] + " — " + t["title"] in backlog
    assert t["dependencyAndExternalGates"] in backlog
for g in packet["additionalBacklogGates"]:
    assert g in backlog
ops = [o for methods in api["paths"].values() for o in methods.values()]
assert len(ops) == 19 and all(o["x-implementation-status"] == "HOLD" for o in ops)
assert len(api["components"]["schemas"]) == 80
print(
    json.dumps(
        {
            "status": "PACKET_INTEGRITY_PASS",
            "findings": 12,
            "researchPass": 5,
            "partial": 7,
            "closed": 0,
            "gatesHold": 9,
            "blockedTasks": 5,
            "operations": 19,
            "schemas": 80,
            "acceptance": "HOLD",
        }
    )
)
