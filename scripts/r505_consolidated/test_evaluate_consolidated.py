"""Unit tests for R505-07 consolidated verdict evaluator."""

from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from evaluate_consolidated import (
    ALL_SCENARIOS,
    COLD_SEGMENTS,
    FAULT_SCENARIOS,
    MEMORY_LIMIT_BYTES,
    POLICIES,
    evaluate_consolidated,
    expected_budget_ms,
    render_markdown,
)

SHA = "d" * 40
SOURCE_RUN_ID = 48247783427
RESOURCE_RUN_ID = 48248997812


def make_group(
    attempts: int,
    budget: int,
    attempt_p95: float = 120.0,
    success_p95: float = 115.0,
    controlled_503: int = 0,
    unexpected: int = 0,
    passed: bool = True,
) -> dict:
    return {
        "attempts": attempts,
        "successes": attempts - controlled_503 - unexpected,
        "controlled503": controlled_503,
        "unexpected": unexpected,
        "controlled503Rate": controlled_503 / attempts,
        "attemptP95Ms": attempt_p95,
        "successP95Ms": success_p95,
        "budgetMs": budget,
        "passed": passed,
    }


def make_groups(
    scenario: str,
    clients: int,
    *,
    fail_segment: str | None = None,
    controlled_503_on_segment: int = 0,
) -> dict:
    waves = 240 if clients == 5 else 120
    cold_total = waves * (clients - 2)
    counts = dict(
        zip(COLD_SEGMENTS, (cold_total * n // 100 for n in (30, 20, 20, 15, 15)))
    )
    groups = {}
    total_503 = 0
    any_cold_fail = False
    for seg in COLD_SEGMENTS:
        budget = expected_budget_ms(scenario, seg)
        c503 = controlled_503_on_segment if seg == fail_segment else 0
        total_503 += c503
        seg_passed = seg != fail_segment
        if not seg_passed:
            any_cold_fail = True
        groups[seg] = make_group(
            counts[seg],
            budget,
            attempt_p95=120.0 if seg_passed else budget + 50.0,
            success_p95=115.0,
            controlled_503=c503,
            passed=seg_passed,
        )
    cold_budget = expected_budget_ms(scenario, "cold")
    groups["cold"] = make_group(
        cold_total,
        cold_budget,
        attempt_p95=120.0 if not any_cold_fail else cold_budget + 50.0,
        success_p95=115.0,
        controlled_503=total_503,
        passed=not any_cold_fail,
    )
    groups["warm"] = make_group(waves, 200, attempt_p95=50.0, success_p95=50.0)
    groups["detail"] = make_group(waves, 150, attempt_p95=40.0, success_p95=40.0)
    return groups


def build_verdicts(
    *,
    candidate_fail_cell: tuple[str, int, int] | None = ("slow", 10, 2),
    raw_root: Path | None = None,
) -> tuple[dict, dict, dict]:
    healthy_rows = []
    fault_rows = []
    resource_rows = []
    idx = 0
    for scenario in ALL_SCENARIOS:
        for clients in (5, 10):
            waves = 240 if clients == 5 else 120
            for round_no in (1, 2, 3):
                schedule = [
                    [{"group": "warm"} for _ in range(clients)] for _ in range(waves)
                ]
                for policy in POLICIES:
                    idx += 1
                    release_id = f"00000000-0000-4000-8000-{idx:012x}"
                    is_fail = policy == "candidate" and candidate_fail_cell == (
                        scenario,
                        clients,
                        round_no,
                    )
                    groups = make_groups(
                        scenario,
                        clients,
                        fail_segment="missing" if is_fail else None,
                        controlled_503_on_segment=20 if is_fail else 0,
                    )
                    perf_row = {
                        "clients": clients,
                        "round": round_no,
                        "policy": policy,
                        "passed": not is_fail,
                        "groups": groups,
                        "routePassed": True,
                        "esSuccesses": waves * (clients - 1)
                        if scenario not in FAULT_SCENARIOS
                        else 0,
                        "remoteFailures": 0
                        if scenario not in ("transport", "slow")
                        else 1,
                        "connectionTimeouts": 0,
                        "elapsedSeconds": float(waves) + 0.5,
                        "releaseId": release_id,
                        "mavenExitCode": 0,
                    }
                    if scenario == "healthy":
                        healthy_rows.append(perf_row)
                    else:
                        perf_row["scenario"] = scenario
                        perf_row["recoveryPassed"] = True
                        perf_row["recoveryProbeMs"] = 1234.5
                        fault_rows.append(perf_row)

                    pg_peak = 160_000_000 if policy == "control" else 155_000_000
                    es_peak = 1_550_000_000 if policy == "control" else 1_551_000_000
                    resource_rows.append(
                        {
                            "scenario": scenario,
                            "clients": clients,
                            "round": round_no,
                            "policy": policy,
                            "releaseId": release_id,
                            "esClusterUuid": f"cluster-{idx}",
                            "esContainerId": f"{idx:064x}",
                            "pg": {
                                "peakBytes": pg_peak,
                                "limitBytes": MEMORY_LIMIT_BYTES,
                                "peakPercent": 100.0 * pg_peak / MEMORY_LIMIT_BYTES,
                                "memoryEvents": {"oom": 0, "oom_kill": 0},
                                "oomObserved": False,
                                "passed": True,
                            },
                            "es": {
                                "peakBytes": es_peak,
                                "limitBytes": MEMORY_LIMIT_BYTES,
                                "peakPercent": 100.0 * es_peak / MEMORY_LIMIT_BYTES,
                                "memoryEvents": {"oom": 0, "oom_kill": 0},
                                "oomObserved": False,
                                "dockerOomKilled": False,
                                "passed": True,
                            },
                            "esCpuLifetimeSeconds": 45.2,
                            "esCpuThrottledPeriods": 0,
                            "esCpuThrottledSeconds": 0.0,
                            "appCpuMeasuredSeconds": 22.1,
                            "jvmMaxHeapBytes": 768 * 1024**2,
                            "jvmHeapEndBytes": 200_000_000,
                            "timedMavenMaxRssKiB": 650000,
                            "connectionTimeouts": 0,
                            "mavenExitCode": 0,
                            "oomOrKilledProcessObserved": False,
                            "passed": True,
                        }
                    )
                    if raw_root is not None:
                        folder_name = (
                            f"r505-healthy-full-{clients}-round-{round_no}"
                            if scenario == "healthy"
                            else f"r505-fault-{scenario}-{clients}-round-{round_no}"
                        )
                        target = raw_root / folder_name / policy
                        target.mkdir(parents=True, exist_ok=True)
                        samples = [
                            {"wave": w, "slot": s, "group": "warm"}
                            for w in range(waves)
                            for s in range(clients)
                        ]
                        (target / "cell.json").write_text(
                            json.dumps(
                                {
                                    "sha": SHA,
                                    "mode": "FULL_CELL",
                                    "scenario": scenario,
                                    "clients": clients,
                                    "round": round_no,
                                    "policy": policy,
                                    "waves": waves,
                                    "offeredRequests": 1200,
                                    "completedRequests": 1200,
                                    "releaseId": release_id,
                                    "schedule": schedule,
                                    "samples": samples,
                                }
                            ),
                            encoding="utf-8",
                        )

    candidate_fault_pass = candidate_fail_cell is None
    healthy_verdict = {
        "sha": SHA,
        "expectedCells": 12,
        "observedCells": 12,
        "evidenceComplete": True,
        "problems": [],
        "policies": {"control": True, "candidate": True},
        "rows": healthy_rows,
        "verdict": "PASS",
    }
    fault_verdict = {
        "sha": SHA,
        "healthySha": SHA,
        "expectedCells": 48,
        "observedCells": 48,
        "evidenceComplete": True,
        "problems": [],
        "policies": {"control": True, "candidate": candidate_fault_pass},
        "rows": fault_rows,
        "verdict": "PASS",
    }
    resource_verdict = {
        "sourceSha": SHA,
        "sourceRunId": SOURCE_RUN_ID,
        "sourceCompleted": True,
        "expectedCells": 60,
        "observedCells": 60,
        "evidenceComplete": True,
        "problems": [],
        "performanceEvidenceProblems": [],
        "resourcePolicies": {"control": True, "candidate": True},
        "performancePolicies": {"control": True, "candidate": candidate_fault_pass},
        "eligiblePolicies": {"control": True, "candidate": candidate_fault_pass},
        "rows": resource_rows,
        "resourceVerdict": "PASS",
        "combinedVerdict": "PASS",
    }
    return healthy_verdict, fault_verdict, resource_verdict


class ConsolidatedVerdictTest(unittest.TestCase):
    def test_control_only_eligible_with_raw_schedules(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "PASS")
            self.assertTrue(verdict["evidenceComplete"])
            self.assertTrue(verdict["rawPairedSchedulesVerified"])
            self.assertEqual(verdict["rawCellsVerified"], 60)
            self.assertEqual(verdict["observedAttempts"], 72000)
            self.assertEqual(
                verdict["eligiblePolicies"], {"control": True, "candidate": False}
            )
            self.assertEqual(verdict["recommendedSyntheticMvpPolicy"], "control")
            self.assertEqual(verdict["candidateDefault"], "OFF")
            self.assertEqual(verdict["scale50kVerdict"], "HOLD")
            self.assertEqual(verdict["realHsk1Acceptance"], "BLOCKED")
            self.assertEqual(verdict["independentQaVerdict"], "HOLD")
            self.assertEqual(verdict["mergeVerdict"], "HOLD")
            self.assertEqual(len(verdict["policies"]["control"]["failingCells"]), 0)
            self.assertEqual(len(verdict["policies"]["candidate"]["failingCells"]), 1)
            md = render_markdown(verdict)
            self.assertIn("R505-07 Consolidated Synthetic MVP Verdict", md)
            self.assertIn("`control`", md)
            self.assertIn("`slow` / 10 clients / round 2", md)

    def test_both_eligible_prefers_simpler_control(self) -> None:
        healthy, fault, resource = build_verdicts(candidate_fail_cell=None)
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "PASS")
        self.assertEqual(
            verdict["eligiblePolicies"], {"control": True, "candidate": True}
        )
        self.assertEqual(verdict["recommendedSyntheticMvpPolicy"], "control")

    def test_unpaired_raw_schedule_fails_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            cand_cell = root / "r505-healthy-full-5-round-1" / "candidate" / "cell.json"
            data = json.loads(cand_cell.read_text(encoding="utf-8"))
            data["schedule"][0][0]["group"] = "detail"
            cand_cell.write_text(json.dumps(data), encoding="utf-8")
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
            self.assertFalse(verdict["evidenceComplete"])
            self.assertFalse(verdict["rawPairedSchedulesVerified"])
            self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])

    def test_reused_release_id_or_wrong_sha_fails_closed(self) -> None:
        healthy, fault, resource = build_verdicts()
        resource["rows"][1]["releaseId"] = resource["rows"][0]["releaseId"]
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict["evidenceComplete"])

        healthy2, fault2, resource2 = build_verdicts()
        fault2["healthySha"] = "e" * 40
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict2["evidenceComplete"])

    def test_missing_cell_cannot_pass(self) -> None:
        healthy, fault, resource = build_verdicts()
        fault["rows"].pop()
        fault["observedCells"] = 47
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict["evidenceComplete"])
        self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])

    def test_both_policies_failing_holds_recommendation(self) -> None:
        healthy, fault, resource = build_verdicts(candidate_fail_cell=("slow", 10, 2))
        fault["policies"]["control"] = False
        resource["eligiblePolicies"]["control"] = False
        fault["rows"][0]["passed"] = False
        fault["rows"][0]["groups"]["missing"]["passed"] = False
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertEqual(
            verdict["eligiblePolicies"], {"control": False, "candidate": False}
        )
        self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])
        self.assertEqual(len(verdict["policies"]["control"]["failingCells"]), 1)

    def test_segment_503_failure_preserved_in_candidate_summary(self) -> None:
        healthy, fault, resource = build_verdicts(candidate_fail_cell=("slow", 10, 2))
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        cand_missing = verdict["policies"]["candidate"]["regimes"]["fault"]["missing"]
        self.assertEqual(cand_missing["failedCells"], 1)
        self.assertGreater(cand_missing["worstControlled503"]["percent"], 10.0)
        self.assertEqual(
            verdict["policies"]["control"]["regimes"]["fault"]["warm"][
                "totalControlled503"
            ],
            0,
        )
        self.assertEqual(
            verdict["policies"]["control"]["regimes"]["fault"]["detail"][
                "totalControlled503"
            ],
            0,
        )


if __name__ == "__main__":
    unittest.main()
