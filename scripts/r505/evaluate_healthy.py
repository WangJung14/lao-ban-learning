"""Evaluate every healthy cell from raw attempts, not green CI or averaged P95."""
import argparse
import json
import math
from collections import Counter
from pathlib import Path

COLD = ("sequential", "random", "selective", "missing", "language")
GROUPS = (*COLD, "warm", "detail")
POLICIES = ("control", "candidate")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def p95(values):
    values = sorted(values)
    return values[math.ceil(len(values) * 0.95) - 1] / 1_000_000


def cell(data, sha, clients, round_no, policy):
    waves = 240 if clients == 5 else 120
    require(
        data["sha"] == sha
        and data["scenario"] == "healthy"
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
        budget = 200 if group == "warm" else 150 if group == "detail" else 500
        result[group] = {
            "attempts": len(rows),
            "successes": len(good),
            "statuses": dict(Counter(str(row["status"]) for row in rows)),
            "attemptP95Ms": all_p95,
            "successP95Ms": good_p95,
            "budgetMs": budget,
            "passed": len(rows) >= 100
            and len(good) == len(rows)
            and all_p95 <= budget
            and good_p95 is not None
            and good_p95 <= budget,
        }
    search_count = waves * (clients - 1)
    route = (
        data["routeVerified"] is True
        and data["esSuccesses"] == search_count
        and all(
            data[key] == 0
            for key in ("remoteFailures", "missingIndexes", "notReady", "circuitOrBusy")
        )
    )
    timeouts = data["connectionTimeouts"]
    passed = (
        all(row["passed"] for row in result.values())
        and route
        and timeouts == 0
        and data["completed"] is True
        and data["correctnessPassed"] is True
        and data["requiredAvailabilityPassed"] is True
        and data["cellLatencyAvailabilityPassed"] is True
    )
    return {
        "clients": clients,
        "round": round_no,
        "policy": policy,
        "passed": passed,
        "groups": result,
        "routePassed": route,
        "esSuccesses": data["esSuccesses"],
        "remoteFailures": data["remoteFailures"],
        "connectionTimeouts": timeouts,
        "elapsedSeconds": data["elapsedSeconds"],
        "releaseId": data["releaseId"],
    }


def evaluate(root, sha, prerequisites, jobs):
    rows = []
    problems = []
    release_ids = set()
    cluster_ids = set()
    for clients in (5, 10):
        for round_no in (1, 2, 3):
            pair = root / f"r505-healthy-full-{clients}-round-{round_no}"
            schedules = []
            for policy in POLICIES:
                location = pair / policy
                label = f"{clients}/{round_no}/{policy}"
                try:
                    data = json.loads((location / "cell.json").read_text())
                    row = cell(data, sha, clients, round_no, policy)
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
                problems.append(f"{clients}/{round_no}: unpaired schedules")
    complete = len(rows) == 12 and not problems
    valid = complete and prerequisites == "success/success"
    # A failed Maven job can carry a legitimate failed route measurement.
    # It is never silently discarded or replaced by a later rerun.
    policies = {
        policy: valid
        and jobs == "success"
        and all(row["passed"] for row in rows if row["policy"] == policy)
        for policy in POLICIES
    }
    return {
        "sha": sha,
        "scope": "synthetic healthy only",
        "expectedCells": 12,
        "observedCells": len(rows),
        "prerequisites": prerequisites,
        "jobs": jobs,
        "evidenceComplete": complete,
        "problems": problems,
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
    parser.add_argument("--prerequisites", required=True)
    parser.add_argument("--jobs", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = evaluate(args.root, args.sha, args.prerequisites, args.jobs)
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(result, target, indent=2)
        target.write("\n")
    print(
        "R505_HEALTHY_GATE",
        json.dumps({key: value for key, value in result.items() if key != "rows"}),
    )


if __name__ == "__main__":
    main()
