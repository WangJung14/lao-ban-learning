import json
import tempfile
import unittest
from pathlib import Path

from select_adaptive import FAULTS, ROUNDS, SEGMENTS, evaluate


class AdaptiveSelectionTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def populate(self, ratio=0.5, adaptive_busy=0, current_busy=0):
        for adaptive in (False, True):
            for fault in FAULTS:
                for round_no in ROUNDS:
                    busy = adaptive_busy if adaptive else current_busy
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
                        "adaptiveCache": adaptive,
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
                        "rankingCallsPerColdSuccess": ratio if adaptive else 0.6,
                        "workloadEvictions": 900,
                        "screeningVerdict": "REFERENCES_MET",
                        "diagnostics": {"cold503Le10Pct": True},
                    }
                    path = self.root / (
                        f"r4-adaptive-{fault}-{str(adaptive).lower()}-round-{round_no}"
                    )
                    path.mkdir(exist_ok=True)
                    (path / "resource-verdict.json").write_text(json.dumps(row))

    def test_adaptive_requires_material_benefit(self):
        self.populate()
        result = evaluate(self.root, "abc")
        self.assertTrue(result["screeningCandidate"]["adaptiveCache"])
        self.assertEqual(result["productionVerdict"], "HOLD")
        self.populate(ratio=0.59)
        self.assertFalse(
            evaluate(self.root, "abc")["screeningCandidate"]["adaptiveCache"]
        )

    def test_segment_failure_is_not_hidden_by_aggregate(self):
        self.populate(adaptive_busy=25, current_busy=25)
        self.assertIsNone(evaluate(self.root, "abc")["screeningCandidate"])

    def test_wrong_sha_or_missing_cell_fails(self):
        with self.assertRaisesRegex(ValueError, "missing"):
            evaluate(self.root, "abc")
        self.populate()
        with self.assertRaisesRegex(ValueError, "SHA"):
            evaluate(self.root, "other")


if __name__ == "__main__":
    unittest.main()
