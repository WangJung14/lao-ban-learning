import unittest

from verify_consolidated import select_run, verify_full, verify_resource


class ConsolidatedEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.full = {
            "sha": "abc",
            "mode": "FULL",
            "pool": 5,
            "rows": 101,
            "failedRows": 0,
            "baselineOk": True,
            "controlsOk": True,
            "warmVerdict": "WARM_TARGETS_MET",
            "scopedVerdict": "SCOPED_WARM_TARGETS_MET",
        }

    def test_full_rejects_wrong_sha_and_failed_rows(self):
        verify_full(self.full, "abc")
        with self.assertRaisesRegex(ValueError, "SHA"):
            verify_full(self.full, "other")
        self.full["failedRows"] = 1
        with self.assertRaisesRegex(ValueError, "rows"):
            verify_full(self.full, "abc")

    def test_latest_exact_run_not_previous_success(self):
        good = {
            "head_sha": "abc",
            "event": "push",
            "run_number": 1,
            "run_attempt": 1,
            "id": 1,
            "status": "completed",
            "conclusion": "success",
        }
        other = dict(good, head_sha="other", run_number=3)
        self.assertEqual(select_run([good, other], "abc")["id"], 1)
        latest = dict(good, run_number=2, id=2, conclusion="failure")
        with self.assertRaisesRegex(ValueError, "failure"):
            select_run([good, latest], "abc")

    def test_resource_diagnostic_failure_is_not_production_approval(self):
        data = {
            "sha": "abc",
            "profile": "lean",
            "pool": 5,
            "early": True,
            "evidenceValid": True,
            "productionVerdict": "HOLD",
            "screeningVerdict": "REFERENCES_NOT_MET",
        }
        self.assertEqual(
            verify_resource(data, "abc", "lean", 5, True), "REFERENCES_NOT_MET"
        )
        data["productionVerdict"] = "GO"
        with self.assertRaisesRegex(ValueError, "production"):
            verify_resource(data, "abc", "lean", 5, True)


if __name__ == "__main__":
    unittest.main()
