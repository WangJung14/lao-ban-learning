import unittest

from verify_consolidated import (
    ADAPTIVE_REVIEW_SHA,
    select_run,
    verify_adaptive_rejection,
    verify_fairness_selection,
    verify_full,
    verify_resource,
)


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

    def test_fairness_gate_rejects_missing_candidate_and_bad_segment(self):
        control = {
            "fairAdmission": False,
            "cells": 6,
            "referencesMetEveryCell": False,
        }
        fair = {
            "fairAdmission": True,
            "cells": 6,
            "referencesMetEveryCell": True,
            "worstCold503": 0.04,
            "worstSegment503": 0.08,
            "worstBySegment": {
                key: 0.08
                for key in ("sequential", "random", "selective", "missing", "language")
            },
        }
        evidence = {
            "sha": "abc",
            "evidenceValid": True,
            "productionVerdict": "HOLD",
            "mergeVerdict": "HOLD",
            "selectionVerdict": "REPEATABLE_SYNTHETIC_REFERENCES_MET",
            "policies": [control, fair],
            "screeningCandidate": fair,
        }
        self.assertIs(verify_fairness_selection(evidence, "abc"), fair)
        with self.assertRaisesRegex(ValueError, "SHA"):
            verify_fairness_selection(evidence, "other")
        fair["worstBySegment"]["missing"] = 0.11
        with self.assertRaisesRegex(ValueError, "segment"):
            verify_fairness_selection(evidence, "abc")
        fair["worstBySegment"]["missing"] = 0.08
        evidence["screeningCandidate"] = None
        with self.assertRaisesRegex(ValueError, "no fairness candidate"):
            verify_fairness_selection(evidence, "abc")

    def test_historical_adaptive_rejection_is_not_a_policy_approval(self):
        data = {
            "sha": ADAPTIVE_REVIEW_SHA,
            "evidenceValid": True,
            "productionVerdict": "HOLD",
            "mergeVerdict": "HOLD",
            "selectionVerdict": "FURTHER_REMEDIATION_REQUIRED",
            "screeningCandidate": None,
            "policies": [
                {"adaptiveCache": flag, "cells": 6, "referencesMetEveryCell": False}
                for flag in (False, True)
            ],
        }
        self.assertEqual(
            verify_adaptive_rejection(data)["decision"], "ADAPTIVE_NOT_SELECTED"
        )
        data["sha"] = "abc"
        with self.assertRaisesRegex(ValueError, "SHA"):
            verify_adaptive_rejection(data)


if __name__ == "__main__":
    unittest.main()
