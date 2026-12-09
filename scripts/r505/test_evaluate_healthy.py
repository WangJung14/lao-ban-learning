import tempfile
import unittest
from pathlib import Path

from evaluate_healthy import cell, evaluate


def fixture():
    groups = (
        ["sequential"] * 216
        + ["random"] * 144
        + ["selective"] * 144
        + ["missing"] * 108
        + ["language"] * 108
    )
    schedule = [
        [{"group": group} for group in groups[wave * 3 : wave * 3 + 3]]
        + [{"group": "warm"}, {"group": "detail"}]
        for wave in range(240)
    ]
    samples = [
        {
            "wave": wave,
            "slot": slot,
            "group": query["group"],
            "status": 200,
            "nanos": 100_000_000,
            "failure": None,
        }
        for wave, queries in enumerate(schedule)
        for slot, query in enumerate(queries)
    ]
    return {
        "sha": "a" * 40,
        "scenario": "healthy",
        "mode": "FULL_CELL",
        "clients": 5,
        "round": 1,
        "policy": "control",
        "waves": 240,
        "datasetWords": 504,
        "datasetCharacters": 300,
        "links": 828,
        "poolSize": 5,
        "schedule": schedule,
        "samples": samples,
        "offeredRequests": 1200,
        "completedRequests": 1200,
        "elapsedSeconds": 240.1,
        "routeVerified": True,
        "esSuccesses": 960,
        "remoteFailures": 0,
        "missingIndexes": 0,
        "notReady": 0,
        "circuitOrBusy": 0,
        "connectionTimeouts": 0,
        "completed": True,
        "correctnessPassed": True,
        "requiredAvailabilityPassed": True,
        "cellLatencyAvailabilityPassed": True,
        "releaseId": "test",
    }


class HealthyEvidenceTest(unittest.TestCase):
    def check(self, data):
        return cell(data, "a" * 40, 5, 1, "control")

    def test_valid_cell(self):
        self.assertTrue(self.check(fixture())["passed"])

    def test_one_hidden_fallback_fails(self):
        data = fixture()
        data["esSuccesses"] -= 1
        data["remoteFailures"] = 1
        self.assertFalse(self.check(data)["passed"])

    def test_group_latency_cannot_be_averaged_away(self):
        data = fixture()
        for row in data["samples"]:
            if row["group"] == "detail":
                row["nanos"] = 151_000_000
        self.assertFalse(self.check(data)["passed"])

    def test_503_and_parity_mismatch_fail(self):
        for status, failure in ((503, None), (200, "PARITY_MISMATCH")):
            data = fixture()
            data["samples"][0].update(status=status, failure=failure)
            self.assertFalse(self.check(data)["passed"])

    def test_duplicate_slot_fails_closed(self):
        data = fixture()
        data["samples"][1] = data["samples"][0]
        with self.assertRaises(ValueError):
            self.check(data)

    def test_smoke_or_missing_cells_cannot_pass(self):
        data = fixture()
        data["mode"] = "SMOKE"
        with self.assertRaises(ValueError):
            self.check(data)
        with tempfile.TemporaryDirectory() as directory:
            result = evaluate(Path(directory), "a" * 40, "success/failure", "skipped")
        self.assertEqual(result["verdict"], "HOLD")
        self.assertFalse(result["evidenceComplete"])


if __name__ == "__main__":
    unittest.main()
