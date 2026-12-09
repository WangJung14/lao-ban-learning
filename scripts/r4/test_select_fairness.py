import json
import tempfile
import unittest
from pathlib import Path

from select_fairness import FAULTS, ROUNDS, SEGMENTS, evaluate


class FairnessSelectionTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def populate(self, control_busy=0, fair_busy=0):
        for fault in FAULTS:
            for round_no in ROUNDS:
                for fair in (False, True):
                    busy = fair_busy if fair else control_busy
                    segments = {
                        name: {"attempted": n, "ok": n, "busy": 0}
                        for name, n in SEGMENTS.items()
                    }
                    segments["missing"].update(ok=240 - busy, busy=busy)
                    row = {
                        "sha": "abc",
                        "evidenceValid": True,
                        "productionVerdict": "HOLD",
                        "fault": fault,
                        "fairAdmission": fair,
                        "adaptiveCache": False,
                        "pageWindowEnabled": True,
                        "singleFlightEnabled": True,
                        "profile": "standard",
                        "pool": 5,
                        "coldLimit": 2,
                        "waitMs": 500,
                        "groups": {
                            "cold": {
                                "attempted": 1920,
                                "ok": 1920 - busy,
                                "busy": busy,
                                "p95SuccessMs": 400,
                            },
                            "warm": {"ok": 240},
                            "detail": {"ok": 240},
                        },
                        "mixedSegments": segments,
                        "poolMetrics": {"connectionTimeouts": 0},
                        "cold503Fraction": busy / 1920,
                        "screeningVerdict": "REFERENCES_MET",
                        "diagnostics": {"cold503Le10Pct": True},
                    }
                    path = (
                        self.root
                        / f"r4-fairness-{fault}-round-{round_no}"
                        / str(fair).lower()
                    )
                    path.mkdir(parents=True, exist_ok=True)
                    (path / "resource-verdict.json").write_text(json.dumps(row))

    def test_fair_only_if_control_fails(self):
        self.populate(control_busy=25)
        result = evaluate(self.root, "abc")
        self.assertTrue(result["screeningCandidate"]["fairAdmission"])
        self.assertEqual(result["mergeVerdict"], "HOLD")
        self.populate()
        self.assertFalse(
            evaluate(self.root, "abc")["screeningCandidate"]["fairAdmission"]
        )

    def test_no_selection_if_both_fail_segment(self):
        self.populate(control_busy=25, fair_busy=25)
        self.assertIsNone(evaluate(self.root, "abc")["screeningCandidate"])

    def test_missing_and_stale_evidence(self):
        with self.assertRaisesRegex(ValueError, "missing"):
            evaluate(self.root, "abc")
        self.populate()
        with self.assertRaisesRegex(ValueError, "SHA"):
            evaluate(self.root, "other")


if __name__ == "__main__":
    unittest.main()
