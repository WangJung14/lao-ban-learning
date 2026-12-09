"""Unit and mutation/adversarial tests for hardened R505-07 consolidated evaluator."""

from __future__ import annotations

import copy
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from evaluate_consolidated import (
    ALL_GROUPS,
    ALL_SCENARIOS,
    COLD_SEGMENTS,
    FAULT_SCENARIOS,
    JVM_MAX_HEAP_BYTES,
    MEMORY_LIMIT_BYTES,
    POLICIES,
    compute_p95_ms,
    evaluate_consolidated,
    expected_budget_ms,
    is_finite_number,
    render_markdown,
    safe_float,
    safe_percent,
    safe_ratio,
)

SHA = "d" * 40
SOURCE_RUN_ID = 48247783427
RESOURCE_RUN_ID = 48248997812
EVENTS_CLEAN = "low 0\nhigh 0\nmax 0\noom 0\noom_kill 0\noom_group_kill 0"


def build_wave_schedule(clients: int) -> list[list[dict[str, str]]]:
    waves = 240 if clients == 5 else 120
    cold_per_wave = clients - 2
    cold_total = waves * cold_per_wave
    cold_pool: list[str] = []
    for seg, pct in zip(COLD_SEGMENTS, (30, 20, 20, 15, 15)):
        cold_pool.extend([seg] * (cold_total * pct // 100))
    schedule: list[list[dict[str, str]]] = []
    cursor = 0
    for _ in range(waves):
        wave = [{"group": "warm"}, {"group": "detail"}]
        for _ in range(cold_per_wave):
            wave.append({"group": cold_pool[cursor]})
            cursor += 1
        schedule.append(wave)
    return schedule


def build_raw_samples_and_groups(
    scenario: str,
    clients: int,
    schedule: list[list[dict[str, str]]],
    *,
    fail_segment: str | None = None,
    controlled_503_on_segment: int = 0,
    latency_override_ns: dict[str, int] | None = None,
) -> tuple[list[dict], dict]:
    samples: list[dict] = []
    by_group: dict[str, list[dict]] = {
        g: [] for g in (*COLD_SEGMENTS, "warm", "detail")
    }
    seg_503_remaining = controlled_503_on_segment
    for wave_idx, wave in enumerate(schedule):
        for slot_idx, item in enumerate(wave):
            group = item["group"]
            status = 200
            nanos = 45_000_000
            sql_exec = 3
            sql_sel = 3
            if group == "warm":
                nanos = 35_000_000
                sql_exec = 1
                sql_sel = 1
            elif group == "detail":
                nanos = 25_000_000
                sql_exec = 2
                sql_sel = 2
            if latency_override_ns and group in latency_override_ns:
                nanos = latency_override_ns[group]
            if group == fail_segment and seg_503_remaining > 0:
                status = 503
                seg_503_remaining -= 1
            sample = {
                "wave": wave_idx,
                "slot": slot_idx,
                "group": group,
                "status": status,
                "failure": None,
                "nanos": nanos,
                "sqlExecutions": sql_exec,
                "sqlSelects": sql_sel,
            }
            samples.append(sample)
            by_group[group].append(sample)

    groups: dict[str, dict] = {}
    for group in ALL_GROUPS:
        rows = (
            [s for seg in COLD_SEGMENTS for s in by_group[seg]]
            if group == "cold"
            else by_group[group]
        )
        good = [s for s in rows if s["status"] == 200 and s["failure"] is None]
        c503 = sum(s["status"] == 503 and s["failure"] is None for s in rows)
        unexpected = len(rows) - len(good) - c503
        all_p95 = compute_p95_ms([s["nanos"] for s in rows])
        good_p95 = compute_p95_ms([s["nanos"] for s in good]) if good else None
        budget = expected_budget_ms(scenario, group)
        allowed = scenario in FAULT_SCENARIOS and group not in ("warm", "detail")
        passed = (
            len(rows) >= 100
            and unexpected == 0
            and c503 * 10 <= (len(rows) if allowed else 0)
            and all_p95 <= budget
            and good_p95 is not None
            and good_p95 <= budget
        )
        groups[group] = {
            "attempts": len(rows),
            "successes": len(good),
            "controlled503": c503,
            "unexpected": unexpected,
            "controlled503Rate": c503 / len(rows),
            "attemptP95Ms": all_p95,
            "successP95Ms": good_p95,
            "budgetMs": budget,
            "maxSqlExecutions": max(s["sqlExecutions"] for s in rows),
            "maxSqlSelects": max(s["sqlSelects"] for s in rows),
            "passed": passed,
        }
    return samples, groups


def build_verdicts(
    *,
    candidate_fail_cell: tuple[str, int, int] | None = ("slow", 10, 2),
    raw_root: Path | None = None,
) -> tuple[dict, dict, dict]:
    healthy_rows = []
    fault_rows = []
    resource_rows = []
    schedules_by_clients = {c: build_wave_schedule(c) for c in (5, 10)}
    idx = 0

    for scenario in ALL_SCENARIOS:
        fault = scenario in FAULT_SCENARIOS
        for clients in (5, 10):
            waves = 240 if clients == 5 else 120
            schedule = schedules_by_clients[clients]
            search_count = waves * (clients - 1)
            for round_no in (1, 2, 3):
                for policy in POLICIES:
                    idx += 1
                    release_id = f"00000000-0000-4000-8000-{idx:012x}"
                    is_fail = policy == "candidate" and candidate_fail_cell == (
                        scenario,
                        clients,
                        round_no,
                    )
                    samples, groups = build_raw_samples_and_groups(
                        scenario,
                        clients,
                        schedule,
                        fail_segment="missing" if is_fail else None,
                        controlled_503_on_segment=20 if is_fail else 0,
                    )
                    cell_passed = all(g["passed"] for g in groups.values())
                    es_successes = search_count if not fault else 0
                    missing_indexes = 1 if scenario == "missing" else 0
                    not_ready = 1 if scenario == "missing" else 0
                    remote_failures = 1 if scenario in ("transport", "slow") else 0

                    perf_row = {
                        "clients": clients,
                        "round": round_no,
                        "policy": policy,
                        "passed": cell_passed,
                        "groups": groups,
                        "routePassed": True,
                        "esSuccesses": es_successes,
                        "remoteFailures": remote_failures,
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
                    cluster_uuid = f"cluster-{idx}"
                    container_id = f"{idx:064x}"
                    resource_rows.append(
                        {
                            "scenario": scenario,
                            "clients": clients,
                            "round": round_no,
                            "policy": policy,
                            "releaseId": release_id,
                            "esClusterUuid": cluster_uuid,
                            "esContainerId": container_id,
                            "pg": {
                                "peakBytes": pg_peak,
                                "limitBytes": MEMORY_LIMIT_BYTES,
                                "peakPercent": 100.0 * pg_peak / MEMORY_LIMIT_BYTES,
                                "memoryEvents": {
                                    "low": 0,
                                    "high": 0,
                                    "max": 0,
                                    "oom": 0,
                                    "oom_kill": 0,
                                    "oom_group_kill": 0,
                                },
                                "oomObserved": False,
                                "passed": True,
                            },
                            "es": {
                                "peakBytes": es_peak,
                                "limitBytes": MEMORY_LIMIT_BYTES,
                                "peakPercent": 100.0 * es_peak / MEMORY_LIMIT_BYTES,
                                "memoryEvents": {
                                    "low": 0,
                                    "high": 0,
                                    "max": 0,
                                    "oom": 0,
                                    "oom_kill": 0,
                                    "oom_group_kill": 0,
                                },
                                "oomObserved": False,
                                "dockerOomKilled": False,
                                "passed": True,
                            },
                            "esCpuLifetimeSeconds": 45.2,
                            "esCpuThrottledPeriods": 0,
                            "esCpuThrottledSeconds": 0.0,
                            "appCpuMeasuredSeconds": 22.1,
                            "jvmMaxHeapBytes": JVM_MAX_HEAP_BYTES,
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
                        cell_payload = {
                            "sha": SHA,
                            "mode": "FULL_CELL",
                            "scenario": scenario,
                            "clients": clients,
                            "round": round_no,
                            "policy": policy,
                            "waves": waves,
                            "datasetWords": 504,
                            "datasetCharacters": 300,
                            "links": 828,
                            "poolSize": 5,
                            "offeredRequests": 1200,
                            "completedRequests": 1200,
                            "completed": True,
                            "elapsedSeconds": float(waves) + 0.5,
                            "releaseId": release_id,
                            "schedule": schedule,
                            "samples": samples,
                            "groups": groups,
                            "routeVerified": True,
                            "esSuccesses": es_successes,
                            "remoteFailures": remote_failures,
                            "missingIndexes": missing_indexes,
                            "notReady": not_ready,
                            "circuitOrBusy": 0,
                            "recoveryVerified": True,
                            "recoveryProbeMs": 1234.5,
                            "preMeasurementRecoveryMs": 1234.5,
                            "connectionTimeouts": 0,
                            "correctnessPassed": True,
                            "requiredAvailabilityPassed": cell_passed,
                            "cellLatencyAvailabilityPassed": cell_passed,
                            "dbMemoryPeakBytes": pg_peak,
                            "dbMemoryLimit": MEMORY_LIMIT_BYTES,
                            "dbMemoryEvents": EVENTS_CLEAN,
                            "jvmMaxHeapBytes": JVM_MAX_HEAP_BYTES,
                            "jvmHeapUsedAfterBytes": 200_000_000,
                            "processCpuSeconds": 22.1,
                        }
                        files = {
                            "cell.json": json.dumps(cell_payload),
                            "es-memory.peak": str(es_peak),
                            "es-memory.max": str(MEMORY_LIMIT_BYTES),
                            "es-memory.events": EVENTS_CLEAN,
                            "es-oom-killed.txt": "false",
                            "es-cpu.max": "200000 100000",
                            "es-cpu.stat": (
                                "usage_usec 45200000\nnr_periods 100\n"
                                "nr_throttled 0\nthrottled_usec 0"
                            ),
                            "exit-code.txt": "0",
                            "process-time.txt": (
                                "Maximum resident set size (kbytes): 650000\n"
                                "Exit status: 0"
                            ),
                            "maven.log": "BUILD SUCCESS",
                            "elasticsearch.log": "started",
                            "es-container-id.txt": container_id,
                            "es-identity.json": json.dumps(
                                {
                                    "cluster_name": "laoban-r0710-spike",
                                    "cluster_uuid": cluster_uuid,
                                    "version": {"number": "8.19.26"},
                                }
                            ),
                        }
                        for name, content in files.items():
                            (target / name).write_text(content, encoding="utf-8")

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


class ConsolidatedVerdictMutationTest(unittest.TestCase):
    def test_valid_full_raw_and_summary_recomputation_selects_control(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "PASS")
            self.assertTrue(verdict["evidenceComplete"])
            self.assertTrue(verdict["rawPairedSchedulesVerified"])
            self.assertTrue(verdict["rawSamplesAndResourcesRecomputed"])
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
            ctrl_sql = verdict["policies"]["control"]["resources"]["diagnostics"][
                "rawSqlDiagnostics"
            ]
            self.assertEqual(ctrl_sql["maxSqlExecutions"], 3)
            self.assertEqual(ctrl_sql["maxSqlSelects"], 3)
            self.assertEqual(ctrl_sql["byGroup"]["warm"]["maxSqlExecutions"], 1)
            self.assertEqual(ctrl_sql["byGroup"]["detail"]["maxSqlSelects"], 2)
            md = render_markdown(verdict)
            self.assertIn("`slow` / 10 clients / round 2", md)
            self.assertIn("maxSqlExecutions=3, maxSqlSelects=3", md)

    def test_both_eligible_prefers_simpler_control(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(
                candidate_fail_cell=None, raw_root=root
            )
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "PASS")
            self.assertTrue(verdict["evidenceComplete"])
            self.assertTrue(verdict["rawSamplesAndResourcesRecomputed"])
            self.assertEqual(verdict["rawCellsVerified"], 60)
            self.assertEqual(
                verdict["eligiblePolicies"], {"control": True, "candidate": True}
            )
            self.assertEqual(verdict["recommendedSyntheticMvpPolicy"], "control")
            md = render_markdown(verdict)
            self.assertIn("`PASS`", md)

    def test_omitted_raw_root_is_non_gating_and_returns_hold(self) -> None:
        # Complete, consistent summary verdicts without raw evidence must never PASS.
        healthy, fault, resource = build_verdicts(candidate_fail_cell=None)
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, raw_root=None
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict["evidenceComplete"])
        self.assertFalse(verdict["rawPairedSchedulesVerified"])
        self.assertFalse(verdict["rawSamplesAndResourcesRecomputed"])
        self.assertEqual(verdict["rawCellsVerified"], 0)
        self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])
        self.assertEqual(
            verdict["eligiblePolicies"], {"control": False, "candidate": False}
        )
        self.assertTrue(any("raw evidence missing" in p for p in verdict["problems"]))
        md = render_markdown(verdict)
        self.assertIn("`HOLD`", md)

        # CLI must reject omitted --raw-root with non-zero exit code.
        script = Path(__file__).resolve().parent / "evaluate_consolidated.py"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            healthy_p = tmp_dir / "healthy.json"
            fault_p = tmp_dir / "fault.json"
            resource_p = tmp_dir / "resource.json"
            out_p = tmp_dir / "out.json"
            healthy_p.write_text(json.dumps(healthy), encoding="utf-8")
            fault_p.write_text(json.dumps(fault), encoding="utf-8")
            resource_p.write_text(json.dumps(resource), encoding="utf-8")
            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--output",
                    str(out_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(proc.returncode, 0)
            self.assertIn("--raw-root", proc.stderr)
            self.assertFalse(out_p.exists())

            # Nonexistent --raw-root directory must fail closed with HOLD + exit 1.
            missing_dir = tmp_dir / "does-not-exist"
            proc2 = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--raw-root",
                    str(missing_dir),
                    "--output",
                    str(out_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc2.returncode, 1)
            payload = json.loads(out_p.read_text(encoding="utf-8"))
            self.assertEqual(payload["consolidatedVerdict"], "HOLD")
            self.assertFalse(payload["evidenceComplete"])
            self.assertEqual(payload["rawCellsVerified"], 0)

    def test_partial_raw_evidence_fails_closed_hold(self) -> None:
        script = Path(__file__).resolve().parent / "evaluate_consolidated.py"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            raw_root = tmp_dir / "raw"
            healthy, fault, resource = build_verdicts(raw_root=raw_root)
            # Remove one raw cell (59/60 present).
            (
                raw_root / "r505-healthy-full-5-round-1" / "control" / "cell.json"
            ).unlink()
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, raw_root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
            self.assertFalse(verdict["evidenceComplete"])
            self.assertFalse(verdict["rawSamplesAndResourcesRecomputed"])
            self.assertEqual(verdict["rawCellsVerified"], 59)
            self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])
            self.assertTrue(any("59/60" in p for p in verdict["problems"]))
            md = render_markdown(verdict)
            self.assertIn("`HOLD`", md)

            # Verify CLI exits non-zero with structured HOLD report.
            healthy_p = tmp_dir / "healthy.json"
            fault_p = tmp_dir / "fault.json"
            resource_p = tmp_dir / "resource.json"
            out_p = tmp_dir / "out.json"
            md_p = tmp_dir / "out.md"
            healthy_p.write_text(json.dumps(healthy), encoding="utf-8")
            fault_p.write_text(json.dumps(fault), encoding="utf-8")
            resource_p.write_text(json.dumps(resource), encoding="utf-8")
            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--raw-root",
                    str(raw_root),
                    "--output",
                    str(out_p),
                    "--markdown-output",
                    str(md_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 1)
            self.assertNotIn("Traceback", proc.stderr)
            self.assertTrue(out_p.is_file())
            self.assertTrue(md_p.is_file())

    def test_mutation_forged_group_p95_attempt_and_success_detected(self) -> None:
        healthy, fault, resource = build_verdicts()
        healthy["rows"][0]["groups"]["detail"]["attemptP95Ms"] = 150.001
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict["evidenceComplete"])
        self.assertTrue(any("forged/inconsistent" in p for p in verdict["problems"]))

        healthy2, fault2, resource2 = build_verdicts()
        healthy2["rows"][0]["groups"]["warm"]["successP95Ms"] = 200.5
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict2["evidenceComplete"])

    def test_mutation_tampered_request_count_and_missing_group_fail_closed(
        self,
    ) -> None:
        healthy, fault, resource = build_verdicts()
        healthy["rows"][0]["groups"]["warm"]["attempts"] = 99
        healthy["rows"][0]["groups"]["warm"]["successes"] = 99
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict["evidenceComplete"])

        healthy2, fault2, resource2 = build_verdicts()
        del healthy2["rows"][0]["groups"]["language"]
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertTrue(
            any("missing required group" in p for p in verdict2["problems"])
        )

    def test_mutation_forged_503_on_healthy_protected_and_segment_fail_closed(
        self,
    ) -> None:
        # 1) Any 503 on healthy with forged passed=True must fail closed.
        healthy, fault, resource = build_verdicts()
        healthy["rows"][0]["groups"]["sequential"]["controlled503"] = 1
        healthy["rows"][0]["groups"]["sequential"]["successes"] -= 1
        healthy["rows"][0]["groups"]["cold"]["controlled503"] = 1
        healthy["rows"][0]["groups"]["cold"]["successes"] -= 1
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertTrue(any("forged/inconsistent" in p for p in verdict["problems"]))

        # 2) Any 503 on protected warm during fault with forged passed=True fails.
        healthy2, fault2, resource2 = build_verdicts()
        fault2["rows"][0]["groups"]["warm"]["controlled503"] = 1
        fault2["rows"][0]["groups"]["warm"]["successes"] -= 1
        fault2["rows"][0]["groups"]["warm"]["controlled503Rate"] = (
            1 / fault2["rows"][0]["groups"]["warm"]["attempts"]
        )
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")

        # 3) >10% 503 on one cold segment while aggregate cold <=10% fails even if flagged PASS.
        healthy3, fault3, resource3 = build_verdicts()
        row = fault3["rows"][0]
        seg = row["groups"]["missing"]
        bad_503 = seg["attempts"] // 10 + 1
        seg["controlled503"] = bad_503
        seg["successes"] = seg["attempts"] - bad_503
        seg["controlled503Rate"] = bad_503 / seg["attempts"]
        cold = row["groups"]["cold"]
        cold["controlled503"] = bad_503
        cold["successes"] = cold["attempts"] - bad_503
        cold["controlled503Rate"] = bad_503 / cold["attempts"]
        self.assertLessEqual(cold["controlled503Rate"], 0.10)
        verdict3 = evaluate_consolidated(
            healthy3, fault3, resource3, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict3["consolidatedVerdict"], "HOLD")
        self.assertTrue(any("forged/inconsistent" in p for p in verdict3["problems"]))

    def test_mutation_unexpected_error_and_forged_top_level_policy_flag(self) -> None:
        healthy, fault, resource = build_verdicts()
        fault["rows"][0]["groups"]["detail"]["unexpected"] = 1
        fault["rows"][0]["groups"]["detail"]["successes"] -= 1
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")

        # Forged top-level fault policies claiming candidate=True despite failing cell.
        healthy2, fault2, resource2 = build_verdicts(
            candidate_fail_cell=("slow", 10, 2)
        )
        fault2["policies"]["candidate"] = True
        resource2["performancePolicies"]["candidate"] = True
        resource2["eligiblePolicies"]["candidate"] = True
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertTrue(
            any(
                "forged/inconsistent fault_verdict.policies" in p
                for p in verdict2["problems"]
            )
        )

    def test_mutation_duplicate_cell_and_missing_cell_fail_closed(self) -> None:
        healthy, fault, resource = build_verdicts()
        healthy["rows"][1] = dict(healthy["rows"][0])
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertTrue(any("duplicate healthy row" in p for p in verdict["problems"]))

        healthy2, fault2, resource2 = build_verdicts()
        fault2["rows"].pop()
        fault2["observedCells"] = 47
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertIsNone(verdict2["recommendedSyntheticMvpPolicy"])

    def test_mutation_wrong_sha_run_id_and_release_id_mismatch(self) -> None:
        healthy, fault, resource = build_verdicts()
        fault["healthySha"] = "e" * 40
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")

        healthy2, fault2, resource2 = build_verdicts()
        resource2["sourceRunId"] = 999
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")

        healthy3, fault3, resource3 = build_verdicts()
        resource3["rows"][1]["releaseId"] = resource3["rows"][0]["releaseId"]
        verdict3 = evaluate_consolidated(
            healthy3, fault3, resource3, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict3["consolidatedVerdict"], "HOLD")
        self.assertTrue(any("reused releaseId" in p for p in verdict3["problems"]))

    def test_mutation_resource_over_80pct_and_oom_with_forged_pass(self) -> None:
        # Exact 80% + 1 byte must fail even when passed=True is forged.
        healthy, fault, resource = build_verdicts()
        over_cap = MEMORY_LIMIT_BYTES * 4 // 5 + 1
        resource["rows"][0]["es"]["peakBytes"] = over_cap
        resource["rows"][0]["es"]["peakPercent"] = 100.0 * over_cap / MEMORY_LIMIT_BYTES
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertTrue(
            any("forged/inconsistent es passed" in p for p in verdict["problems"])
        )

        # OOM event in cgroup with forged oomObserved=False and passed=True must fail.
        healthy2, fault2, resource2 = build_verdicts()
        resource2["rows"][0]["pg"]["memoryEvents"]["oom"] = 1
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertTrue(
            any("pg oomObserved mismatch" in p for p in verdict2["problems"])
        )

        # Docker OOMKilled=True with forged passed=True must fail.
        healthy3, fault3, resource3 = build_verdicts()
        resource3["rows"][0]["es"]["dockerOomKilled"] = True
        verdict3 = evaluate_consolidated(
            healthy3, fault3, resource3, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict3["consolidatedVerdict"], "HOLD")

        # Exit code 137 without oomOrKilledProcessObserved must fail.
        healthy4, fault4, resource4 = build_verdicts()
        resource4["rows"][0]["mavenExitCode"] = 137
        verdict4 = evaluate_consolidated(
            healthy4, fault4, resource4, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict4["consolidatedVerdict"], "HOLD")

    def test_mutation_raw_unpaired_schedule_tampered_sample_and_raw_oom_log(
        self,
    ) -> None:
        # 1) Unpaired raw schedule fails closed.
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            cand_path = root / "r505-healthy-full-5-round-1" / "candidate" / "cell.json"
            raw = json.loads(cand_path.read_text(encoding="utf-8"))
            raw["schedule"][0][0], raw["schedule"][0][1] = (
                raw["schedule"][0][1],
                raw["schedule"][0][0],
            )
            raw["samples"][0], raw["samples"][1] = (
                raw["samples"][1],
                raw["samples"][0],
            )
            raw["samples"][0]["slot"] = 0
            raw["samples"][1]["slot"] = 1
            cand_path.write_text(json.dumps(raw), encoding="utf-8")
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
            self.assertTrue(any("unpaired schedules" in p for p in verdict["problems"]))

        # 2) Raw sample latency tampered so raw P95 disagrees with summary verdict.
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            ctrl_path = root / "r505-healthy-full-5-round-1" / "control" / "cell.json"
            raw = json.loads(ctrl_path.read_text(encoding="utf-8"))
            for sample in raw["samples"]:
                if sample["group"] == "detail":
                    sample["nanos"] = 180_000_000
            ctrl_path.write_text(json.dumps(raw), encoding="utf-8")
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
            self.assertTrue(
                any(
                    "raw samples disagree with verdict" in p
                    for p in verdict["problems"]
                )
            )

        # 3) Raw maven.log contains OutOfMemoryError hidden by summary verdict.
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            log_path = root / "r505-healthy-full-5-round-1" / "control" / "maven.log"
            log_path.write_text(
                "java.lang.OutOfMemoryError: Java heap space", encoding="utf-8"
            )
            verdict = evaluate_consolidated(
                healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
            )
            self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
            self.assertTrue(
                any("raw resource files disagree" in p for p in verdict["problems"])
            )

    def test_mutation_null_and_non_dict_group_returns_structured_hold(self) -> None:
        mutations = [
            ("warm", None),
            ("cold", "not-a-dict"),
            ("detail", ["bad"]),
            ("sequential", 123),
        ]
        for group_name, bad_value in mutations:
            with self.subTest(group=group_name, value=bad_value):
                healthy, fault, resource = build_verdicts()
                healthy["rows"][0]["groups"][group_name] = bad_value
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                self.assertTrue(
                    any("invalid group entry" in p for p in verdict["problems"])
                )
                md = render_markdown(verdict)
                self.assertIn("`HOLD`", md)

        # Entire groups field set to None must also produce structured HOLD.
        healthy2, fault2, resource2 = build_verdicts()
        fault2["rows"][0]["groups"] = None
        verdict2 = evaluate_consolidated(
            healthy2, fault2, resource2, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
        self.assertFalse(verdict2["evidenceComplete"])
        self.assertIn("`HOLD`", render_markdown(verdict2))

    def test_mutation_missing_required_group_fields_returns_structured_hold(
        self,
    ) -> None:
        for field in ("attempts", "successes", "attemptP95Ms", "budgetMs", "passed"):
            with self.subTest(missing_field=field):
                healthy, fault, resource = build_verdicts()
                del healthy["rows"][0]["groups"]["warm"][field]
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                md = render_markdown(verdict)
                self.assertIn("`HOLD`", md)

        # Zero attempts must never raise ZeroDivisionError.
        healthy_z, fault_z, resource_z = build_verdicts()
        healthy_z["rows"][0]["groups"]["detail"]["attempts"] = 0
        healthy_z["rows"][0]["groups"]["detail"]["successes"] = 0
        verdict_z = evaluate_consolidated(
            healthy_z, fault_z, resource_z, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict_z["consolidatedVerdict"], "HOLD")
        self.assertIn("`HOLD`", render_markdown(verdict_z))

    def test_mutation_missing_or_malformed_pg_es_section_returns_structured_hold(
        self,
    ) -> None:
        cases = [
            ("delete_pg", lambda r: r.pop("pg")),
            ("null_es", lambda r: r.__setitem__("es", None)),
            ("str_pg", lambda r: r.__setitem__("pg", "corrupt")),
            ("list_es", lambda r: r.__setitem__("es", [])),
            ("null_events", lambda r: r["pg"].__setitem__("memoryEvents", None)),
        ]
        for name, mutate in cases:
            with self.subTest(case=name):
                healthy, fault, resource = build_verdicts()
                mutate(resource["rows"][0])
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                md = render_markdown(verdict)
                self.assertIn("`HOLD`", md)

    def test_mutation_missing_resource_display_fields_returns_structured_hold(
        self,
    ) -> None:
        mutations = [
            ("pg_peakPercent", lambda h, f, r: r["rows"][0]["pg"].pop("peakPercent")),
            ("es_peakPercent", lambda h, f, r: r["rows"][0]["es"].pop("peakPercent")),
            ("pg_peakBytes", lambda h, f, r: r["rows"][0]["pg"].pop("peakBytes")),
            ("appCpu", lambda h, f, r: r["rows"][0].pop("appCpuMeasuredSeconds")),
            ("esCpu", lambda h, f, r: r["rows"][0].pop("esCpuLifetimeSeconds")),
            ("jvmHeapEnd", lambda h, f, r: r["rows"][0].pop("jvmHeapEndBytes")),
            ("mavenRss", lambda h, f, r: r["rows"][0].pop("timedMavenMaxRssKiB")),
            ("timeouts", lambda h, f, r: h["rows"][0].pop("connectionTimeouts")),
        ]
        for name, mutate in mutations:
            with self.subTest(case=name):
                healthy, fault, resource = build_verdicts()
                mutate(healthy, fault, resource)
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                md = render_markdown(verdict)
                self.assertIn("`HOLD`", md)

        # CLI end-to-end with malformed nested data + real raw_root must exit 1 cleanly.
        script = Path(__file__).resolve().parent / "evaluate_consolidated.py"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            raw_root = tmp_dir / "raw"
            healthy, fault, resource = build_verdicts(raw_root=raw_root)
            healthy["rows"][0]["groups"]["warm"] = None
            del resource["rows"][0]["pg"]["peakPercent"]
            del resource["rows"][1]["es"]
            healthy_p = tmp_dir / "healthy.json"
            fault_p = tmp_dir / "fault.json"
            resource_p = tmp_dir / "resource.json"
            out_p = tmp_dir / "out.json"
            md_p = tmp_dir / "out.md"
            healthy_p.write_text(json.dumps(healthy), encoding="utf-8")
            fault_p.write_text(json.dumps(fault), encoding="utf-8")
            resource_p.write_text(json.dumps(resource), encoding="utf-8")
            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--raw-root",
                    str(raw_root),
                    "--output",
                    str(out_p),
                    "--markdown-output",
                    str(md_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 1)
            self.assertNotIn("Traceback", proc.stderr)
            payload = json.loads(out_p.read_text(encoding="utf-8"))
            self.assertEqual(payload["consolidatedVerdict"], "HOLD")
            self.assertFalse(payload["evidenceComplete"])
            self.assertIn("`HOLD`", md_p.read_text(encoding="utf-8"))

    def test_mutation_cpu_diagnostics_cross_verified_against_raw_evidence(
        self,
    ) -> None:
        """S05-TL-05: all 9 raw-vs-summary CPU diagnostic tamper cases must HOLD."""
        script = Path(__file__).resolve().parent / "evaluate_consolidated.py"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            raw_root = tmp_dir / "raw"
            base_healthy, base_fault, base_resource = build_verdicts(raw_root=raw_root)
            cell_dir = raw_root / "r505-healthy-full-5-round-1" / "control"
            cpu_stat_path = cell_dir / "es-cpu.stat"
            orig_cpu_stat = cpu_stat_path.read_text(encoding="utf-8")

            # Cases 1-4: tamper resource verdict CPU fields while raw files stay intact.
            summary_cases = [
                (
                    "tamper_appCpuMeasuredSeconds",
                    lambda r: r.__setitem__("appCpuMeasuredSeconds", 99.9),
                    "appCpuMeasuredSeconds",
                ),
                (
                    "tamper_esCpuLifetimeSeconds",
                    lambda r: r.__setitem__("esCpuLifetimeSeconds", 12.34),
                    "esCpuLifetimeSeconds",
                ),
                (
                    "tamper_esCpuThrottledPeriods",
                    lambda r: r.__setitem__("esCpuThrottledPeriods", 7),
                    "esCpuThrottledPeriods",
                ),
                (
                    "tamper_esCpuThrottledSeconds",
                    lambda r: r.__setitem__("esCpuThrottledSeconds", 0.5),
                    "esCpuThrottledSeconds",
                ),
            ]
            for name, mutate, expected_token in summary_cases:
                with self.subTest(case=name):
                    res_copy = copy.deepcopy(base_resource)
                    mutate(res_copy["rows"][0])
                    verdict = evaluate_consolidated(
                        base_healthy,
                        base_fault,
                        res_copy,
                        SHA,
                        SOURCE_RUN_ID,
                        RESOURCE_RUN_ID,
                        raw_root,
                    )
                    self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                    self.assertFalse(verdict["evidenceComplete"])
                    self.assertTrue(
                        any(expected_token in p for p in verdict["problems"]),
                        f"expected {expected_token} in {verdict['problems']}",
                    )
                    self.assertIn("`HOLD`", render_markdown(verdict))

            # Cases 5-7: tamper individual counters in raw es-cpu.stat.
            raw_counter_cases = [
                (
                    "tamper_raw_usage_usec",
                    "usage_usec 46200000\nnr_periods 100\n"
                    "nr_throttled 0\nthrottled_usec 0",
                    "esCpuLifetimeSeconds",
                ),
                (
                    "tamper_raw_nr_throttled",
                    "usage_usec 45200000\nnr_periods 100\n"
                    "nr_throttled 5\nthrottled_usec 0",
                    "esCpuThrottledPeriods",
                ),
                (
                    "tamper_raw_throttled_usec",
                    "usage_usec 45200000\nnr_periods 100\n"
                    "nr_throttled 0\nthrottled_usec 250000",
                    "esCpuThrottledSeconds",
                ),
            ]
            for name, bad_content, expected_token in raw_counter_cases:
                with self.subTest(case=name):
                    try:
                        cpu_stat_path.write_text(bad_content, encoding="utf-8")
                        verdict = evaluate_consolidated(
                            base_healthy,
                            base_fault,
                            base_resource,
                            SHA,
                            SOURCE_RUN_ID,
                            RESOURCE_RUN_ID,
                            raw_root,
                        )
                        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                        self.assertFalse(verdict["evidenceComplete"])
                        self.assertTrue(
                            any(expected_token in p for p in verdict["problems"]),
                            f"expected {expected_token} in {verdict['problems']}",
                        )
                        self.assertIn("`HOLD`", render_markdown(verdict))
                    finally:
                        cpu_stat_path.write_text(orig_cpu_stat, encoding="utf-8")

            # Case 8: missing es-cpu.stat file.
            with self.subTest(case="delete_es_cpu_stat"):
                try:
                    cpu_stat_path.unlink()
                    verdict = evaluate_consolidated(
                        base_healthy,
                        base_fault,
                        base_resource,
                        SHA,
                        SOURCE_RUN_ID,
                        RESOURCE_RUN_ID,
                        raw_root,
                    )
                    self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                    self.assertFalse(verdict["evidenceComplete"])
                    self.assertEqual(verdict["rawCellsVerified"], 59)
                    self.assertIn("`HOLD`", render_markdown(verdict))
                finally:
                    cpu_stat_path.write_text(orig_cpu_stat, encoding="utf-8")

            # Case 9: malformed es-cpu.stat format.
            with self.subTest(case="malformed_es_cpu_stat"):
                try:
                    cpu_stat_path.write_text(
                        "usage_usec not_an_int\nbad line here\n", encoding="utf-8"
                    )
                    verdict = evaluate_consolidated(
                        base_healthy,
                        base_fault,
                        base_resource,
                        SHA,
                        SOURCE_RUN_ID,
                        RESOURCE_RUN_ID,
                        raw_root,
                    )
                    self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                    self.assertFalse(verdict["evidenceComplete"])
                    self.assertTrue(
                        any("ES cpu.stat" in p for p in verdict["problems"])
                    )
                    self.assertIn("`HOLD`", render_markdown(verdict))
                finally:
                    cpu_stat_path.write_text(orig_cpu_stat, encoding="utf-8")

            # CLI exit code check for CPU mismatch.
            res_bad = copy.deepcopy(base_resource)
            res_bad["rows"][0]["esCpuLifetimeSeconds"] = 999.0
            healthy_p = tmp_dir / "healthy.json"
            fault_p = tmp_dir / "fault.json"
            resource_p = tmp_dir / "resource.json"
            out_p = tmp_dir / "cpu-out.json"
            healthy_p.write_text(json.dumps(base_healthy), encoding="utf-8")
            fault_p.write_text(json.dumps(base_fault), encoding="utf-8")
            resource_p.write_text(json.dumps(res_bad), encoding="utf-8")
            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--raw-root",
                    str(raw_root),
                    "--output",
                    str(out_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 1)
            self.assertNotIn("Traceback", proc.stderr)
            payload = json.loads(out_p.read_text(encoding="utf-8"))
            self.assertEqual(payload["consolidatedVerdict"], "HOLD")
            self.assertTrue(
                any("esCpuLifetimeSeconds" in p for p in payload["problems"])
            )

    def test_mutation_numeric_overflow_nan_inf_and_bool_fail_closed(self) -> None:
        """S05-TL-06: huge ints, NaN, +/-Inf, and booleans must never raise OverflowError."""
        huge = 10**400
        # Direct helper safety checks.
        self.assertFalse(is_finite_number(huge))
        self.assertIsNone(safe_float(huge))
        self.assertIsNone(safe_percent(huge, MEMORY_LIMIT_BYTES))
        self.assertIsNone(safe_ratio(huge, 1_000_000))
        for bad in (float("nan"), float("inf"), float("-inf"), True, False):
            self.assertFalse(is_finite_number(bad))
            self.assertIsNone(safe_float(bad))
        with self.assertRaises(ValueError):
            compute_p95_ms([huge])

        cases = [
            (
                "huge_int_p95",
                lambda h, f, r: h["rows"][0]["groups"]["detail"].__setitem__(
                    "attemptP95Ms", huge
                ),
            ),
            (
                "huge_int_cpu",
                lambda h, f, r: r["rows"][0].__setitem__("appCpuMeasuredSeconds", huge),
            ),
            (
                "huge_int_es_cpu",
                lambda h, f, r: r["rows"][0].__setitem__("esCpuLifetimeSeconds", huge),
            ),
            (
                "huge_int_pg_peakBytes",
                lambda h, f, r: r["rows"][0]["pg"].__setitem__("peakBytes", huge),
            ),
            (
                "huge_int_es_peakBytes",
                lambda h, f, r: r["rows"][0]["es"].__setitem__("peakBytes", huge),
            ),
            (
                "huge_int_memory_limit",
                lambda h, f, r: r["rows"][0]["pg"].__setitem__("limitBytes", huge),
            ),
            (
                "nan_p95_and_cpu",
                lambda h, f, r: (
                    h["rows"][0]["groups"]["warm"].__setitem__(
                        "attemptP95Ms", float("nan")
                    ),
                    r["rows"][0].__setitem__("appCpuMeasuredSeconds", float("nan")),
                ),
            ),
            (
                "pos_inf_p95_and_peakPct",
                lambda h, f, r: (
                    h["rows"][0]["groups"]["warm"].__setitem__(
                        "successP95Ms", float("inf")
                    ),
                    r["rows"][0]["es"].__setitem__("peakPercent", float("inf")),
                ),
            ),
            (
                "neg_inf_cpu_and_p95",
                lambda h, f, r: (
                    h["rows"][0]["groups"]["detail"].__setitem__(
                        "attemptP95Ms", float("-inf")
                    ),
                    r["rows"][0].__setitem__("esCpuLifetimeSeconds", float("-inf")),
                ),
            ),
            (
                "bool_as_numbers",
                lambda h, f, r: (
                    h["rows"][0]["groups"]["warm"].__setitem__("attemptP95Ms", True),
                    r["rows"][0]["pg"].__setitem__("peakBytes", True),
                    r["rows"][0].__setitem__("esCpuThrottledPeriods", False),
                    r["rows"][0].__setitem__("connectionTimeouts", False),
                ),
            ),
        ]
        for name, mutate in cases:
            with self.subTest(case=name):
                healthy, fault, resource = build_verdicts()
                mutate(healthy, fault, resource)
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                self.assertIn("`HOLD`", render_markdown(verdict))

        # CLI end-to-end with 401-digit integer in JSON + real raw_root must exit 1 cleanly.
        script = Path(__file__).resolve().parent / "evaluate_consolidated.py"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            raw_root = tmp_dir / "raw"
            healthy, fault, resource = build_verdicts(raw_root=raw_root)
            healthy["rows"][0]["groups"]["detail"]["attemptP95Ms"] = huge
            resource["rows"][0]["pg"]["peakBytes"] = huge
            healthy_p = tmp_dir / "healthy.json"
            fault_p = tmp_dir / "fault.json"
            resource_p = tmp_dir / "resource.json"
            out_p = tmp_dir / "overflow-out.json"
            md_p = tmp_dir / "overflow-out.md"
            healthy_p.write_text(json.dumps(healthy), encoding="utf-8")
            fault_p.write_text(json.dumps(fault), encoding="utf-8")
            resource_p.write_text(json.dumps(resource), encoding="utf-8")
            proc = subprocess.run(
                [
                    sys.executable,
                    str(script),
                    "--healthy",
                    str(healthy_p),
                    "--fault",
                    str(fault_p),
                    "--resource",
                    str(resource_p),
                    "--sha",
                    SHA,
                    "--source-run-id",
                    str(SOURCE_RUN_ID),
                    "--resource-run-id",
                    str(RESOURCE_RUN_ID),
                    "--raw-root",
                    str(raw_root),
                    "--output",
                    str(out_p),
                    "--markdown-output",
                    str(md_p),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(proc.returncode, 1)
            self.assertNotIn("Traceback", proc.stderr)
            self.assertNotIn("OverflowError", proc.stderr)
            payload = json.loads(out_p.read_text(encoding="utf-8"))
            self.assertEqual(payload["consolidatedVerdict"], "HOLD")
            self.assertFalse(payload["evidenceComplete"])
            self.assertIn("`HOLD`", md_p.read_text(encoding="utf-8"))

    def test_raw_sql_maxima_reconciliation_detects_tampering(self) -> None:
        """Item 4: raw cell.json groups maxSqlExecutions/maxSqlSelects must match samples."""
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            healthy, fault, resource = build_verdicts(raw_root=root)
            cell_path = root / "r505-healthy-full-5-round-1" / "control" / "cell.json"
            orig_text = cell_path.read_text(encoding="utf-8")

            try:
                raw = json.loads(orig_text)
                raw["groups"]["detail"]["maxSqlExecutions"] = 99
                cell_path.write_text(json.dumps(raw), encoding="utf-8")
                verdict = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
                )
                self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict["evidenceComplete"])
                self.assertTrue(
                    any(
                        "maxSqlExecutions/maxSqlSelects" in p
                        for p in verdict["problems"]
                    )
                )
            finally:
                cell_path.write_text(orig_text, encoding="utf-8")

            try:
                raw = json.loads(orig_text)
                raw["samples"][0]["sqlSelects"] = 10**400
                cell_path.write_text(json.dumps(raw), encoding="utf-8")
                verdict2 = evaluate_consolidated(
                    healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID, root
                )
                self.assertEqual(verdict2["consolidatedVerdict"], "HOLD")
                self.assertFalse(verdict2["evidenceComplete"])
                self.assertTrue(
                    any("sqlExecutions/sqlSelects" in p for p in verdict2["problems"])
                )
            finally:
                cell_path.write_text(orig_text, encoding="utf-8")

    def test_both_policies_failing_holds_recommendation(self) -> None:
        healthy, fault, resource = build_verdicts(candidate_fail_cell=("slow", 10, 2))
        row = fault["rows"][0]
        row["groups"]["missing"]["attemptP95Ms"] = 1050.0
        row["groups"]["missing"]["passed"] = False
        row["passed"] = False
        fault["policies"]["control"] = False
        fault["verdict"] = "HOLD"
        resource["performancePolicies"]["control"] = False
        resource["eligiblePolicies"]["control"] = False
        resource["combinedVerdict"] = "HOLD"
        verdict = evaluate_consolidated(
            healthy, fault, resource, SHA, SOURCE_RUN_ID, RESOURCE_RUN_ID
        )
        self.assertEqual(verdict["consolidatedVerdict"], "HOLD")
        self.assertEqual(
            verdict["eligiblePolicies"], {"control": False, "candidate": False}
        )
        self.assertIsNone(verdict["recommendedSyntheticMvpPolicy"])
        self.assertEqual(len(verdict["policies"]["control"]["failingCells"]), 1)


if __name__ == "__main__":
    unittest.main()
