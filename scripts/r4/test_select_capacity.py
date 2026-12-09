import json
import tempfile
import unittest
from pathlib import Path

from select_capacity import CELLS, ROUNDS, evaluate


class SelectionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def cell(self, cold, wait, run, busy, detail=140, sha="abc"):
        path = self.root / f"r4-capacity-cold-{cold}-wait-{wait}-round-{run}"
        path.mkdir(exist_ok=True)
        row = {
            "sha": sha,
            "profile": "standard",
            "pool": 5,
            "early": True,
            "coldLimit": cold,
            "waitMs": wait,
            "evidenceValid": True,
            "productionVerdict": "HOLD",
            "groups": {
                "cold": {
                    "attempted": 480,
                    "ok": 480 - busy,
                    "busy": busy,
                    "p95SuccessMs": 500,
                },
                "warm": {"attempted": 60, "ok": 60, "p95AllMs": 180},
                "detail": {"attempted": 60, "ok": 60, "p95AllMs": detail},
            },
            "poolMetrics": {"connectionTimeouts": 0},
            "diagnostics": {"sqlReferencesMet": True},
            "dbPeakFraction": 0.7,
            "esPeakFraction": 0.75,
        }
        (path / "resource-verdict.json").write_text(json.dumps(row))

    def populate(self):
        for cold, wait in CELLS:
            for run in ROUNDS:
                busy = {(2, 0): 420, (3, 250): 295, (2, 500): 210}[cold, wait]
                self.cell(cold, wait, run, busy)

    def test_lowest_rejection_within_protected_budget(self):
        self.populate()
        result = evaluate(self.root, "abc")
        self.assertEqual(result["screeningCandidate"]["waitMs"], 500)
        self.assertEqual(result["selectionVerdict"], "FURTHER_REMEDIATION_REQUIRED")
        self.assertEqual(result["productionVerdict"], "HOLD")

    def test_one_bad_repeat_disqualifies_policy(self):
        self.populate()
        self.cell(2, 500, 2, 210, detail=151)
        self.assertEqual(
            evaluate(self.root, "abc")["screeningCandidate"]["waitMs"], 250
        )

    def test_stale_or_missing_evidence_rejected(self):
        with self.assertRaisesRegex(ValueError, "missing"):
            evaluate(self.root, "abc")
        self.populate()
        self.cell(2, 0, 1, 420, sha="old")
        with self.assertRaisesRegex(ValueError, "SHA"):
            evaluate(self.root, "abc")

    def test_no_eligible_policy(self):
        for cold, wait in CELLS:
            for run in ROUNDS:
                self.cell(cold, wait, run, 200, detail=151)
        self.assertIsNone(evaluate(self.root, "abc")["screeningCandidate"])


if __name__ == "__main__":
    unittest.main()
