import sys
import tempfile
import unittest
from pathlib import Path

from evaluate_fault import cell, evaluate, healthy_policies

# Reuse the already reviewed healthy raw sample fixture, not the healthy evaluator.
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "r505"))
from test_evaluate_healthy import fixture  # noqa: E402


def healthy():
    return {
        "sha": "b" * 40,
        "verdict": "PASS",
        "evidenceComplete": True,
        "expectedCells": 12,
        "observedCells": 12,
        "prerequisites": "success/success",
        "jobs": "success",
        "problems": [],
        "policies": {"control": True, "candidate": False},
    }


def fault_fixture(scenario="missing"):
    data = fixture()
    data.update(
        scenario=scenario,
        esSuccesses=0,
        missingIndexes=1,
        notReady=959,
        recoveryVerified=True,
        recoveryProbeMs=100,
    )
    if scenario in ("transport", "slow"):
        data.update(missingIndexes=0, notReady=0, remoteFailures=1)
    elif scenario == "recovery":
        data.update(
            esSuccesses=960,
            missingIndexes=0,
            notReady=0,
            preMeasurementRecoveryMs=100,
        )
    return data


class FaultEvidenceTest(unittest.TestCase):
    def check(self, data):
        return cell(data, "a" * 40, 5, 1, "control", data["scenario"])

    def test_all_scenarios(self):
        for scenario in ("missing", "transport", "slow", "recovery"):
            with self.subTest(scenario=scenario):
                self.assertTrue(self.check(fault_fixture(scenario))["passed"])

    def test_segment_rejection_not_hidden_by_aggregate(self):
        data = fault_fixture()
        rows = [r for r in data["samples"] if r["group"] == "missing"]
        for row in rows[:11]:
            row["status"] = 503
        result = self.check(data)
        self.assertTrue(result["groups"]["cold"]["passed"])
        self.assertFalse(result["groups"]["missing"]["passed"])
        self.assertFalse(result["passed"])

    def test_controlled_503_allowed_only_in_cold_fault(self):
        data = fault_fixture()
        rows = [r for r in data["samples"] if r["group"] == "missing"]
        for row in rows[:10]:
            row["status"] = 503
        self.assertTrue(self.check(data)["passed"])
        next(r for r in data["samples"] if r["group"] == "warm")["status"] = 503
        self.assertFalse(self.check(data)["passed"])
        data = fault_fixture("recovery")
        data["samples"][0]["status"] = 503
        self.assertFalse(self.check(data)["passed"])

    def test_error_and_attempt_latency(self):
        data = fault_fixture("slow")
        rows = [r for r in data["samples"] if r["group"] == "missing"]
        for row in rows[:10]:
            row.update(status=503, nanos=1_001_000_000)
        result = self.check(data)
        self.assertTrue(result["groups"]["missing"]["successP95Ms"] <= 1000)
        self.assertFalse(result["passed"])
        data = fault_fixture()
        data["samples"][0].update(status=503, failure="UNEXPECTED_STATUS_OR_PROBLEM")
        self.assertFalse(self.check(data)["passed"])

    def test_route_and_recovery_proof_are_required(self):
        data = fault_fixture()
        data["missingIndexes"] = 0
        self.assertFalse(self.check(data)["passed"])
        data = fault_fixture("transport")
        data["remoteFailures"] = 0
        self.assertFalse(self.check(data)["passed"])
        data = fault_fixture()
        data["recoveryVerified"] = False
        self.assertFalse(self.check(data)["passed"])
        data = fault_fixture()
        data["recoveryProbeMs"] = 45001
        self.assertFalse(self.check(data)["passed"])

    def test_stale_and_missing_evidence(self):
        data = fault_fixture()
        data["sha"] = "c" * 40
        with self.assertRaises(ValueError):
            self.check(data)
        with self.assertRaises(ValueError):
            healthy_policies(healthy(), "c" * 40)
        with tempfile.TemporaryDirectory() as directory:
            result = evaluate(Path(directory), "a" * 40, healthy(), "b" * 40, "success")
        self.assertFalse(result["evidenceComplete"])
        self.assertEqual(result["verdict"], "HOLD")

    def test_missing_healthy_gate_fails_closed(self):
        prior = healthy()
        prior["verdict"] = "HOLD"
        with self.assertRaises(ValueError):
            healthy_policies(prior, "b" * 40)
        with tempfile.TemporaryDirectory() as directory:
            result = evaluate(Path(directory), "a" * 40, prior, "b" * 40, "blocked")
        self.assertEqual(result["verdict"], "HOLD")
        self.assertEqual(result["healthyEligible"], {"control": False, "candidate": False})


if __name__ == "__main__":
    unittest.main()
