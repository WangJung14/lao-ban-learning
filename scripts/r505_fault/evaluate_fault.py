"""Evaluate paired fault and recovery cells without averaging away failures."""
import argparse
import json
import math
from collections import Counter
from pathlib import Path

COLD = ("sequential", "random", "selective", "missing", "language")
GROUPS = (*COLD, "warm", "detail")
POLICIES = ("control", "candidate")
SCENARIOS = ("missing", "transport", "slow", "recovery")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def p95(values):
    values = sorted(values)
    return values[math.ceil(len(values) * 0.95) - 1] / 1_000_000


def cell(data, sha, clients, round_no, policy, scenario):
    require(scenario in SCENARIOS, "unknown scenario")
    require(clients in (5, 10), "invalid clients")
    fault = scenario != "recovery"
    waves = 240 if clients == 5 else 120
    require(
        data["sha"] == sha
        and data["scenario"] == scenario
        and data["mode"] == "FULL_CELL"
        and data["clients"] == clients
        and data["round"] == round_no
        and data["policy"] == policy
        and data["waves"] == waves
        and data["datasetWords"] == 504
        and data["datasetCharacters"] == 300
        and data["links"] == 828
        and data["poolSize"] == 5,
        "identity/configuration mismatch",
    )
    schedule = data["schedule"]
    samples = data["samples"]
    require(
        len(schedule) == waves
        and len(samples) == waves * clients
        and data["offeredRequests"] == len(samples)
        and data["completedRequests"] == len(samples)
        and math.isfinite(data["elapsedSeconds"])
        and data["elapsedSeconds"] >= waves,
        "incomplete workload",
    )
    counts = Counter()
    for wave in schedule:
        groups = Counter(q["group"] for q in wave)
        require(
            len(wave) == clients
            and groups["warm"] == groups["detail"] == 1
            and set(groups) <= set(GROUPS),
            "invalid wave composition",
        )
        counts.update(groups)
    cold_count = waves * (clients - 2)
    expected = dict(zip(COLD, (cold_count * n // 100 for n in (30, 20, 20, 15, 15))))
    expected.update(warm=waves, detail=waves)
    require(counts == expected, "workload distribution mismatch")
    seen = set()
    by_group = {group: [] for group in GROUPS}
    for sample in samples:
        wave, slot = sample["wave"], sample["slot"]
        require(
            type(wave) is int
            and type(slot) is int
            and 0 <= wave < waves
            and 0 <= slot < clients
            and (wave, slot) not in seen,
            "duplicate or invalid sample identity",
        )
        seen.add((wave, slot))
        group = sample["group"]
        require(group == schedule[wave][slot]["group"], "sample/plan mismatch")
        require(
            type(sample["nanos"]) is int and sample["nanos"] >= 0,
            "invalid latency",
        )
        by_group[group].append(sample)
    result = {}
    for group in (*GROUPS, "cold"):
        rows = (
            [sample for key in COLD for sample in by_group[key]]
            if group == "cold"
            else by_group[group]
        )
        good = [
            row for row in rows if row["status"] == 200 and row["failure"] is None
        ]
        all_p95 = p95(row["nanos"] for row in rows)
        good_p95 = p95(row["nanos"] for row in good) if good else None
        controlled = sum(
            row["status"] == 503 and row["failure"] is None for row in rows
        )
        unexpected = len(rows) - len(good) - controlled
        allowed = fault and group not in ("warm", "detail")
        budget = (
            200 if group == "warm" else 150 if group == "detail" else 1000 if fault else 500
        )
        result[group] = {
            "attempts": len(rows),
            "successes": len(good),
            "controlled503": controlled,
            "unexpected": unexpected,
            "controlled503Rate": controlled / len(rows),
            "statuses": dict(Counter(str(row["status"]) for row in rows)),
            "attemptP95Ms": all_p95,
            "successP95Ms": good_p95,
            "budgetMs": budget,
            "passed": len(rows) >= 100
            and unexpected == 0
            and controlled * 10 <= (len(rows) if allowed else 0)
            and all_p95 <= budget
            and good_p95 is not None
            and good_p95 <= budget,
        }
    search_count = waves * (clients - 1)
    if scenario == "missing":
        route = (
            data["esSuccesses"] == 0
            and data["missingIndexes"] > 0
            and data["notReady"] > 0
        )
    elif fault:
        route = (
            data["esSuccesses"] == 0
            and data["remoteFailures"] > 0
            and data["missingIndexes"] == 0
        )
    else:
        route = data["esSuccesses"] == search_count and all(
            data[key] == 0
            for key in ("remoteFailures", "missingIndexes", "notReady", "circuitOrBusy")
        )
    route = route and data["routeVerified"] is True
    probe = data["recoveryProbeMs" if fault else "preMeasurementRecoveryMs"]
    recovery = (
        data["recoveryVerified"] is True
        and type(probe) in (int, float)
        and math.isfinite(probe)
        and 0 <= probe <= 45_000
    )
    timeouts = data["connectionTimeouts"]
    passed = (
        all(row["passed"] for row in result.values())
        and route
        and recovery
        and timeouts == 0
        and data["completed"] is True
        and data["correctnessPassed"] is True
        and data["requiredAvailabilityPassed"] is True
        and data["cellLatencyAvailabilityPassed"] is True
    )
    return {
        "scenario": scenario,
        "clients": clients,
        "round": round_no,
        "policy": policy,
        "passed": passed,
        "groups": result,
        "routePassed": route,
        "recoveryPassed": recovery,
        "recoveryProbeMs": probe,
        "esSuccesses": data["esSuccesses"],
        "remoteFailures": data["remoteFailures"],
        "connectionTimeouts": timeouts,
        "elapsedSeconds": data["elapsedSeconds"],
        "releaseId": data["releaseId"],
    }


def healthy_policies(healthy, expected_sha):
    require(healthy["sha"] == expected_sha, "wrong healthy source SHA")
    require(
        healthy["verdict"] == "PASS"
        and healthy["evidenceComplete"] is True
        and healthy["expectedCells"] == healthy["observedCells"] == 12
        and healthy["prerequisites"] == "success/success"
        and healthy["jobs"] == "success"
        and not healthy["problems"],
        "healthy gate is not passed",
    )
    policies = healthy["policies"]
    require(
        set(policies) == set(POLICIES)
        and all(type(value) is bool for value in policies.values())
        and any(policies.values()),
        "no eligible healthy policy",
    )
    return policies


def evaluate(root, sha, healthy, healthy_sha, jobs):
    rows = []
    problems = []
    try:
        eligible = healthy_policies(healthy, healthy_sha)
    except (ValueError, KeyError, TypeError) as exc:
        eligible = dict.fromkeys(POLICIES, False)
        problems.append(f"healthy gate: {exc}")
    release_ids = set()
    cluster_ids = set()
    for scenario in SCENARIOS:
        for clients in (5, 10):
            for round_no in (1, 2, 3):
                pair = root / f"r505-fault-{scenario}-{clients}-round-{round_no}"
                schedules = []
                for policy in POLICIES:
                    location = pair / policy
                    label = f"{scenario}/{clients}/{round_no}/{policy}"
                    try:
                        data = json.loads((location / "cell.json").read_text())
                        row = cell(data, sha, clients, round_no, policy, scenario)
                        cluster = json.loads((location / "es-identity.json").read_text())
                        require(
                            data["releaseId"] not in release_ids
                            and cluster["cluster_uuid"] not in cluster_ids,
                            "reused release or ES cluster",
                        )
                        release_ids.add(data["releaseId"])
                        cluster_ids.add(cluster["cluster_uuid"])
                        require(cluster["cluster_name"] == "laoban-r0710-spike", "wrong ES")
                        require(cluster["version"]["number"] == "8.19.26", "wrong ES version")
                        row["mavenExitCode"] = int((location / "exit-code.txt").read_text())
                        row["passed"] = row["passed"] and row["mavenExitCode"] == 0
                        rows.append(row)
                        schedules.append(data["schedule"])
                    except (OSError, ValueError, KeyError, TypeError, IndexError) as exc:
                        problems.append(f"{label}: {exc}")
                if len(schedules) == 2 and schedules[0] != schedules[1]:
                    problems.append(f"{scenario}/{clients}/{round_no}: unpaired schedules")
    complete = len(rows) == 48 and not problems
    policies = {
        policy: complete
        and jobs == "success"
        and eligible[policy]
        and all(row["passed"] for row in rows if row["policy"] == policy)
        for policy in POLICIES
    }
    return {
        "sha": sha,
        "healthySha": healthy_sha,
        "scope": "synthetic fault and recovery only",
        "expectedCells": 48,
        "observedCells": len(rows),
        "jobs": jobs,
        "evidenceComplete": complete,
        "problems": problems,
        "healthyEligible": eligible,
        "policies": policies,
        "rows": rows,
        "verdict": "PASS" if any(policies.values()) else "HOLD",
        "resourceAcceptance": "PENDING_R505_06",
        "realHsk1Acceptance": "BLOCKED",
        "mergeVerdict": "HOLD",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--healthy", type=Path, required=True)
    parser.add_argument("--healthy-sha", required=True)
    parser.add_argument("--jobs", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    healthy = json.loads(args.healthy.read_text())
    result = evaluate(args.root, args.sha, healthy, args.healthy_sha, args.jobs)
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(result, target, indent=2)
        target.write("\n")
    print(
        "R505_FAULT_GATE",
        json.dumps({key: value for key, value in result.items() if key != "rows"}),
    )


if __name__ == "__main__":
    main()
