"""Automated consistency checks for Sprint 0 and Sprint 0.5 machine-readable registers."""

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
S05_MANIFEST_PATH = SPRINT_DIR / "TASK_09_S05_ARTIFACT_MANIFEST.json"
S05_QA09_PATH = SPRINT_DIR / "TASK_09_S05_QA09_DISPOSITION_MATRIX.json"
S05_DOR_PATH = SPRINT_DIR / "TASK_09_S05_DOR_MATRIX.json"
S05_HANDOFF_MATRIX_PATH = SPRINT_DIR / "TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json"
S05_BE_DESIGN_DOC_PATH = SPRINT_DIR / "TASK_09_S05_BE_DESIGN_REVIEW_PACKAGE.md"
S05_FINAL_HANDOFF_DOC_PATH = SPRINT_DIR / "TASK_09_SPRINT_0_5_FINAL_HANDOFF.md"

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


class S0AndS05MatrixValidationTest(unittest.TestCase):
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

        blocker_gates = {g["id"]: g for g in blocker["gates"]}
        for official in decisions["gates"]:
            self.assertIn(official["id"], blocker_gates)
            self.assertEqual(official["status"], "HOLD")
            self.assertEqual(blocker_gates[official["id"]]["status"], "HOLD")

        findings = blocker["qa09Findings"]
        self.assertEqual(len(findings), 12)
        self.assertEqual(
            [f["id"] for f in findings], [f"QA09-{i:02d}" for i in range(1, 13)]
        )
        self.assertTrue(all(f["closed"] is False for f in findings))

        s1_ids = [t["taskId"] for t in blocker["sprint1DoR"]]
        self.assertEqual(s1_ids, ["09E.02", "09K.02", "09M.02", "09F.01", "09H.01"])
        self.assertTrue(all(t["status"] == "BLOCKED" for t in blocker["sprint1DoR"]))

    def test_sprint_0_5_registers_preserve_hold_gates_and_all_12_qa09(self) -> None:
        decisions = json.loads(DECISION_PATH.read_text(encoding="utf-8"))
        self.assertEqual(decisions["freeze"], "HOLD")
        self.assertEqual(decisions["implementation"], "HOLD")
        self.assertEqual(decisions["merge"], "HOLD")
        self.assertEqual(decisions["production"], "DISABLED")
        self.assertTrue(all(g["status"] == "HOLD" for g in decisions["gates"]))

        manifest = json.loads(S05_MANIFEST_PATH.read_text(encoding="utf-8"))
        self.assertEqual(manifest["workPackage"], "WP0")
        self.assertEqual(len(manifest["githubActionsRuns"]), 4)
        self.assertEqual(len(manifest["localEvidenceFiles"]), 22)

        qa09 = json.loads(S05_QA09_PATH.read_text(encoding="utf-8"))
        self.assertEqual(qa09["totalFindings"], 12)
        self.assertEqual(qa09["closedCount"], 0)
        self.assertEqual(len(qa09["findings"]), 12)
        self.assertEqual(
            [f["id"] for f in qa09["findings"]], [f"QA09-{i:02d}" for i in range(1, 13)]
        )
        self.assertTrue(
            all(
                f["closed"] is False and f["independentSignoff"] is None
                for f in qa09["findings"]
            )
        )

        dor = json.loads(S05_DOR_PATH.read_text(encoding="utf-8"))
        self.assertEqual(dor["proposalStatus"], "PROPOSED_NOT_APPROVED")
        self.assertFalse(dor["gatesModified"])
        self.assertTrue(dor["decisionRegisterUnchanged"])
        self.assertFalse(dor["learningRuntimeAuthorized"])
        self.assertEqual(len(dor["gatePhaseClassification"]), 13)
        self.assertTrue(
            all(g["currentStatus"] == "HOLD" for g in dor["gatePhaseClassification"])
        )
        self.assertEqual(
            [t["taskId"] for t in dor["sprint1DoR"]],
            ["09E.02", "09K.02", "09M.02", "09F.01", "09H.01"],
        )

        handoff = json.loads(S05_HANDOFF_MATRIX_PATH.read_text(encoding="utf-8"))
        self.assertIn(handoff["verdict"], ("READY_FOR_TECH_LEAD_REVIEW", "HOLD"))
        self.assertFalse(handoff["learningRuntimeAuthorized"])
        self.assertEqual(handoff["candidateDefault"], "OFF")
        self.assertEqual(handoff["mergeAuthorization"], "HOLD")
        self.assertEqual(handoff["productionRelease"], "DISABLED")
        self.assertTrue(handoff["allGatesRemainHold"])
        self.assertEqual(
            [wp["id"] for wp in handoff["workPackages"]],
            ["WP0", "WP1", "WP2", "WP3", "WP4", "WP5", "WP6"],
        )
        self.assertEqual(len(handoff["beDesignTasks"]), 8)
        self.assertTrue(
            all(
                t["status"] in ("READY_FOR_REVIEW", "BLOCKED_REVIEW")
                for t in handoff["beDesignTasks"]
            )
        )
        # S05-TL-04: synthetic host probe count must stay reconciled across all docs.
        probes = handoff["automatedChecksExecutedLocally"][
            "syntheticDesignFixtureHostProbes"
        ]
        self.assertEqual(handoff["syntheticDesignFixtureHostProbesCount"], 13)
        self.assertEqual(len(probes), 13)
        self.assertIn("(13 Probes)", S05_BE_DESIGN_DOC_PATH.read_text(encoding="utf-8"))
        self.assertIn(
            "(13 Probes)", S05_FINAL_HANDOFF_DOC_PATH.read_text(encoding="utf-8")
        )
        self.assertEqual(
            [f["id"] for f in handoff["remediatedFindings"]],
            [f"S05-TL-{i:02d}" for i in range(1, 9)],
        )
        self.assertTrue(
            all(
                f["status"] == "REMEDIATED_READY_FOR_RE_REVIEW"
                for f in handoff["remediatedFindings"]
            )
        )
        self.assertEqual(
            handoff["exactHeadCiStatus"],
            "NOT_RUN_PENDING_TECH_LEAD_WORKFLOW_DISPATCH",
        )

    def test_backlog_86_tasks_dependency_dag_is_acyclic(self) -> None:
        inventory = json.loads(INVENTORY_PATH.read_text(encoding="utf-8"))
        tasks = inventory["tasks"]
        self.assertEqual(len(tasks), 86)
        graph = {t["id"]: list(t["dependencies"]) for t in tasks}
        self.assertEqual(len(graph), 86)
        for task_id, deps in graph.items():
            for dep in deps:
                self.assertIn(dep, graph, f"{task_id} depends on unknown {dep}")
        state: dict[str, int] = {}

        def visit(node: str) -> None:
            if state.get(node) == 1:
                self.fail(f"dependency cycle detected involving {node}")
            if state.get(node) == 2:
                return
            state[node] = 1
            for dep in graph[node]:
                visit(dep)
            state[node] = 2

        for node in graph:
            visit(node)


if __name__ == "__main__":
    unittest.main()
