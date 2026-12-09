"""Automated consistency checks for S0-02 and S0-03 machine-readable registers."""

from __future__ import annotations

import json
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
SPRINT_DIR = REPO_ROOT / "docs" / "sprint"
MATRIX_PATH = SPRINT_DIR / "TASK_09_R5_06_ACCEPTANCE_MATRIX.json"
BLOCKER_PATH = SPRINT_DIR / "TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json"
DECISION_PATH = SPRINT_DIR / "TASK_09_FINAL_DECISION_REGISTER.json"
INVENTORY_PATH = REPO_ROOT / "scripts" / "acceptance" / "batch-inventory.json"

REQUIRED_MATRIX_FIELDS = {
    "gate",
    "status",
    "expected",
    "actual",
    "sha",
    "artifact",
    "gap",
    "owner",
    "nextAction",
}


class S0MatrixValidationTest(unittest.TestCase):
    def test_r506_acceptance_matrix_schema_and_fail_closed(self) -> None:
        matrix = json.loads(MATRIX_PATH.read_text(encoding="utf-8"))
        self.assertEqual(matrix["overallVerdict"], "HOLD")
        self.assertIsNone(matrix["independentQaSignoff"])
        self.assertEqual(matrix["mergeAuthorization"], "HOLD")
        self.assertEqual(matrix["productionRelease"], "DISABLED")
        entries = matrix["entries"]
        self.assertGreaterEqual(len(entries), 8)
        gates = set()
        for entry in entries:
            self.assertEqual(set(entry.keys()), REQUIRED_MATRIX_FIELDS)
            for key in REQUIRED_MATRIX_FIELDS:
                self.assertIsInstance(entry[key], str)
                self.assertTrue(entry[key].strip(), f"empty {key} in {entry['gate']}")
            self.assertNotIn(entry["gate"], gates)
            gates.add(entry["gate"])
        self.assertIn("R5.06-FINAL-ACCEPTANCE-AND-HANDOVER", gates)
        self.assertIn("R4-50K-SCALE", gates)

    def test_s0_blocker_register_matches_decision_and_inventory(self) -> None:
        blocker = json.loads(BLOCKER_PATH.read_text(encoding="utf-8"))
        decisions = json.loads(DECISION_PATH.read_text(encoding="utf-8"))
        inventory = json.loads(INVENTORY_PATH.read_text(encoding="utf-8"))

        self.assertEqual(blocker["status"], "HOLD")
        self.assertIsNone(blocker["independentReviewer"])
        self.assertEqual(blocker["gateAmendmentStatus"], "PROPOSED_NOT_APPROVED")
        self.assertFalse(blocker["learningRuntimeAuthorized"])
        self.assertEqual(blocker["eligibleImplementationTasksCount"], 0)
        self.assertEqual(blocker["totalBacklogTasks"], inventory["taskCount"])
        self.assertEqual(
            sum(blocker["backlogSummary"].values()), inventory["taskCount"]
        )

        # Every gate in the official decision register must remain HOLD here.
        blocker_gates = {g["id"]: g for g in blocker["gates"]}
        for official in decisions["gates"]:
            self.assertIn(official["id"], blocker_gates)
            self.assertEqual(official["status"], "HOLD")
            self.assertEqual(blocker_gates[official["id"]]["status"], "HOLD")

        # All 12 QA09 findings must be present and unclosed.
        findings = blocker["qa09Findings"]
        self.assertEqual(len(findings), 12)
        self.assertEqual(
            [f["id"] for f in findings], [f"QA09-{i:02d}" for i in range(1, 13)]
        )
        self.assertTrue(all(f["closed"] is False for f in findings))

        # All 5 Sprint 1 tasks must be explicitly tracked as BLOCKED.
        s1_ids = [t["taskId"] for t in blocker["sprint1DoR"]]
        self.assertEqual(s1_ids, ["09E.02", "09K.02", "09M.02", "09F.01", "09H.01"])
        self.assertTrue(all(t["status"] == "BLOCKED" for t in blocker["sprint1DoR"]))


if __name__ == "__main__":
    unittest.main()
