import unittest

from evaluate import expected_rows, validate_report


def fixture():
    return {
        "sha": "a" * 40,
        "datasetWords": 504,
        "datasetCharacters": 300,
        "links": 828,
        "poolSize": 5,
        "warmupSeconds": 30,
        "steadySeconds": 120,
        "mode": "FULL",
        "recoveryVerified": True,
        "oracleVerified": True,
        "projectionBuildMs": 100,
        "activationMs": 1,
        "indexBuildMs": 100,
        "rebuildMs": 100,
        "indexBytes": 1000,
        "projectionKeyCount": 804,
        "measurements": [
            {
                "engine": e,
                "scenario": s,
                "workers": w,
                "poolSize": 5,
                "elapsedSeconds": 120,
                "requests": 120,
                "statuses": {"200": 120},
                "errorRate": 0,
                "successPerSecond": 1,
                "esSuccesses": 120 if e == "ES" else 0,
                "parityErrors": 0,
                "clientFailures": {},
                "p50Ms": 10,
                "p95Ms": 50,
                "p99Ms": 100,
                "attemptP95Ms": 50,
                "selectCalls": 360,
                "meanSelectCallsPerAttempt": 3,
                "poolMetrics": {"connectionTimeouts": 0, "samples": 20, "maxActive": 5},
            }
            for e, s, w in sorted(expected_rows(504))
        ],
    }


class EvidenceTest(unittest.TestCase):
    def test_complete(self):
        rows = validate_report(fixture(), "a" * 40, 504, "FULL", 5)
        self.assertEqual(len(rows), 33)
        self.assertTrue(all(not r["failures"] for r in rows))

    def test_wrong_sha_and_incomplete(self):
        for change in ("sha", "recoveryVerified", "measurements", "steadySeconds"):
            report = fixture()
            report[change] = None if change != "measurements" else report[change][:-1]
            with self.subTest(change=change), self.assertRaises(ValueError):
                validate_report(report, "a" * 40, 504, "FULL", 5)

    def test_fallback_cannot_masquerade_as_es(self):
        report = fixture()
        next(r for r in report["measurements"] if r["engine"] == "ES")[
            "esSuccesses"
        ] = 0
        rows = validate_report(report, "a" * 40, 504, "FULL", 5)
        self.assertTrue(any("ROUTE_MISMATCH" in r["failures"] for r in rows))

    def test_parity_failure_invalidates_evidence(self):
        report = fixture()
        report["measurements"][0]["parityErrors"] = 1
        with self.assertRaises(ValueError):
            validate_report(report, "a" * 40, 504, "FULL", 5)

    def test_nfr_failure_not_hidden(self):
        report = fixture()
        row = next(
            r
            for r in report["measurements"]
            if r["engine"] == "ES" and r["workers"] == 20
        )
        row.update(p95Ms=201, p99Ms=250)
        checked = validate_report(report, "a" * 40, 504, "FULL", 5)
        self.assertTrue(any("P95" in r["failures"] for r in checked))


if __name__ == "__main__":
    unittest.main()
