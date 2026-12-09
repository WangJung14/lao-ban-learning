"""Validate exact-head bounded resource screening evidence, not production approval."""

import argparse
import json
from pathlib import Path

PROFILES = {
    "lean": (1024, 1536, 512, 1),
    "standard": (2048, 2048, 768, 2),
}
MIB = 1024 * 1024


def require(condition, message):
    if not condition:
        raise ValueError(message)


def counters(value):
    return {key: int(number) for key, number in map(str.split, value.splitlines())}


def verify(
    report,
    es,
    sha,
    profile,
    pool,
    early,
    cold_limit=2,
    wait_ms=0,
    capacity=False,
    fault=None,
    work_mem_mib=0,
    exists_guard=None,
    extended_stats=False,
    page_window=None,
    single_flight=None,
    diverse=False,
    adaptive=None,
    fair=None,
):
    db_mib, es_mib, app_mib, cpus = PROFILES[profile]
    require(report["sha"] == sha, "wrong source SHA")
    require(report["accepted"] is True, "benchmark correctness failed")
    require(report["recoveryVerified"] is True, "recovery not verified")
    require(report["datasetWords"] == 50000, "wrong dataset")
    waves = 120 if fault else 30
    require(report["waves"] == waves, "wrong waves")
    if fault:
        require(capacity and report["sustained"] is True, "wrong sustained scope")
        require(report.get("scopedWorkMemMiB", 0) == work_mem_mib, "wrong work memory")
        if "defaultWorkMem" in report or work_mem_mib:
            require(bool(report["defaultWorkMem"]), "missing default work memory")
            require(
                report["poolWorkMemAfter"] == report["defaultWorkMem"],
                "work memory leaked into pool",
            )
            require(
                (report["workMemApplied"] > 0) == bool(work_mem_mib),
                "work memory not applied as configured",
            )
        require(report["fault"] == fault, "wrong fault")
        require(report["elapsedSeconds"] >= 120, "workload too short")
        require(report["esSuccessDuringFault"] == 0, "ES succeeded during fault")
        if fault != "missing":
            require(report["remoteFailures"] > 0, "no remote failures observed")
            require(report["circuitOrBusy"] > 0, "no circuit or bulkhead observed")
        require(report["recoveryMs"] > 0, "missing recovery measurement")
        require(report["dbSqlExecutionMs"] > 0, "missing SQL execution time")
        require(bool(report["sqlHotspots"]), "missing SQL hotspots")
        require(set(report["fallbackPlans"]) == {"first", "deep"}, "missing plans")
        before = counters(report["dbCpuStatBeforeWorkload"])
        after = counters(report["dbCpuStatAfterWorkload"])
        throttle = {
            key: after[key] - before[key]
            for key in ("usage_usec", "nr_periods", "nr_throttled", "throttled_usec")
        }
        require(all(value >= 0 for value in throttle.values()), "CPU counter reset")
        require(throttle["usage_usec"] > 0, "no DB CPU usage")
    if exists_guard is not None:
        require(fault is not None and work_mem_mib == 0, "wrong cardinality scope")
        require(report["cardinalityExperiment"] is True, "missing experiment")
        require(report["scopedExistsGuard"] is exists_guard, "wrong guard")
        require(report["extendedStats"] is extended_stats, "wrong stats mode")
        require(
            (report["existsGuardCalls"] > 0) == exists_guard,
            "guard was not exercised as configured",
        )
        stats = report["statisticsEvidence"]
        require(
            {row["column_name"] for row in stats["columns"]}
            == {"grams", "key_value", "channel", "release_id"},
            "missing column statistics evidence",
        )
        if extended_stats:
            require(
                all(row["target"] == 1000 for row in stats["columns"]),
                "wrong statistics target",
            )
            require(len(stats["extended"]) == 1, "missing extended statistics")
        else:
            require(not stats["extended"], "unexpected extended statistics")
        require(report["pairedGuardParityCases"] == 45, "incomplete guard parity")
        require(
            set(report["pairedGuardPlans"])
            == {"equality-first", "equality-deep", "exists-first", "exists-deep"},
            "missing paired guard plans",
        )
    if page_window is not None:
        require(fault is not None and exists_guard is None, "wrong window scope")
        require(work_mem_mib == 0, "window memory control")
        require(report["windowExperiment"] is True, "missing window experiment")
        require(report["pageWindowEnabled"] is page_window, "wrong window mode")
        require(report["windowBoundaryCases"] == 9, "incomplete boundary parity")
        require(report["rankingCalls"] > 0, "missing ranking calls")
        if page_window:
            require(report["windowHits"] > 0, "window cache not exercised")
            require(report["windowLoads"] > 0, "window loading not exercised")
            require(
                report["windowLoads"] == report["rankingCalls"],
                "window loads do not match ranking calls",
            )
        else:
            require(report["windowHits"] == 0, "unexpected window hit")
            require(report["windowLoads"] == 0, "unexpected window load")
    if single_flight is not None:
        require(page_window is True, "single-flight requires window")
        require(report["singleFlightExperiment"] is True, "missing flight experiment")
        require(report["singleFlightEnabled"] is single_flight, "wrong flight mode")
        counts = report["singleFlightCounts"]
        require(
            set(counts)
            == {"leader", "follower", "released", "timeout", "bypass", "interrupted"},
            "missing flight counts",
        )
        require(all(value >= 0 for value in counts.values()), "invalid flight counts")
        require(counts["interrupted"] == 0, "interrupted follower")
        require(
            counts["follower"] == counts["released"] + counts["timeout"],
            "unbalanced flight followers",
        )
        if single_flight:
            require(counts["leader"] > 0, "flight leader not exercised")
            require(counts["follower"] > 0, "flight follower not exercised")
        else:
            require(not any(counts.values()), "unexpected single-flight activity")
    if fair is not None:
        require(diverse and page_window and single_flight, "wrong fairness scope")
        require(adaptive is False, "fairness must use frozen LRU policy")
        require(report["fairnessExperiment"] is True, "missing fairness experiment")
        require(report["fairAdmission"] is fair, "wrong fairness mode")
        counts = report["fairCounts"]
        require(
            set(counts) == {"fair_attempt", "fair_observed_queue", "fair_interrupted"},
            "missing fairness metrics",
        )
        require(all(v >= 0 for v in counts.values()), "invalid fairness metrics")
        require(counts["fair_interrupted"] == 0, "interrupted fair acquisition")
        require(
            counts["fair_observed_queue"] <= counts["fair_attempt"],
            "invalid queue count",
        )
        if fair:
            require(counts["fair_attempt"] > 0, "fair acquisition not exercised")
            require(counts["fair_observed_queue"] > 0, "fair contention not exercised")
        else:
            require(not any(counts.values()), "unexpected fair acquisition")
    if adaptive is not None:
        require(
            diverse and page_window is True and single_flight is True,
            "wrong adaptive scope",
        )
        require(report["adaptiveExperiment"] is True, "missing adaptive experiment")
        require(report["adaptiveCache"] is adaptive, "wrong adaptive policy")
        require(
            0 <= report["emptyEvictions"] <= report["workloadEvictions"],
            "invalid empty eviction count",
        )
        if adaptive:
            require(report["emptyEvictions"] > 0, "empty quota not exercised")
        else:
            require(report["emptyEvictions"] == 0, "unexpected adaptive eviction")
    if diverse:
        require(page_window is not None, "mixed workload requires window experiment")
        require(report["mixedSearchExperiment"] is True, "missing mixed workload")
        segments = report["mixedSegments"]
        expected = {
            "sequential": 720,
            "random": 480,
            "selective": 360,
            "missing": 240,
            "language": 120,
        }
        require(set(segments) == set(expected), "wrong workload segments")
        for segment, attempts in expected.items():
            row = segments[segment]
            require(row["attempted"] == attempts, "wrong segment attempts")
            require(row["ok"] + row["busy"] == attempts, "segment accounting")
            require(row["ok"] > 0, "segment never served")
            require(row["p95AllMs"] > 0, "missing segment latency")
        require(
            sum(row["ok"] for row in segments.values())
            == report["groups"]["cold"]["ok"],
            "segment success accounting",
        )
        require(
            report["mixedSearchParity"]
            == report["groups"]["cold"]["ok"] + report["groups"]["warm"]["ok"],
            "incomplete mixed search parity",
        )
        require(report["workloadEvictions"] > 0, "cache pressure not exercised")
        require(report["workloadOversize"] >= 0, "invalid oversize evidence")
        pollution = report["pollutionEvidence"]
        require(
            pollution["distinctKeys"] == 80
            and pollution["evictions"] >= 17
            and pollution["targetReloads"] == (0 if adaptive else 1),
            "cache pollution test incomplete",
        )
        if adaptive:
            require(
                pollution["emptyEvictions"] == pollution["evictions"]
                and pollution["positiveKeys"] == 80
                and pollution["positiveTargetReloads"] == 1,
                "adaptive cache protection or positive eviction incomplete",
            )
        require(
            report["rightsEvidence"]
            == {
                "scoped404": 2,
                "globalEmpty": 2,
                "visibleReleases": 0,
                "warmCacheHits": 1,
            },
            "restricted release check failed",
        )
    require(report["poolSize"] == pool, "wrong pool")
    require(report["coldLimit"] == cold_limit, "wrong admission limit")
    if capacity:
        require(profile == "standard" and pool == 5 and early, "wrong capacity scope")
        require(report["capacityExperiment"] is True, "wrong experiment")
        require(report["waitMs"] == wait_ms, "wrong wait budget")
        require(report["maxWaiters"] == (16 if wait_ms else 0), "wrong queue size")
        queue = report["queueCounts"]
        require(queue["queue_interrupted"] == 0, "interrupted queue")
        require(
            queue["queued"] == queue["queue_admitted"] + queue["queue_timeout"],
            "unbalanced queue",
        )
        if page_window is not True or not wait_ms:
            require(bool(queue["queued"]) == bool(wait_ms), "queue not exercised")
        require(
            report["groups"]["cold"]["p95SuccessMs"] > 0,
            "missing successful cold latency",
        )
    require(report["earlyAdmission"] is early, "wrong admission mode")
    res = report["resourceSizing"]
    require(int(res["dbMemoryLimit"]) == db_mib * MIB, "wrong DB memory cap")
    require(int(es["memory.max"]) == es_mib * MIB, "wrong ES memory cap")
    for raw in (res["dbCpuQuota"], es["cpu.max"]):
        quota, period = map(int, raw.split())
        require(period > 0 and quota == cpus * period, "wrong CPU quota")
    require(res["jvmAvailableProcessors"] == cpus, "wrong JVM CPU setting")
    require(
        0.9 * app_mib * MIB <= res["jvmMaxHeapBytes"] <= app_mib * MIB,
        "wrong JVM max heap",
    )
    db_peak = int(res["dbMemoryPeak"])
    es_peak = int(es["memory.peak"])
    require(db_peak > 0 and es_peak > 0, "missing memory peak")
    db_events = counters(res["dbMemoryEvents"])
    es_events = counters(es["memory.events"])
    for events in (db_events, es_events):
        require(events["oom"] == 0 and events["oom_kill"] == 0, "OOM observed")
    for raw in (res["dbCpuStat"], es["cpu.stat"]):
        require(counters(raw)["usage_usec"] > 0, "missing CPU usage")
    require(res["dbSizeBytes"] > 0, "missing database size")
    require(res["esPrimaryStoreBytes"] > 0, "missing index size")
    require(res["dbMaxConnections"] >= pool, "pool exceeds DB connection cap")
    p = report["poolMetrics"]
    require(p["connectionTimeouts"] == 0, "connection timeout")
    require(p["maxTotal"] == pool and p["maxActive"] <= pool, "pool mismatch")
    groups = report["groups"]
    for kind, expected in (
        ("cold", 16 * waves),
        ("warm", 2 * waves),
        ("detail", 2 * waves),
    ):
        g = groups[kind]
        require(g["attempted"] == expected, "wrong request count")
        require(g["ok"] + g["busy"] == expected, "unexpected HTTP outcome")
        require(g["p95AllMs"] > 0, "missing latency")
        if kind != "cold":
            require(g["ok"] == expected, "protected request rejected")
    cold = groups["cold"]
    require(cold["ok"] > 0, "all cold requests rejected")
    rows = report["requestSqlSamples"]
    require(len(rows) == 20 * waves, "missing per-request SQL evidence")
    require(
        report["perRequestMaxSql"] == max(row["sql"]["executions"] for row in rows),
        "SQL maximum does not match raw samples",
    )
    if diverse:
        for segment, summary in segments.items():
            observed = [row for row in rows if row["segment"] == segment]
            require(len(observed) == summary["attempted"], "raw segment count")
            require(
                sum(row["status"] == 200 for row in observed) == summary["ok"]
                and sum(row["status"] == 503 for row in observed) == summary["busy"],
                "raw segment status accounting",
            )
    cold_busy = cold["busy"] / cold["attempted"]
    # Diagnostic proposals only; no approved production outage SLA yet.
    diagnostics = {
        "warmP95Le200Ms": groups["warm"]["p95AllMs"] <= 200,
        "detailP95Le150Ms": groups["detail"]["p95AllMs"] <= 150,
        "cold503Le10Pct": cold_busy <= 0.10,
        "dbPeakLe80Pct": db_peak <= 0.8 * db_mib * MIB,
        "esPeakLe80Pct": es_peak <= 0.8 * es_mib * MIB,
        "sqlReferencesMet": all(
            v["aboveReference"] == 0 for v in report["requestSqlGroups"].values()
        ),
    }
    result = {
        "sha": sha,
        "profile": profile,
        "pool": pool,
        "early": early,
        "coldLimit": cold_limit,
        "waitMs": wait_ms,
        "queueCounts": report.get("queueCounts"),
        "evidenceValid": True,
        "cold503Fraction": cold_busy,
        "dbPeakBytes": db_peak,
        "esPeakBytes": es_peak,
        "dbPeakFraction": db_peak / (db_mib * MIB),
        "esPeakFraction": es_peak / (es_mib * MIB),
        "dbSizeBytes": res["dbSizeBytes"],
        "esPrimaryStoreBytes": res["esPrimaryStoreBytes"],
        "groups": groups,
        "poolMetrics": p,
        "diagnostics": diagnostics,
        "screeningVerdict": (
            "REFERENCES_MET" if all(diagnostics.values()) else "REFERENCES_NOT_MET"
        ),
        "productionVerdict": "HOLD",
        "scope": "bounded synthetic 30-wave missing-index screening, not soak",
    }
    if fault:
        result.update(
            scope="120 paced closed-loop bursts, not open-loop or production soak",
            fault=fault,
            scopedWorkMemMiB=work_mem_mib,
            defaultWorkMem=report.get("defaultWorkMem"),
            workMemApplied=report.get("workMemApplied"),
            poolWorkMemAfter=report.get("poolWorkMemAfter"),
            elapsedSeconds=report["elapsedSeconds"],
            coldSuccessPerSecond=cold["ok"] / report["elapsedSeconds"],
            remoteFailures=report["remoteFailures"],
            circuitOrBusy=report["circuitOrBusy"],
            recoveryMs=report["recoveryMs"],
            dbCpuDelta=throttle,
            dbSqlExecutionMs=report["dbSqlExecutionMs"],
            sqlHotspots=report["sqlHotspots"],
            fallbackPlans=report["fallbackPlans"],
        )
    if exists_guard is not None:
        result.update(
            scopedExistsGuard=exists_guard,
            extendedStats=extended_stats,
            existsGuardCalls=report["existsGuardCalls"],
            statisticsEvidence=report["statisticsEvidence"],
            pairedGuardParityCases=report["pairedGuardParityCases"],
            pairedGuardPlans=report["pairedGuardPlans"],
        )
    if page_window is not None:
        result.update(
            pageWindowEnabled=page_window,
            windowHits=report["windowHits"],
            windowLoads=report["windowLoads"],
            rankingCalls=report["rankingCalls"],
            rankingCallsPerColdSuccess=report["rankingCalls"] / cold["ok"],
            windowBoundaryCases=report["windowBoundaryCases"],
        )
    if single_flight is not None:
        result.update(
            singleFlightEnabled=single_flight,
            singleFlightCounts=report["singleFlightCounts"],
        )
    if diverse:
        result.update(
            mixedSegments=report["mixedSegments"],
            mixedSearchParity=report["mixedSearchParity"],
            workloadEvictions=report["workloadEvictions"],
            workloadOversize=report["workloadOversize"],
            pollutionEvidence=report["pollutionEvidence"],
            rightsEvidence=report["rightsEvidence"],
        )
    if adaptive is not None:
        result.update(
            adaptiveCache=adaptive,
            emptyEvictions=report["emptyEvictions"],
        )
    if fair is not None:
        result.update(fairAdmission=fair, fairCounts=report["fairCounts"])
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--profile", choices=PROFILES, required=True)
    parser.add_argument("--pool", type=int, choices=[5, 10], required=True)
    parser.add_argument("--early", choices=["true", "false"], required=True)
    parser.add_argument("--cold-limit", type=int, choices=[2, 3, 4], default=2)
    parser.add_argument("--wait-ms", type=int, choices=[0, 250, 500], default=0)
    parser.add_argument("--capacity", action="store_true")
    parser.add_argument("--fault", choices=["missing", "transport", "slow"])
    parser.add_argument("--work-mem-mib", type=int, choices=[0, 8, 16], default=0)
    parser.add_argument("--exists-guard", choices=["true", "false"])
    parser.add_argument("--extended-stats", action="store_true")
    parser.add_argument("--page-window", choices=["true", "false"])
    parser.add_argument("--single-flight", choices=["true", "false"])
    parser.add_argument("--diverse", action="store_true")
    parser.add_argument("--adaptive", choices=["true", "false"])
    parser.add_argument("--fair", choices=["true", "false"])
    args = parser.parse_args()
    output = args.root / "resource-verdict.json"
    try:
        report = json.loads((args.root / "mixed-50000.json").read_text())
        es = {
            name: (args.root / f"es-{name}").read_text().strip()
            for name in (
                "memory.max",
                "memory.peak",
                "memory.events",
                "cpu.max",
                "cpu.stat",
            )
        }
        result = verify(
            report,
            es,
            args.sha,
            args.profile,
            args.pool,
            args.early == "true",
            args.cold_limit,
            args.wait_ms,
            args.capacity,
            args.fault,
            args.work_mem_mib,
            None if args.exists_guard is None else args.exists_guard == "true",
            args.extended_stats,
            None if args.page_window is None else args.page_window == "true",
            None if args.single_flight is None else args.single_flight == "true",
            args.diverse,
            None if args.adaptive is None else args.adaptive == "true",
            None if args.fair is None else args.fair == "true",
        )
    except (OSError, ValueError, KeyError, TypeError) as exc:
        result = {
            "sha": args.sha,
            "profile": args.profile,
            "pool": args.pool,
            "early": args.early == "true",
            "evidenceValid": False,
            "error": str(exc),
            "productionVerdict": "HOLD",
        }
    output.write_text(json.dumps(result, indent=2) + "\n")
    print("R4_RESOURCE " + json.dumps(result))
    return 0 if result["evidenceValid"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
