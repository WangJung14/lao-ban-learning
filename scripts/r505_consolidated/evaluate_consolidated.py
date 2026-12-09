"""R505-07: fail-closed consolidated evaluation of pinned synthetic MVP evidence.

Reconciles exact-head Healthy (12 cells), Fault/Recovery (48 cells), and Resource
(60 cells) verdicts from immutable CI artifacts without re-running benchmarks.
Never averages away worst-cell or per-segment failures, never elevates synthetic
results to real HSK1 or production sizing approval, and never self-signs QA.
"""

from __future__ import annotations

import argparse
import json
import math
import re
from pathlib import Path
from typing import Any

SHA_PATTERN = re.compile(r"^[0-9a-f]{40}$")
POLICIES = ("control", "candidate")
COLD_SEGMENTS = ("sequential", "random", "selective", "missing", "language")
ALL_GROUPS = (*COLD_SEGMENTS, "cold", "warm", "detail")
FAULT_SCENARIOS = ("missing", "transport", "slow")
ALL_SCENARIOS = ("healthy", "missing", "transport", "slow", "recovery")
CLIENTS_LIST = (5, 10)
ROUNDS_LIST = (1, 2, 3)
EXPECTED_HEALTHY_CELLS = 12
EXPECTED_FAULT_CELLS = 48
EXPECTED_TOTAL_CELLS = 60
ATTEMPTS_PER_CELL = 1200
EXPECTED_TOTAL_ATTEMPTS = EXPECTED_TOTAL_CELLS * ATTEMPTS_PER_CELL
MEMORY_LIMIT_BYTES = 2 * 1024**3

MISSING_DIAGNOSTIC_EVIDENCE = [
    "PG CPU usage was not captured in source benchmark artifacts",
    (
        "Isolated JVM peak RSS was not captured "
        "(GNU time reports timed Maven invocation maximum RSS only)"
    ),
    (
        "PG memory.peak covers container startup through end of timed workload, "
        "not post-load recovery transitions"
    ),
    "Real HSK1 publication, search parity, and offline ZIP remain BLOCKED on rights",
    "Production sizing, independent human QA sign-off, and 50K scale remain HOLD",
]


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def load_json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def cell_key(
    row: dict[str, Any], default_scenario: str | None = None
) -> tuple[str, int, int, str]:
    scenario = default_scenario or row["scenario"]
    return (scenario, int(row["clients"]), int(row["round"]), str(row["policy"]))


def expected_budget_ms(scenario: str, group: str) -> int:
    if group == "warm":
        return 200
    if group == "detail":
        return 150
    if scenario in FAULT_SCENARIOS:
        return 1000
    return 500


def verify_raw_paired_schedules(
    raw_root: Path,
    source_sha: str,
    perf_index: dict[tuple[str, int, int, str], dict[str, Any]],
) -> tuple[bool, list[str], int]:
    """Verify paired schedules and 1,200 attempts/cell directly on raw cell files."""
    problems: list[str] = []
    verified_cells = 0
    for scenario in ALL_SCENARIOS:
        for clients in CLIENTS_LIST:
            waves = 240 if clients == 5 else 120
            for round_no in ROUNDS_LIST:
                folder_name = (
                    f"r505-healthy-full-{clients}-round-{round_no}"
                    if scenario == "healthy"
                    else f"r505-fault-{scenario}-{clients}-round-{round_no}"
                )
                schedules: list[Any] = []
                for policy in POLICIES:
                    label = f"{scenario}/{clients}/{round_no}/{policy}"
                    cell_path = raw_root / folder_name / policy / "cell.json"
                    try:
                        data = load_json(cell_path)
                        require(data["sha"] == source_sha, "source SHA mismatch")
                        require(data["mode"] == "FULL_CELL", "non-full cell")
                        require(data["scenario"] == scenario, "scenario mismatch")
                        require(data["clients"] == clients, "clients mismatch")
                        require(data["round"] == round_no, "round mismatch")
                        require(data["policy"] == policy, "policy mismatch")
                        require(data["waves"] == waves, "waves mismatch")
                        require(
                            data["offeredRequests"] == ATTEMPTS_PER_CELL
                            and data["completedRequests"] == ATTEMPTS_PER_CELL
                            and len(data["samples"]) == ATTEMPTS_PER_CELL,
                            "attempt count != 1200",
                        )
                        key = (scenario, clients, round_no, policy)
                        require(
                            key in perf_index
                            and perf_index[key]["releaseId"] == data["releaseId"],
                            "raw cell releaseId disagrees with performance verdict",
                        )
                        schedules.append(data["schedule"])
                        verified_cells += 1
                    except (OSError, ValueError, KeyError, TypeError) as exc:
                        problems.append(f"raw {label}: {exc}")
                if len(schedules) == 2 and schedules[0] != schedules[1]:
                    problems.append(
                        f"raw {scenario}/{clients}/{round_no}: unpaired schedules"
                    )
    return (
        len(problems) == 0 and verified_cells == EXPECTED_TOTAL_CELLS,
        problems,
        verified_cells,
    )


def validate_group_metrics(
    row: dict[str, Any],
    scenario: str,
    problems: list[str],
) -> None:
    label = f"{scenario}/{row['clients']}/{row['round']}/{row['policy']}"
    groups = row.get("groups")
    if not isinstance(groups, dict) or not set(ALL_GROUPS) <= set(groups):
        problems.append(f"{label}: missing required group metrics")
        return
    expected_total_attempts = 0
    for group in (*COLD_SEGMENTS, "warm", "detail"):
        expected_total_attempts += int(groups[group]["attempts"])
    if expected_total_attempts != ATTEMPTS_PER_CELL:
        problems.append(
            f"{label}: group attempts sum {expected_total_attempts} != {ATTEMPTS_PER_CELL}"
        )
    for group in ALL_GROUPS:
        entry = groups[group]
        budget = expected_budget_ms(scenario, group)
        if entry.get("budgetMs") != budget:
            problems.append(
                f"{label}/{group}: budget {entry.get('budgetMs')} != {budget}"
            )
        attempts = int(entry["attempts"])
        if attempts < 100:
            problems.append(f"{label}/{group}: attempts {attempts} < 100")
        all_p95 = entry.get("attemptP95Ms")
        if not isinstance(all_p95, (int, float)) or not math.isfinite(all_p95):
            problems.append(f"{label}/{group}: invalid attemptP95Ms")


def summarize_regime(
    rows: list[tuple[str, dict[str, Any]]],
    scenarios: tuple[str, ...],
) -> dict[str, Any]:
    subset = [(sc, row) for sc, row in rows if sc in scenarios]
    group_summary: dict[str, Any] = {}
    for group in ALL_GROUPS:
        worst_attempt: dict[str, Any] | None = None
        worst_success: dict[str, Any] | None = None
        worst_503: dict[str, Any] | None = None
        total_attempts = 0
        total_successes = 0
        total_503 = 0
        total_unexpected = 0
        failed_cells = 0

        for scenario, row in subset:
            entry = row["groups"][group]
            attempts = int(entry["attempts"])
            successes = int(entry["successes"])
            controlled = int(entry.get("controlled503", 0))
            unexpected = int(entry.get("unexpected", attempts - successes - controlled))
            rate_503 = (
                float(entry["controlled503Rate"])
                if "controlled503Rate" in entry
                else controlled / attempts
            )
            total_attempts += attempts
            total_successes += successes
            total_503 += controlled
            total_unexpected += unexpected
            if not entry.get("passed", False):
                failed_cells += 1

            provenance = {
                "scenario": scenario,
                "clients": row["clients"],
                "round": row["round"],
            }
            attempt_p95 = float(entry["attemptP95Ms"])
            if worst_attempt is None or attempt_p95 > worst_attempt["ms"]:
                worst_attempt = {
                    "ms": round(attempt_p95, 3),
                    "budgetMs": entry["budgetMs"],
                    **provenance,
                }
            success_p95 = entry.get("successP95Ms")
            if success_p95 is not None:
                val = float(success_p95)
                if worst_success is None or val > worst_success["ms"]:
                    worst_success = {
                        "ms": round(val, 3),
                        "budgetMs": entry["budgetMs"],
                        **provenance,
                    }
            if worst_503 is None or rate_503 > worst_503["rate"]:
                worst_503 = {
                    "rate": round(rate_503, 6),
                    "percent": round(rate_503 * 100.0, 4),
                    "count": controlled,
                    "attempts": attempts,
                    **provenance,
                }

        group_summary[group] = {
            "cells": len(subset),
            "failedCells": failed_cells,
            "totalAttempts": total_attempts,
            "totalSuccesses": total_successes,
            "totalControlled503": total_503,
            "totalUnexpected": total_unexpected,
            "worstAttemptP95": worst_attempt,
            "worstSuccessP95": worst_success,
            "worstControlled503": worst_503,
        }
    return group_summary


def collect_failing_cells(
    perf_rows: list[tuple[str, dict[str, Any]]],
    res_index: dict[tuple[str, int, int, str], dict[str, Any]],
) -> list[dict[str, Any]]:
    failures: list[dict[str, Any]] = []
    for scenario, row in perf_rows:
        key = (scenario, int(row["clients"]), int(row["round"]), str(row["policy"]))
        res_row = res_index.get(key)
        perf_ok = bool(row.get("passed", False))
        res_ok = bool(res_row.get("passed", False)) if res_row is not None else False
        if perf_ok and res_ok:
            continue
        failed_groups: list[dict[str, Any]] = []
        for group in ALL_GROUPS:
            entry = row["groups"][group]
            if not entry.get("passed", False):
                attempts = int(entry["attempts"])
                controlled = int(entry.get("controlled503", 0))
                unexpected = int(
                    entry.get(
                        "unexpected", attempts - int(entry["successes"]) - controlled
                    )
                )
                failed_groups.append(
                    {
                        "group": group,
                        "attempts": attempts,
                        "successes": int(entry["successes"]),
                        "controlled503": controlled,
                        "controlled503Percent": round(controlled * 100.0 / attempts, 4),
                        "unexpected": unexpected,
                        "attemptP95Ms": round(float(entry["attemptP95Ms"]), 3),
                        "successP95Ms": (
                            round(float(entry["successP95Ms"]), 3)
                            if entry.get("successP95Ms") is not None
                            else None
                        ),
                        "budgetMs": entry["budgetMs"],
                    }
                )
        failures.append(
            {
                "scenario": scenario,
                "clients": row["clients"],
                "round": row["round"],
                "policy": row["policy"],
                "performancePassed": perf_ok,
                "resourcePassed": res_ok,
                "routePassed": row.get("routePassed"),
                "recoveryPassed": row.get("recoveryPassed", True),
                "connectionTimeouts": row.get("connectionTimeouts"),
                "mavenExitCode": row.get("mavenExitCode"),
                "failedGroups": failed_groups,
            }
        )
    return failures


def summarize_policy(
    policy: str,
    perf_rows: list[tuple[str, dict[str, Any]]],
    res_rows: list[dict[str, Any]],
    res_index: dict[tuple[str, int, int, str], dict[str, Any]],
) -> dict[str, Any]:
    p_perf = [(sc, row) for sc, row in perf_rows if row["policy"] == policy]
    p_res = [row for row in res_rows if row["policy"] == policy]

    healthy_rows = [(sc, row) for sc, row in p_perf if sc == "healthy"]
    fault_rows = [(sc, row) for sc, row in p_perf if sc in FAULT_SCENARIOS]
    recovery_rows = [(sc, row) for sc, row in p_perf if sc == "recovery"]

    probes = [
        float(row["recoveryProbeMs"])
        for sc, row in p_perf
        if sc != "healthy" and row.get("recoveryProbeMs") is not None
    ]
    worst_pg = max(
        (
            {
                "peakBytes": row["pg"]["peakBytes"],
                "limitBytes": row["pg"]["limitBytes"],
                "peakPercent": round(float(row["pg"]["peakPercent"]), 4),
                "scenario": row["scenario"],
                "clients": row["clients"],
                "round": row["round"],
                "passed": row["pg"]["passed"],
            }
            for row in p_res
        ),
        key=lambda item: item["peakBytes"],
        default=None,
    )
    worst_es = max(
        (
            {
                "peakBytes": row["es"]["peakBytes"],
                "limitBytes": row["es"]["limitBytes"],
                "peakPercent": round(float(row["es"]["peakPercent"]), 4),
                "scenario": row["scenario"],
                "clients": row["clients"],
                "round": row["round"],
                "passed": row["es"]["passed"],
            }
            for row in p_res
        ),
        key=lambda item: item["peakBytes"],
        default=None,
    )
    diagnostics = {
        "maxAppCpuMeasuredSeconds": (
            round(max(float(row["appCpuMeasuredSeconds"]) for row in p_res), 3)
            if p_res
            else None
        ),
        "maxEsCpuLifetimeSeconds": (
            round(max(float(row["esCpuLifetimeSeconds"]) for row in p_res), 3)
            if p_res
            else None
        ),
        "maxJvmHeapEndBytes": (
            max(int(row["jvmHeapEndBytes"]) for row in p_res) if p_res else None
        ),
        "maxTimedMavenMaxRssKiB": (
            max(int(row["timedMavenMaxRssKiB"]) for row in p_res) if p_res else None
        ),
        "totalConnectionTimeouts": sum(
            int(row["connectionTimeouts"]) for _, row in p_perf
        ),
        "oomOrKilledCells": sum(
            1 for row in p_res if row.get("oomOrKilledProcessObserved")
        ),
        "routeFailedCells": sum(1 for _, row in p_perf if not row.get("routePassed")),
        "recoveryFailedCells": sum(
            1 for sc, row in p_perf if sc != "healthy" and not row.get("recoveryPassed")
        ),
        "maxRecoveryProbeMs": round(max(probes), 3) if probes else None,
        "minRecoveryProbeMs": round(min(probes), 3) if probes else None,
    }
    return {
        "policy": policy,
        "observedCells": len(p_perf),
        "healthyPassedCells": sum(1 for _, r in healthy_rows if r.get("passed")),
        "healthyTotalCells": len(healthy_rows),
        "faultPassedCells": sum(1 for _, r in fault_rows if r.get("passed")),
        "faultTotalCells": len(fault_rows),
        "recoveryPassedCells": sum(1 for _, r in recovery_rows if r.get("passed")),
        "recoveryTotalCells": len(recovery_rows),
        "resourcePassedCells": sum(1 for r in p_res if r.get("passed")),
        "resourceTotalCells": len(p_res),
        "regimes": {
            "healthy": summarize_regime(p_perf, ("healthy",)),
            "fault": summarize_regime(p_perf, FAULT_SCENARIOS),
            "recovery": summarize_regime(p_perf, ("recovery",)),
        },
        "byScenario": {
            scenario: summarize_regime(p_perf, (scenario,))
            for scenario in ALL_SCENARIOS
        },
        "resources": {
            "worstPg": worst_pg,
            "worstEs": worst_es,
            "diagnostics": diagnostics,
        },
        "failingCells": collect_failing_cells(p_perf, res_index),
    }


def evaluate_consolidated(
    healthy_verdict: dict[str, Any],
    fault_verdict: dict[str, Any],
    resource_verdict: dict[str, Any],
    source_sha: str,
    source_run_id: int,
    resource_run_id: int,
    raw_root: Path | None = None,
) -> dict[str, Any]:
    require(bool(SHA_PATTERN.fullmatch(source_sha)), "invalid source SHA")
    problems: list[str] = []

    if healthy_verdict.get("sha") != source_sha:
        problems.append("healthy verdict SHA mismatch")
    if healthy_verdict.get("evidenceComplete") is not True:
        problems.append("healthy verdict evidence incomplete")
    if (
        healthy_verdict.get("expectedCells") != EXPECTED_HEALTHY_CELLS
        or healthy_verdict.get("observedCells") != EXPECTED_HEALTHY_CELLS
        or len(healthy_verdict.get("rows", [])) != EXPECTED_HEALTHY_CELLS
    ):
        problems.append("healthy verdict cell count != 12")
    if healthy_verdict.get("problems"):
        problems.append(f"healthy verdict has problems: {healthy_verdict['problems']}")

    if fault_verdict.get("sha") != source_sha:
        problems.append("fault verdict SHA mismatch")
    if fault_verdict.get("healthySha") != source_sha:
        problems.append("fault verdict healthySha mismatch")
    if fault_verdict.get("evidenceComplete") is not True:
        problems.append("fault verdict evidence incomplete")
    if (
        fault_verdict.get("expectedCells") != EXPECTED_FAULT_CELLS
        or fault_verdict.get("observedCells") != EXPECTED_FAULT_CELLS
        or len(fault_verdict.get("rows", [])) != EXPECTED_FAULT_CELLS
    ):
        problems.append("fault verdict cell count != 48")
    if fault_verdict.get("problems"):
        problems.append(f"fault verdict has problems: {fault_verdict['problems']}")

    if resource_verdict.get("sourceSha") != source_sha:
        problems.append("resource verdict sourceSha mismatch")
    if resource_verdict.get("sourceRunId") != source_run_id:
        problems.append("resource verdict sourceRunId mismatch")
    if resource_verdict.get("sourceCompleted") is not True:
        problems.append("resource verdict sourceCompleted is not true")
    if resource_verdict.get("evidenceComplete") is not True:
        problems.append("resource verdict evidence incomplete")
    if (
        resource_verdict.get("expectedCells") != EXPECTED_TOTAL_CELLS
        or resource_verdict.get("observedCells") != EXPECTED_TOTAL_CELLS
        or len(resource_verdict.get("rows", [])) != EXPECTED_TOTAL_CELLS
    ):
        problems.append("resource verdict cell count != 60")
    if resource_verdict.get("problems") or resource_verdict.get(
        "performanceEvidenceProblems"
    ):
        problems.append("resource verdict contains problems")

    perf_rows: list[tuple[str, dict[str, Any]]] = []
    perf_index: dict[tuple[str, int, int, str], dict[str, Any]] = {}
    for row in healthy_verdict.get("rows", []):
        key = cell_key(row, "healthy")
        if key in perf_index:
            problems.append(f"duplicate healthy row {key}")
        perf_index[key] = row
        perf_rows.append(("healthy", row))
        validate_group_metrics(row, "healthy", problems)

    for row in fault_verdict.get("rows", []):
        scenario = str(row["scenario"])
        key = cell_key(row)
        if key in perf_index:
            problems.append(f"duplicate fault row {key}")
        perf_index[key] = row
        perf_rows.append((scenario, row))
        validate_group_metrics(row, scenario, problems)

    res_rows = list(resource_verdict.get("rows", []))
    res_index: dict[tuple[str, int, int, str], dict[str, Any]] = {}
    releases: set[str] = set()
    clusters: set[str] = set()
    containers: set[str] = set()
    for row in res_rows:
        key = cell_key(row)
        if key in res_index:
            problems.append(f"duplicate resource row {key}")
        res_index[key] = row
        release_id = row.get("releaseId")
        cluster_id = row.get("esClusterUuid")
        container_id = row.get("esContainerId")
        if release_id in releases:
            problems.append(f"reused releaseId {release_id}")
        if cluster_id in clusters:
            problems.append(f"reused esClusterUuid {cluster_id}")
        if container_id in containers:
            problems.append(f"reused esContainerId {container_id}")
        releases.add(str(release_id))
        clusters.add(str(cluster_id))
        containers.add(str(container_id))
        for svc in ("pg", "es"):
            limit_bytes = row[svc]["limitBytes"]
            peak_bytes = row[svc]["peakBytes"]
            if limit_bytes != MEMORY_LIMIT_BYTES:
                problems.append(f"{key} {svc} limit {limit_bytes} != 2 GiB")
            if row[svc]["passed"] != (
                peak_bytes * 5 <= limit_bytes * 4
                and not row[svc]["oomObserved"]
                and not row[svc].get("dockerOomKilled", False)
            ):
                problems.append(f"{key} {svc} pass calculation mismatch")

    expected_keys = {
        (scenario, clients, round_no, policy)
        for scenario in ALL_SCENARIOS
        for clients in CLIENTS_LIST
        for round_no in ROUNDS_LIST
        for policy in POLICIES
    }
    if set(perf_index) != expected_keys:
        problems.append(
            f"performance matrix keys mismatch: missing={len(expected_keys - set(perf_index))}"
        )
    if set(res_index) != expected_keys:
        problems.append(
            f"resource matrix keys mismatch: missing={len(expected_keys - set(res_index))}"
        )
    for key in sorted(expected_keys & set(perf_index) & set(res_index)):
        if perf_index[key]["releaseId"] != res_index[key]["releaseId"]:
            problems.append(
                f"{key}: releaseId mismatch between performance and resource"
            )

    raw_schedules_verified = False
    raw_cells_verified = 0
    if raw_root is not None:
        raw_ok, raw_problems, raw_cells_verified = verify_raw_paired_schedules(
            raw_root, source_sha, perf_index
        )
        raw_schedules_verified = raw_ok
        problems.extend(raw_problems)

    evidence_complete = (
        len(perf_rows) == EXPECTED_TOTAL_CELLS
        and len(res_rows) == EXPECTED_TOTAL_CELLS
        and not problems
    )

    policy_summaries = {
        policy: summarize_policy(policy, perf_rows, res_rows, res_index)
        for policy in POLICIES
    }

    eligible: dict[str, bool] = {}
    for policy in POLICIES:
        summary = policy_summaries[policy]
        eligible[policy] = (
            evidence_complete
            and healthy_verdict.get("policies", {}).get(policy) is True
            and fault_verdict.get("policies", {}).get(policy) is True
            and resource_verdict.get("resourcePolicies", {}).get(policy) is True
            and resource_verdict.get("eligiblePolicies", {}).get(policy) is True
            and summary["healthyPassedCells"] == 6
            and summary["faultPassedCells"] == 18
            and summary["recoveryPassedCells"] == 6
            and summary["resourcePassedCells"] == 30
            and len(summary["failingCells"]) == 0
        )

    recommended_policy: str | None = None
    recommendation_rationale = "HOLD: no policy passed complete consolidated evidence"
    if evidence_complete:
        if eligible["control"]:
            recommended_policy = "control"
            if eligible["candidate"]:
                recommendation_rationale = (
                    "Both Control and Candidate passed synthetic MVP; prefer simpler "
                    "default Control and keep Candidate OFF per DEC-R4C-02/R5 handover"
                )
            else:
                recommendation_rationale = (
                    "Only Control passed all 30/30 synthetic MVP cells (Healthy, "
                    "Fault/Recovery, Resource); Candidate failed fault cells and "
                    "remains OFF"
                )
        elif eligible["candidate"]:
            recommended_policy = "candidate"
            recommendation_rationale = (
                "Only Candidate passed synthetic MVP; requires explicit PO/TL "
                "activation review and tested rollback (no automatic enablement)"
            )

    consolidated_verdict = (
        "PASS" if evidence_complete and recommended_policy is not None else "HOLD"
    )

    return {
        "schemaVersion": 1,
        "sourceSha": source_sha,
        "sourceRunId": source_run_id,
        "sourceRunAttempt": 1,
        "resourceRunId": resource_run_id,
        "scope": (
            "Synthetic 504-word MVP screening consolidation only; "
            "not real HSK1 acceptance, production sizing, or independent QA sign-off"
        ),
        "expectedCells": EXPECTED_TOTAL_CELLS,
        "observedCells": len(perf_rows),
        "expectedAttempts": EXPECTED_TOTAL_ATTEMPTS,
        "observedAttempts": sum(
            int(row["groups"][g]["attempts"])
            for _, row in perf_rows
            for g in (*COLD_SEGMENTS, "warm", "detail")
        ),
        "rawPairedSchedulesVerified": raw_schedules_verified,
        "rawCellsVerified": raw_cells_verified,
        "evidenceComplete": evidence_complete,
        "problems": problems,
        "eligiblePolicies": eligible,
        "recommendedSyntheticMvpPolicy": recommended_policy,
        "recommendationRationale": recommendation_rationale,
        "candidateDefault": "OFF",
        "consolidatedVerdict": consolidated_verdict,
        "scale50kVerdict": "HOLD",
        "realHsk1Acceptance": "BLOCKED",
        "productionSizingVerdict": "HOLD",
        "independentQaVerdict": "HOLD",
        "mergeVerdict": "HOLD",
        "policies": policy_summaries,
        "missingDiagnosticEvidence": list(MISSING_DIAGNOSTIC_EVIDENCE),
    }


def render_markdown(verdict: dict[str, Any]) -> str:
    lines: list[str] = [
        "# R505-07 Consolidated Synthetic MVP Verdict (Machine-Generated)",
        "",
        f"- Source SHA: `{verdict['sourceSha']}` (run `{verdict['sourceRunId']}`, attempt `{verdict['sourceRunAttempt']}`)",
        f"- Resource Run: `{verdict['resourceRunId']}`",
        f"- Observed cells: `{verdict['observedCells']}/{verdict['expectedCells']}` (`{verdict['observedAttempts']}/{verdict['expectedAttempts']}` attempts)",
        f"- Raw paired schedules verified: `{verdict['rawPairedSchedulesVerified']}` (`{verdict['rawCellsVerified']}` raw cells)",
        f"- Evidence complete: `{verdict['evidenceComplete']}`",
        f"- Eligible policies: `control={verdict['eligiblePolicies']['control']}`, `candidate={verdict['eligiblePolicies']['candidate']}`",
        f"- Recommended synthetic MVP policy: `{verdict['recommendedSyntheticMvpPolicy']}` (`candidateDefault={verdict['candidateDefault']}`)",
        f"- Consolidated verdict: `{verdict['consolidatedVerdict']}` | 50K: `{verdict['scale50kVerdict']}` | Real HSK1: `{verdict['realHsk1Acceptance']}` | Production sizing: `{verdict['productionSizingVerdict']}` | Independent QA: `{verdict['independentQaVerdict']}` | Merge: `{verdict['mergeVerdict']}`",
        "",
    ]
    if verdict["problems"]:
        lines.append("## Problems")
        for problem in verdict["problems"]:
            lines.append(f"- {problem}")
        lines.append("")

    lines.append("## Policy Summary")
    lines.append(
        "| Policy | Healthy | Fault | Recovery | Resource | Eligible | Worst PG Peak | Worst ES Peak | Max Recovery Probe (ms) |"
    )
    lines.append("|---|---|---|---|---|---|---:|---:|---:|")
    for policy in POLICIES:
        p = verdict["policies"][policy]
        pg = p["resources"]["worstPg"]
        es = p["resources"]["worstEs"]
        diag = p["resources"]["diagnostics"]
        pg_str = (
            f"{pg['peakPercent']:.2f}% ({pg['peakBytes']} B, {pg['scenario']}/{pg['clients']}c/r{pg['round']})"
            if pg
            else "N/A"
        )
        es_str = (
            f"{es['peakPercent']:.2f}% ({es['peakBytes']} B, {es['scenario']}/{es['clients']}c/r{es['round']})"
            if es
            else "N/A"
        )
        lines.append(
            f"| `{policy}` | {p['healthyPassedCells']}/{p['healthyTotalCells']} | "
            f"{p['faultPassedCells']}/{p['faultTotalCells']} | "
            f"{p['recoveryPassedCells']}/{p['recoveryTotalCells']} | "
            f"{p['resourcePassedCells']}/{p['resourceTotalCells']} | "
            f"{verdict['eligiblePolicies'][policy]} | {pg_str} | {es_str} | "
            f"{diag['maxRecoveryProbeMs']} |"
        )
    lines.append("")

    for regime in ("healthy", "fault", "recovery"):
        lines.append(f"## Worst Per-Group Metrics — `{regime}`")
        lines.append(
            "| Policy | Group | Budget (ms) | Worst Attempt P95 (ms) | Worst Success P95 (ms) | Worst 503 % | Failed Cells | Unexpected |"
        )
        lines.append("|---|---|---:|---|---|---|---:|---:|")
        for policy in POLICIES:
            groups = verdict["policies"][policy]["regimes"][regime]
            for group in ALL_GROUPS:
                g = groups[group]
                wa = g["worstAttemptP95"]
                ws = g["worstSuccessP95"]
                w5 = g["worstControlled503"]
                wa_s = (
                    f"{wa['ms']:.3f} ({wa['scenario']}/{wa['clients']}c/r{wa['round']})"
                    if wa
                    else "N/A"
                )
                ws_s = (
                    f"{ws['ms']:.3f} ({ws['scenario']}/{ws['clients']}c/r{ws['round']})"
                    if ws
                    else "N/A"
                )
                w5_s = (
                    f"{w5['percent']:.4f}% ({w5['count']}/{w5['attempts']}, {w5['scenario']}/{w5['clients']}c/r{w5['round']})"
                    if w5
                    else "N/A"
                )
                budget = wa["budgetMs"] if wa else "N/A"
                lines.append(
                    f"| `{policy}` | `{group}` | {budget} | {wa_s} | {ws_s} | {w5_s} | {g['failedCells']} | {g['totalUnexpected']} |"
                )
        lines.append("")

    lines.append("## Failing Cells Detail")
    any_failures = False
    for policy in POLICIES:
        for cell in verdict["policies"][policy]["failingCells"]:
            any_failures = True
            lines.append(
                f"### `{policy}` — `{cell['scenario']}` / {cell['clients']} clients / round {cell['round']} "
                f"(perf={cell['performancePassed']}, res={cell['resourcePassed']}, route={cell['routePassed']}, "
                f"recovery={cell['recoveryPassed']}, timeouts={cell['connectionTimeouts']}, exit={cell['mavenExitCode']})"
            )
            for fg in cell["failedGroups"]:
                lines.append(
                    f"- `{fg['group']}`: attemptP95={fg['attemptP95Ms']}ms, "
                    f"successP95={fg['successP95Ms']}ms (budget {fg['budgetMs']}ms), "
                    f"503={fg['controlled503']}/{fg['attempts']} ({fg['controlled503Percent']}%), "
                    f"unexpected={fg['unexpected']}"
                )
    if not any_failures:
        lines.append("- None")
    lines.append("")

    lines.append("## Resource Diagnostics & Missing Evidence")
    for policy in POLICIES:
        diag = verdict["policies"][policy]["resources"]["diagnostics"]
        lines.append(
            f"- `{policy}`: maxAppCpuMeasuredSeconds={diag['maxAppCpuMeasuredSeconds']}, "
            f"maxEsCpuLifetimeSeconds={diag['maxEsCpuLifetimeSeconds']}, "
            f"maxJvmHeapEndBytes={diag['maxJvmHeapEndBytes']}, "
            f"maxTimedMavenMaxRssKiB={diag['maxTimedMavenMaxRssKiB']}, "
            f"timeouts={diag['totalConnectionTimeouts']}, oomCells={diag['oomOrKilledCells']}"
        )
    for gap in verdict["missingDiagnosticEvidence"]:
        lines.append(f"- GAP: {gap}")
    lines.append("")
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--healthy", type=Path, required=True)
    parser.add_argument("--fault", type=Path, required=True)
    parser.add_argument("--resource", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--source-run-id", type=int, required=True)
    parser.add_argument("--resource-run-id", type=int, required=True)
    parser.add_argument("--raw-root", type=Path, default=None)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--markdown-output", type=Path, default=None)
    args = parser.parse_args()

    result = evaluate_consolidated(
        load_json(args.healthy),
        load_json(args.fault),
        load_json(args.resource),
        args.sha,
        args.source_run_id,
        args.resource_run_id,
        raw_root=args.raw_root,
    )
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(result, target, indent=2)
        target.write("\n")

    markdown = render_markdown(result)
    if args.markdown_output is not None:
        with args.markdown_output.open("x", encoding="utf-8") as target:
            target.write(markdown)

    compact = {key: value for key, value in result.items() if key not in ("policies",)}
    print("R505_CONSOLIDATED_GATE", json.dumps(compact))
    if result["consolidatedVerdict"] != "PASS":
        raise SystemExit(1)


if __name__ == "__main__":
    main()
