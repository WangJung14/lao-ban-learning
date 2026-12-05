"""Validate Task 08 benchmark evidence; never equate a completed run with NFR pass."""

import argparse
import json
import math
from pathlib import Path

DATASETS = {504: (300, 828), 10000: (1000, 19000), 50000: (5000, 95000)}
SCENARIOS = {
    "searchSelective": (5, 200),
    "searchBroad": (5, 200),
    "searchSingleLetter": (5, 200),
    "searchMissing": (5, 200),
    "searchDeep": (5, 200),
    "browse": (5, None),
    "wordDetail": (8, 150),
    "characterDetail": (8, 150),
    "reverse": (5, None),
}
SWEEP = {
    "searchSelective",
    "searchBroad",
    "searchSingleLetter",
    "searchDeep",
    "wordDetail",
}
PLAN_NAMES = {"needleunique", "common", "a", "absenttokenxyz", "deep"}
POOLS = (5, 10, 15, 20)


def number(value):
    return type(value) in (int, float) and math.isfinite(value) and value >= 0


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read(path):
    with path.open(encoding="utf-8") as stream:
        return json.load(stream)


def row_result(row, size, pool, steady):
    scenario, workers = row["scenario"], row["workers"]
    budget, target = SCENARIOS[scenario]
    prefix = f"{size}/{pool}/{scenario}/{workers}"
    require(row["poolSize"] == pool, f"{prefix}: wrong pool")
    requests = row["requests"]
    require(type(requests) is int and requests > 0, f"{prefix}: invalid requests")
    statuses = row["statuses"]
    require(
        all(type(n) is int and n >= 0 for n in statuses.values()),
        f"{prefix}: invalid statuses",
    )
    require(sum(statuses.values()) == requests, f"{prefix}: status counts mismatch")
    successes = statuses.get("200", 0)
    errors = (requests - successes) / requests
    require(
        number(row["errorRate"]) and abs(row["errorRate"] - errors) < 1e-8,
        f"{prefix}: error rate mismatch",
    )
    elapsed = row["elapsedSeconds"]
    require(
        number(elapsed) and elapsed >= steady - 0.1, f"{prefix}: incomplete measurement"
    )
    require(
        number(row["successPerSecond"])
        and abs(row["successPerSecond"] - successes / elapsed) < 1e-6,
        f"{prefix}: throughput mismatch",
    )
    require(
        type(row["selectCalls"]) is int and row["selectCalls"] >= 0,
        f"{prefix}: invalid SQL calls",
    )
    mean_sql = row["selectCalls"] / requests
    require(
        number(row["meanSelectCallsPerAttempt"])
        and abs(row["meanSelectCallsPerAttempt"] - mean_sql) < 1e-8,
        f"{prefix}: SQL mean mismatch",
    )
    latencies = [row[key] for key in ("p50Ms", "p95Ms", "p99Ms")]
    if successes:
        require(
            all(map(number, latencies)) and latencies == sorted(latencies),
            f"{prefix}: invalid percentiles",
        )
    else:
        require(
            all(v is None for v in latencies),
            f"{prefix}: unexpected successful latencies",
        )
    require(number(row["attemptP95Ms"]), f"{prefix}: missing attempt percentile")
    metrics = row["poolMetrics"]
    require(
        number(metrics["connectionTimeouts"]), f"{prefix}: missing pool timeout metric"
    )
    require(
        number(metrics["samples"]) and metrics["samples"] > 0,
        f"{prefix}: missing pool samples",
    )
    require(
        number(metrics["maxActive"]) and metrics["maxActive"] <= pool,
        f"{prefix}: invalid pool activity",
    )
    for field in ("dbSqlExecutionMs", "jvmCpuSeconds", "meanResponseBytes"):
        require(number(row[field]), f"{prefix}: invalid {field}")
    failures = []
    if errors >= 0.01:
        failures.append("ERROR_RATE")
    if successes < 100:
        failures.append("INSUFFICIENT_SUCCESS_SAMPLES")
    if mean_sql > budget:
        failures.append("MEAN_SQL_BUDGET")
    if (
        workers == 20
        and target is not None
        and (latencies[1] is None or latencies[1] > target)
    ):
        failures.append("P95")
    if metrics["connectionTimeouts"] != 0:
        failures.append("POOL_TIMEOUT")
    return {
        "dataset": size,
        "pool": pool,
        "scenario": scenario,
        "workers": workers,
        "requests": requests,
        "successes": successes,
        "errorRate": errors,
        "p95Ms": latencies[1],
        "p99Ms": latencies[2],
        "attemptP95Ms": row["attemptP95Ms"],
        "successPerSecond": row["successPerSecond"],
        "meanSql": mean_sql,
        "meanAcquireMs": metrics["meanAcquireMs"],
        "meanUsageMs": metrics["meanUsageMs"],
        "dbCpuSeconds": row.get("dbCpuSeconds"),
        "dbMemoryAfterBytes": row.get("dbMemoryAfterBytes"),
        "failures": failures,
    }


def catalog_report(data, sha, size, pool, mode, sweep=False):
    require(data["sha"] == sha, "source SHA mismatch")
    require(
        data["datasetWords"] == size
        and (data["datasetCharacters"], data["links"]) == DATASETS[size],
        "dataset shape mismatch",
    )
    require(
        data["poolSize"] == pool
        and data["poolMinIdle"] == pool
        and data["poolSweep"] is sweep,
        "pool/fixture mode mismatch",
    )
    warm, steady = (30, 120) if mode == "FULL" else (2, 5)
    require(
        data["mode"] == mode
        and data["warmupSeconds"] == warm
        and data["steadySeconds"] == steady,
        "measurement duration or mode mismatch",
    )
    require(data["ginFastUpdate"] is False, "wrong GIN policy")
    require(
        data["ginAfterBuild"]["pending_tuples"] == 0
        and data["ginAfterHttpLoad"]["pending_tuples"] == 0,
        "unexpected GIN pending list",
    )
    require(
        data["projectionKeyCount"] > 0
        and data["projectionInsertedRows"] == data["projectionKeyCount"],
        "projection insert count mismatch",
    )
    require(
        data["projectionInsertStatements"] > 0
        and data["projectionInsertStatements"] * 500 >= data["projectionKeyCount"],
        "invalid batch count",
    )
    require(number(data["projectionBuildMs"]), "missing projection build time")
    require(
        set(data["rankedQueryPlans"]) == PLAN_NAMES
        and set(data["rankedQueryPlanSummaries"]) == PLAN_NAMES,
        "missing ranked plans",
    )
    for name, plan in data["rankedQueryPlanSummaries"].items():
        require(
            plan["rightsScanLoops"] in (0, 1) and number(plan["executionMs"]),
            f"bad plan: {name}",
        )
        require(
            plan["membershipScanLoops"] == 0,
            f"unexpected managed membership scans: {name}",
        )
        require(plan["keyScanNodes"] in (0, 1), f"duplicate key scan nodes: {name}")
    if not sweep:
        for history in (data["adminHistory"], data["adminHistory"]["mixedHistory"]):
            for page in ("1", "20", "100"):
                require(
                    history[page]["sqlCalls"] == 1 and history[page]["samples"] >= 5,
                    "history SQL/sample budget",
                )
    rows = data["measurements"]
    expected = {
        (s, w)
        for s in (SWEEP if sweep else SCENARIOS)
        for w in ((20,) if sweep else (1, 20))
    }
    actual = {(r["scenario"], r["workers"]) for r in rows}
    require(
        actual == expected and len(rows) == len(expected),
        "missing or duplicate scenarios",
    )
    return [row_result(row, size, pool, steady) for row in rows]


def evaluate(root, sha, mode, pool):
    catalog = []
    for size in DATASETS:
        suffix = "" if pool == 5 else f"-pool-{pool}"
        data = read(
            root / f"catalog-{size}-evidence" / "r07" / f"catalog-{size}{suffix}.json"
        )
        catalog.extend(catalog_report(data, sha, size, pool, mode))
    sweep = []
    for size in POOLS:
        data = read(
            root / "pool-sweep-evidence" / "r07" / f"catalog-50000-pool-{size}.json"
        )
        sweep.extend(catalog_report(data, sha, 50000, size, "SCREENING", sweep=True))
    candidates = [
        p for p in POOLS if all(not r["failures"] for r in sweep if r["pool"] == p)
    ]
    verifier = read(root / "verifier-before-after-evidence" / "comparison.json")
    require(
        verifier["baseline"] == "9aa59488d723a5b4ea44092354fe588de4fd8b43"
        and verifier["sha"] == sha,
        "verifier source mismatch",
    )
    require(
        verifier["scope"] == "synthetic HTTPX transport", "unexpected verifier scope"
    )
    faults = {r["fault"]: r for r in verifier["results"]}
    require(
        set(faults) == {"none", "revision-drift", "hash-mismatch"}
        and len(verifier["results"]) == 3,
        "missing verifier fault cases",
    )
    require(
        all(
            r["sameVerdict"] is True and r["fullAcceptance"] is (name == "none")
            for name, r in faults.items()
        ),
        "verifier integrity regression",
    )
    require(
        faults["none"]["after"] < faults["none"]["before"],
        "no verifier request reduction",
    )
    failed = [r for r in catalog if r["failures"]]
    # This gate covers measured warm synthetic catalog only. Never authorize merge.
    verdict = (
        "WARM_CATALOG_TARGETS_MET"
        if mode == "FULL" and not failed and pool in candidates
        else "HOLD"
    )
    return {
        "sha": sha,
        "mode": mode,
        "pool": pool,
        "catalogScenarios": len(catalog),
        "catalogFailedScenarios": len(failed),
        "poolScenarios": len(sweep),
        "eligibleScreeningPools": candidates,
        "warmCatalogVerdict": verdict,
        "mergeVerdict": "HOLD",
        "catalog": catalog,
        "poolSweep": sweep,
        "verifier": verifier,
        "openEvidence": [
            "cold-cache benchmark",
            "media metadata/authorization performance",
            "per-request maximum SQL count (aggregate mean only)",
            "real local verifier and HSK1 upgrade UAT",
            "independent QA and exact-head CI",
            "deployment resource budget and full publication latency",
        ],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--mode", choices=("SCREENING", "FULL"), required=True)
    parser.add_argument("--pool", type=int, choices=POOLS, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = evaluate(args.root, args.sha, args.mode, args.pool)
    except (OSError, ValueError, KeyError, TypeError, IndexError) as exc:
        result = {
            "sha": args.sha,
            "mode": args.mode,
            "warmCatalogVerdict": "INVALID_EVIDENCE",
            "mergeVerdict": "HOLD",
            "error": str(exc),
        }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8"
    )
    print(
        "R0707_GATE",
        json.dumps(
            {
                k: v
                for k, v in result.items()
                if k not in ("catalog", "poolSweep", "verifier")
            }
        ),
    )
    if result["warmCatalogVerdict"] == "INVALID_EVIDENCE":
        return 2
    if (
        args.mode == "FULL"
        and result["warmCatalogVerdict"] != "WARM_CATALOG_TARGETS_MET"
    ):
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
