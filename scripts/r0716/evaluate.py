"""R07.16/17: validate exact-head paired HTTP evidence; never authorize merge automatically."""

import argparse
import json
import math
from pathlib import Path

DATASETS = {504: (300, 828), 10000: (1000, 19000), 50000: (5000, 95000)}
PAIRED = {
    "searchSelective",
    "searchBroad",
    "searchSingleLetter",
    "searchMissing",
    "searchDeep",
    "globalSearch",
    "wordsBroad",
}
CONTROLS = {"browse", "wordDetail", "characterDetail", "reverse"}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def number(value):
    return type(value) in (int, float) and math.isfinite(value) and value >= 0


def expected_rows(words):
    controls = CONTROLS | ({"beyondWindow"} if words >= 10000 else set())
    return (
        {
            (engine, scenario, workers)
            for engine in ("PG", "ES")
            for scenario in PAIRED
            for workers in (1, 20)
        }
        | {("CONTROL", scenario, 20) for scenario in controls}
        | {("OUTAGE", "searchBroad", 20)}
    )


def validate_report(report, sha, words, mode, pool):
    require(report["sha"] == sha, "exact SHA mismatch")
    require(
        report["datasetWords"] == words
        and (report["datasetCharacters"], report["links"]) == DATASETS[words],
        "fixture shape mismatch",
    )
    require(report["poolSize"] == pool, "pool mismatch")
    warm, seconds = (30, 120) if mode == "FULL" else (2, 5)
    require(
        report["mode"] == mode
        and report["warmupSeconds"] == warm
        and report["steadySeconds"] == seconds,
        "wrong measurement duration",
    )
    require(
        report.get("recoveryVerified") is True and report.get("oracleVerified") is True,
        "incomplete live recovery or oracle",
    )
    for field in (
        "projectionBuildMs",
        "activationMs",
        "indexBuildMs",
        "rebuildMs",
        "indexBytes",
    ):
        require(number(report[field]), "missing resource/build evidence: " + field)
    require(
        report["indexBytes"] > 0 and report["projectionKeyCount"] > 0, "empty index"
    )
    rows = report["measurements"]
    expected = expected_rows(words)
    require(
        len(rows) == len(expected)
        and {(r["engine"], r["scenario"], r["workers"]) for r in rows} == expected,
        "incomplete/duplicate scenarios",
    )
    checked = []
    for r in rows:
        engine, scenario, workers = r["engine"], r["scenario"], r["workers"]
        require(
            r["poolSize"] == pool
            and number(r["elapsedSeconds"])
            and r["elapsedSeconds"] >= seconds - 0.1,
            "wrong pool/duration",
        )
        requests = r["requests"]
        require(type(requests) is int and requests > 0, "empty workload")
        require(
            all(type(v) is int and v >= 0 for v in r["statuses"].values())
            and sum(r["statuses"].values()) == requests,
            "invalid status totals",
        )
        successes = r["statuses"].get("200", 0)
        error = (requests - successes) / requests
        require(
            number(r["errorRate"]) and abs(r["errorRate"] - error) < 1e-8,
            "error rate mismatch",
        )
        require(
            number(r["successPerSecond"])
            and abs(r["successPerSecond"] - successes / r["elapsedSeconds"]) < 1e-6,
            "throughput mismatch",
        )
        require(
            type(r["esSuccesses"]) is int and r["esSuccesses"] >= 0,
            "missing route evidence",
        )
        require(
            type(r["parityErrors"]) is int
            and r["parityErrors"] == 0
            and not r["clientFailures"].get("PARITY_MISMATCH"),
            "HTTP response parity failed",
        )
        values = [r[k] for k in ("p50Ms", "p95Ms", "p99Ms")]
        require(
            (all(map(number, values)) and values == sorted(values))
            if successes
            else all(v is None for v in values),
            "invalid latency evidence",
        )
        require(
            number(r["attemptP95Ms"])
            and number(r["selectCalls"])
            and number(r["meanSelectCallsPerAttempt"])
            and abs(r["meanSelectCallsPerAttempt"] - r["selectCalls"] / requests)
            < 1e-8,
            "invalid SQL/attempt evidence",
        )
        p = r["poolMetrics"]
        require(
            number(p["connectionTimeouts"])
            and p["samples"] > 0
            and 0 <= p["maxActive"] <= pool,
            "invalid pool evidence",
        )
        failures = []
        if successes < 100:
            failures.append("SAMPLES")
        if error >= 0.01:
            failures.append("ERROR_RATE")
        if p["connectionTimeouts"] != 0:
            failures.append("POOL_TIMEOUT")
        budget = 8 if scenario in ("wordDetail", "characterDetail") else 5
        if r["meanSelectCallsPerAttempt"] > budget:
            failures.append("SQL_BUDGET")
        target = (
            150
            if scenario in ("wordDetail", "characterDetail")
            else (None if scenario in ("browse", "reverse") else 200)
        )
        if (
            engine != "OUTAGE"
            and workers == 20
            and target is not None
            and (values[1] is None or values[1] > target)
        ):
            failures.append("P95")
        if engine == "ES" and (r["esSuccesses"] != successes or r["esSuccesses"] == 0):
            failures.append("ROUTE_MISMATCH")
        if engine != "ES" and r["esSuccesses"] != 0:
            failures.append("UNEXPECTED_ES_ROUTE")
        checked.append(
            {
                "dataset": words,
                "engine": engine,
                "scenario": scenario,
                "workers": workers,
                "successes": successes,
                "p95Ms": values[1],
                "p99Ms": values[2],
                "errorRate": error,
                "meanSql": r["meanSelectCallsPerAttempt"],
                "rps": r["successPerSecond"],
                "esSuccesses": r["esSuccesses"],
                "failures": failures,
            }
        )
    return checked


def evaluate(root, sha, mode, pool):
    rows = []
    resource = []
    for words in DATASETS:
        matches = list((root / f"r0716-{words}-evidence").rglob(f"paired-{words}.json"))
        require(len(matches) == 1, f"missing/ambiguous evidence for {words}")
        report = json.loads(matches[0].read_text(encoding="utf-8"))
        rows.extend(validate_report(report, sha, words, mode, pool))
        resource.append(
            {
                k: report[k]
                for k in (
                    "datasetWords",
                    "indexBytes",
                    "indexBuildMs",
                    "rebuildMs",
                    "projectionBuildMs",
                    "activationMs",
                )
            }
        )
    scoped = [r for r in rows if r["engine"] == "ES"]
    controls = [r for r in rows if r["engine"] in ("CONTROL", "OUTAGE")]
    # PG performance is comparison evidence, not a prerequisite for selecting ES.
    # However baseline correctness/availability must hold; baseline P95 may miss target.
    baseline = [r for r in rows if r["engine"] == "PG"]
    baseline_ok = all(set(r["failures"]) <= {"P95"} for r in baseline)
    scoped_ok = all(not r["failures"] for r in scoped)
    controls_ok = all(not r["failures"] for r in controls)
    open_evidence = [
        "real HSK1 local verifier and migration UAT on actual dataset",
        "cold-start/cache and media metadata/authorization performance",
        "per-request maximum SQL count (aggregate mean measured)",
        "production CPU/RAM/storage budget, full publication latency and outage load shedding",
        "orphan/revoked generation retention, full periodic checksum integrity and least privilege",
        "independent QA review and exact-head project CI",
    ]
    return {
        "sha": sha,
        "mode": mode,
        "pool": pool,
        "rows": len(rows),
        "scopedVerdict": "SCOPED_WARM_TARGETS_MET"
        if scoped_ok and mode == "FULL"
        else "SCOPED_SCREENING_CANDIDATE"
        if scoped_ok
        else "HOLD",
        "warmVerdict": "WARM_TARGETS_MET"
        if baseline_ok and scoped_ok and controls_ok and mode == "FULL"
        else "HOLD",
        "baselineOk": baseline_ok,
        "controlsOk": controls_ok,
        "failedRows": sum(bool(r["failures"]) for r in rows),
        "mergeVerdict": "HOLD",
        "openEvidence": open_evidence,
        "measurements": rows,
        "resources": resource,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--mode", choices=["SCREENING", "FULL"], required=True)
    parser.add_argument("--pool", type=int, choices=[5, 10, 15, 20], required=True)
    parser.add_argument("--required-jobs", choices=["true", "false"], required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        require(
            args.required_jobs == "true",
            "required functional/benchmark job did not succeed",
        )
        result = evaluate(args.root, args.sha, args.mode, args.pool)
    except (ValueError, OSError, KeyError, TypeError, IndexError) as exc:
        result = {
            "sha": args.sha,
            "mode": args.mode,
            "warmVerdict": "INVALID_EVIDENCE",
            "mergeVerdict": "HOLD",
            "error": str(exc),
        }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(result, indent=2, allow_nan=False) + "\n", encoding="utf-8"
    )
    print(
        "R0717_GATE",
        json.dumps(
            {k: v for k, v in result.items() if k not in ("measurements", "resources")}
        ),
        flush=True,
    )
    return 2 if result["warmVerdict"] == "INVALID_EVIDENCE" else 0


if __name__ == "__main__":
    raise SystemExit(main())
