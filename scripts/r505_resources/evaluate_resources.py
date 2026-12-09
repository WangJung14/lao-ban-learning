"""R505-06: fail-closed resource review of immutable full-cell evidence.

PG peak/events: from fresh container start through end of measured workload.
ES peak/events: entire container lifetime up to runner's post-test collection.
GNU time RSS: maximum reported for timed Maven invocation, NOT isolated JVM RSS.
No new CPU or JVM RSS threshold is inferred from diagnostic metrics.
"""
import argparse
import json
import math
import re
from pathlib import Path

SHA = re.compile(r"[0-9a-f]{40}")
CID = re.compile(r"[0-9a-f]{64}")
LIMIT = 2 * 1024**3
HEAP = 768 * 1024**2
POLICIES = ("control", "candidate")
SCENARIOS = ("healthy", "missing", "transport", "slow", "recovery")
OOM_KEYS = ("oom", "oom_kill")
OOM_LOG = re.compile(
    r"java\.lang\.OutOfMemoryError\b|GC overhead limit exceeded|"
    r"Java heap space|Cannot reserve .* bytes of direct buffer memory",
    re.IGNORECASE,
)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def integer(value, name, positive=False):
    require(type(value) is int and value >= int(positive), f"invalid {name}")
    return value


def number(value, name):
    require(
        type(value) in (int, float) and math.isfinite(value) and value >= 0,
        f"invalid {name}",
    )
    return value


def read(path):
    return path.read_text(encoding="utf-8").strip()


def unsigned(text, name, positive=False):
    require(bool(re.fullmatch(r"[0-9]+", text)), f"invalid {name}")
    return integer(int(text), name, positive)


def counters(text, name, required):
    result = {}
    for line in text.splitlines():
        parts = line.split()
        require(len(parts) == 2 and parts[0] not in result, f"malformed {name}")
        result[parts[0]] = unsigned(parts[1], name)
    require(set(required) <= set(result), f"missing {name} counters")
    return result


def memory(peak, limit, events, name):
    peak = integer(peak, f"{name} peak", True)
    limit = integer(limit, f"{name} limit", True)
    require(limit == LIMIT, f"{name} memory cap differs from agreed 2 GiB")
    events = counters(events, f"{name} memory.events", OOM_KEYS)
    oom = any(events.get(key, 0) != 0 for key in (*OOM_KEYS, "oom_group_kill"))
    # Exact integer comparison; never round 80.000...% down to a pass.
    passed = peak * 5 <= limit * 4 and not oom
    return {
        "peakBytes": peak,
        "limitBytes": limit,
        "peakPercent": 100 * peak / limit,
        "memoryEvents": events,
        "oomObserved": oom,
        "passed": passed,
    }


def timed_value(report, name):
    matches = re.findall(r"^\s*" + re.escape(name) + r":\s*([0-9]+)\s*$",
                         report, re.MULTILINE)
    require(len(matches) == 1, f"missing/ambiguous GNU time {name}")
    return int(matches[0])


def resource_cell(location, sha, scenario, clients, round_no, policy):
    data = json.loads(read(location / "cell.json"))
    waves = 240 if clients == 5 else 120
    require(
        data["sha"] == sha
        and data["mode"] == "FULL_CELL"
        and data["scenario"] == scenario
        and data["clients"] == clients
        and data["round"] == round_no
        and data["policy"] == policy
        and data["waves"] == waves
        and data["datasetWords"] == 504
        and data["datasetCharacters"] == 300
        and data["links"] == 828
        and data["poolSize"] == 5
        and data["offeredRequests"] == data["completedRequests"] == 1200
        and len(data["samples"]) == 1200
        and data["completed"] is True
        and number(data["elapsedSeconds"], "elapsedSeconds") >= waves,
        "stale, smoke, incomplete or wrong workload evidence",
    )
    # All 1200 identities must correspond to the measured schedule.
    identities = set()
    schedule = data["schedule"]
    require(len(schedule) == waves, "incomplete schedule")
    for sample in data["samples"]:
        w, s = sample["wave"], sample["slot"]
        require(
            type(w) is int and type(s) is int
            and 0 <= w < waves and 0 <= s < clients
            and (w, s) not in identities and len(schedule[w]) == clients
            and schedule[w][s]["group"] == sample["group"],
            "invalid or duplicate raw attempt",
        )
        identities.add((w, s))
    pg = memory(data["dbMemoryPeakBytes"], data["dbMemoryLimit"],
                data["dbMemoryEvents"], "PG")
    es = memory(
        unsigned(read(location / "es-memory.peak"), "ES peak", True),
        unsigned(read(location / "es-memory.max"), "ES limit", True),
        read(location / "es-memory.events"), "ES",
    )
    oom_state = read(location / "es-oom-killed.txt")
    require(oom_state in ("true", "false"), "invalid Docker OOM state")
    es["dockerOomKilled"] = oom_state == "true"
    es["passed"] = es["passed"] and not es["dockerOomKilled"]

    quota = read(location / "es-cpu.max").split()
    require(len(quota) == 2, "invalid ES cpu.max")
    quota_us = unsigned(quota[0], "ES cpu quota", True)
    period_us = unsigned(quota[1], "ES cpu period", True)
    require(quota_us == 2 * period_us, "ES CPU cap differs from two cores")
    cpu = counters(read(location / "es-cpu.stat"), "ES cpu.stat",
                   ("usage_usec", "nr_periods", "nr_throttled", "throttled_usec"))
    heap_max = integer(data["jvmMaxHeapBytes"], "JVM max heap", True)
    require(heap_max == HEAP, "JVM heap cap differs from 768 MiB")
    heap_end = integer(data["jvmHeapUsedAfterBytes"], "JVM heap end")
    require(heap_end <= heap_max, "JVM heap end exceeds configured maximum")
    process_cpu = number(data["processCpuSeconds"], "measured app CPU seconds")
    timeouts = number(data["connectionTimeouts"], "Hikari timeouts")
    require(timeouts == int(timeouts), "fractional Hikari timeout count")
    timing = read(location / "process-time.txt")
    rss = timed_value(timing, "Maximum resident set size (kbytes)")
    require(rss > 0, "missing process RSS")
    exit_code = unsigned(read(location / "exit-code.txt"), "Maven exit code")
    require(timed_value(timing, "Exit status") == exit_code, "Maven exit mismatch")
    oom_log = any(
        OOM_LOG.search(read(location / filename))
        for filename in ("maven.log", "elasticsearch.log")
    )
    oom_or_kill = oom_log or exit_code in (137, 9)
    cluster = json.loads(read(location / "es-identity.json"))
    require(
        cluster["cluster_name"] == "laoban-r0710-spike"
        and cluster["version"]["number"] == "8.19.26"
        and isinstance(cluster["cluster_uuid"], str)
        and cluster["cluster_uuid"] not in ("", "_na_"),
        "wrong ES identity",
    )
    container = read(location / "es-container-id.txt")
    require(bool(CID.fullmatch(container)), "invalid ES container ID")
    release = data["releaseId"]
    require(isinstance(release, str) and bool(re.fullmatch(
        r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", release
    )), "invalid release ID")
    return {
        "scenario": scenario, "clients": clients, "round": round_no, "policy": policy,
        "releaseId": release, "esClusterUuid": cluster["cluster_uuid"],
        "esContainerId": container, "pg": pg, "es": es,
        "esCpuLifetimeSeconds": cpu["usage_usec"] / 1_000_000,
        "esCpuThrottledPeriods": cpu["nr_throttled"],
        "esCpuThrottledSeconds": cpu["throttled_usec"] / 1_000_000,
        "appCpuMeasuredSeconds": process_cpu,
        "jvmMaxHeapBytes": heap_max, "jvmHeapEndBytes": heap_end,
        "timedMavenMaxRssKiB": rss, "connectionTimeouts": timeouts,
        "mavenExitCode": exit_code, "oomOrKilledProcessObserved": bool(oom_or_kill),
        "passed": pg["passed"] and es["passed"] and timeouts == 0
        and not oom_or_kill and exit_code == 0,
    }


def performance_eligibility(root, sha, rows):
    """Match resource cells to both independent performance verdicts, same SHA and IDs."""
    problems = []
    eligible = dict.fromkeys(POLICIES, False)
    try:
        healthy = json.loads(read(root / "r505-healthy-verdict" / "verdict.json"))
        fault = json.loads(read(root / "r505-fault-verdict" / "verdict.json"))
        for verdict, count in ((healthy, 12), (fault, 48)):
            require(
                verdict["sha"] == sha and verdict["evidenceComplete"] is True
                and verdict["expectedCells"] == verdict["observedCells"] == count
                and len(verdict["rows"]) == count and not verdict["problems"],
                "performance evidence incomplete or wrong SHA",
            )
        require(fault["healthySha"] == sha, "fault used stale Healthy evidence")
        index = {}
        for scenario, verdict in (("healthy", healthy), (None, fault)):
            for row in verdict["rows"]:
                key = (scenario or row["scenario"], row["clients"], row["round"], row["policy"])
                require(key not in index, "duplicate performance cell")
                index[key] = row
        for row in rows:
            key = (row["scenario"], row["clients"], row["round"], row["policy"])
            require(index[key]["releaseId"] == row["releaseId"],
                    "performance/resource release mismatch")
        require(len(index) == len(rows) == 60, "performance/resource matrix mismatch")
        for policy in POLICIES:
            eligible[policy] = (
                healthy["verdict"] == fault["verdict"] == "PASS"
                and healthy["policies"][policy] is True
                and fault["policies"][policy] is True
                and all(row["passed"] is True for key, row in index.items()
                        if key[-1] == policy)
            )
    except (OSError, KeyError, TypeError, ValueError, IndexError) as exc:
        problems.append(str(exc))
        eligible = dict.fromkeys(POLICIES, False)
    return eligible, problems


def evaluate(root, sha, run_id, run_complete):
    require(bool(SHA.fullmatch(sha)), "invalid source SHA")
    rows, problems = [], []
    releases, clusters, containers = set(), set(), set()
    for scenario in SCENARIOS:
        for clients in (5, 10):
            for round_no in (1, 2, 3):
                name = (f"r505-healthy-full-{clients}-round-{round_no}"
                        if scenario == "healthy"
                        else f"r505-fault-{scenario}-{clients}-round-{round_no}")
                for policy in POLICIES:
                    label = f"{scenario}/{clients}/{round_no}/{policy}"
                    try:
                        row = resource_cell(root / name / policy, sha, scenario,
                                            clients, round_no, policy)
                        require(
                            row["releaseId"] not in releases
                            and row["esClusterUuid"] not in clusters
                            and row["esContainerId"] not in containers,
                            "reused release, ES cluster or container",
                        )
                        releases.add(row["releaseId"])
                        clusters.add(row["esClusterUuid"])
                        containers.add(row["esContainerId"])
                        rows.append(row)
                    except (OSError, ValueError, KeyError, TypeError, IndexError) as exc:
                        problems.append(f"{label}: {exc}")
    complete = run_complete and len(rows) == 60 and not problems
    resource_policies = {}
    worst = {}
    for policy in POLICIES:
        subset = [row for row in rows if row["policy"] == policy]
        resource_policies[policy] = complete and len(subset) == 30 and all(
            row["passed"] for row in subset
        )
        worst[policy] = {
            service: max(
                ({"peakPercent": row[service]["peakPercent"],
                  "peakBytes": row[service]["peakBytes"],
                  "scenario": row["scenario"], "clients": row["clients"],
                  "round": row["round"]} for row in subset),
                key=lambda item: item["peakPercent"], default=None,
            ) for service in ("pg", "es")
        }
    performance, performance_problems = performance_eligibility(root, sha, rows)
    eligible = {p: resource_policies[p] and performance[p] for p in POLICIES}
    return {
        "sourceSha": sha, "sourceRunId": run_id, "sourceCompleted": run_complete,
        "scope": "synthetic 504-word full-cell resource evidence; not production sizing",
        "expectedCells": 60, "observedCells": len(rows),
        "evidenceComplete": complete, "problems": problems,
        "resourcePolicies": resource_policies, "performancePolicies": performance,
        "performanceEvidenceProblems": performance_problems,
        "eligiblePolicies": eligible, "worst": worst, "rows": rows,
        "resourceVerdict": "PASS" if any(resource_policies.values()) else "HOLD",
        "combinedVerdict": "PASS" if any(eligible.values()) else "HOLD",
        "limitations": [
            "PG cgroup peak/events from startup through end of timed load, not post-load recovery",
            "ES cgroup peak/events from startup through post-test collection",
            "app CPU is measured-workload JVM CPU; GNU time RSS is timed Maven invocation, not JVM peak",
            "PG CPU and isolated JVM peak RSS not collected in source cells; no approved CPU/RSS gate",
            "no real HSK1 distribution, production sizing or independent human QA approval",
        ],
        "realHsk1Acceptance": "BLOCKED", "mergeVerdict": "HOLD",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--run-id", required=True, type=int)
    parser.add_argument("--source-complete", choices=("true", "false"), required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = evaluate(args.root, args.sha, args.run_id, args.source_complete == "true")
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(result, target, indent=2)
        target.write("\n")
    print("R505_RESOURCE_GATE", json.dumps({
        key: value for key, value in result.items() if key not in ("rows", "problems")
    }))
    print("R505_RESOURCE_MISSING_OR_INVALID", len(result["problems"]))
    # Report first, then fail the gate. A green evaluator never represents HOLD.
    if result["combinedVerdict"] != "PASS":
        raise SystemExit(1)


if __name__ == "__main__":
    main()
