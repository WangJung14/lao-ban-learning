"""Synthetic test inputs for gate logic only; not measured performance evidence."""

import json
import tempfile
import unittest
from pathlib import Path

from evaluate_task08_performance import (
    DATASETS,
    PLAN_NAMES,
    POOLS,
    SCENARIOS,
    SWEEP,
    catalog_report,
    evaluate,
)

SHA = "a" * 40


def fixture(size, pool=5, mode="SCREENING", sweep=False):
    warm, steady = (30, 120) if mode == "FULL" else (2, 5)
    chars, links = DATASETS[size]
    rows = []
    for name in sorted(SWEEP if sweep else SCENARIOS):
        for workers in (20,) if sweep else (1, 20):
            rows.append(
                {
                    "scenario": name,
                    "workers": workers,
                    "poolSize": pool,
                    "requests": 1000,
                    "statuses": {"200": 1000},
                    "errorRate": 0.0,
                    "elapsedSeconds": steady,
                    "successPerSecond": 1000 / steady,
                    "selectCalls": 3000,
                    "meanSelectCallsPerAttempt": 3,
                    "p50Ms": 20,
                    "p95Ms": 50,
                    "p99Ms": 80,
                    "attemptP95Ms": 50,
                    "poolMetrics": {
                        "connectionTimeouts": 0,
                        "samples": 100,
                        "maxActive": pool,
                        "meanAcquireMs": 2,
                        "meanUsageMs": 5,
                    },
                    "dbSqlExecutionMs": 500,
                    "jvmCpuSeconds": 1,
                    "meanResponseBytes": 123,
                }
            )
    history = {str(p): {"sqlCalls": 1, "samples": 5} for p in (1, 20, 100)}
    return {
        "sha": SHA,
        "datasetWords": size,
        "datasetCharacters": chars,
        "links": links,
        "poolSize": pool,
        "poolMinIdle": pool,
        "poolSweep": sweep,
        "mode": mode,
        "warmupSeconds": warm,
        "steadySeconds": steady,
        "ginFastUpdate": False,
        "ginAfterBuild": {"pending_tuples": 0},
        "ginAfterHttpLoad": {"pending_tuples": 0},
        "projectionKeyCount": 1000,
        "projectionInsertedRows": 1000,
        "projectionInsertStatements": 2,
        "projectionBuildMs": 500,
        "rankedQueryPlans": {p: [] for p in PLAN_NAMES},
        "rankedQueryPlanSummaries": {
            p: {
                "rightsScanLoops": 1,
                "membershipScanLoops": 0,
                "keyScanNodes": 1,
                "executionMs": 5,
            }
            for p in PLAN_NAMES
        },
        "adminHistory": {**history, "mixedHistory": history},
        "measurements": rows,
    }


class EvidenceTest(unittest.TestCase):
    def test_matrix_and_budget(self):
        rows = catalog_report(fixture(504), SHA, 504, 5, "SCREENING")
        self.assertEqual(len(rows), 18)
        self.assertTrue(all(not row["failures"] for row in rows))

    def test_reject_wrong_sha_mode_missing_duplicate_counts(self):
        for change in ("sha", "mode", "missing", "duplicate", "status"):
            data = fixture(504)
            if change == "sha":
                data["sha"] = "b" * 40
            elif change == "mode":
                data["steadySeconds"] = 4
            elif change == "missing":
                data["measurements"].pop()
            elif change == "duplicate":
                data["measurements"][-1] = data["measurements"][0]
            else:
                data["measurements"][0]["statuses"]["200"] = 999
            with self.subTest(change=change), self.assertRaises(ValueError):
                catalog_report(data, SHA, 504, 5, "SCREENING")

    def test_failed_latency_sql_and_pool_not_hidden(self):
        data = fixture(50000)
        row = next(
            r
            for r in data["measurements"]
            if r["scenario"] == "searchBroad" and r["workers"] == 20
        )
        row.update(p95Ms=300, p99Ms=500, selectCalls=6000, meanSelectCallsPerAttempt=6)
        row["poolMetrics"]["connectionTimeouts"] = 1
        actual = catalog_report(data, SHA, 50000, 5, "SCREENING")
        failed = next(
            r for r in actual if r["scenario"] == "searchBroad" and r["workers"] == 20
        )
        self.assertEqual(
            set(failed["failures"]), {"P95", "MEAN_SQL_BUDGET", "POOL_TIMEOUT"}
        )

    def test_all_failed_attempts_not_pass(self):
        data = fixture(504)
        row = data["measurements"][0]
        row.update(
            statuses={"0": 1000},
            errorRate=1,
            successPerSecond=0,
            p50Ms=None,
            p95Ms=None,
            p99Ms=None,
        )
        rows = catalog_report(data, SHA, 504, 5, "SCREENING")
        self.assertIn("ERROR_RATE", rows[0]["failures"])
        self.assertIn("INSUFFICIENT_SUCCESS_SAMPLES", rows[0]["failures"])

    def test_end_to_end_gate_never_authorizes_merge(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)

            def write(relative, data):
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(json.dumps(data), encoding="utf-8")

            for size in DATASETS:
                write(
                    f"catalog-{size}-evidence/r07/catalog-{size}.json",
                    fixture(size, mode="FULL"),
                )
            for pool in POOLS:
                write(
                    f"pool-sweep-evidence/r07/catalog-50000-pool-{pool}.json",
                    fixture(50000, pool, sweep=True),
                )
            write(
                "verifier-before-after-evidence/comparison.json",
                {
                    "sha": SHA,
                    "baseline": "9aa59488d723a5b4ea44092354fe588de4fd8b43",
                    "scope": "synthetic HTTPX transport",
                    "results": [
                        {
                            "fault": name,
                            "before": 100,
                            "after": 70,
                            "sameVerdict": True,
                            "fullAcceptance": name == "none",
                        }
                        for name in ("none", "revision-drift", "hash-mismatch")
                    ],
                },
            )
            result = evaluate(root, SHA, "FULL", 5)
            self.assertEqual(result["catalogScenarios"], 54)
            self.assertEqual(result["poolScenarios"], 20)
            self.assertEqual(result["warmCatalogVerdict"], "WARM_CATALOG_TARGETS_MET")
            self.assertEqual(result["mergeVerdict"], "HOLD")
            bad = fixture(50000, mode="FULL")
            bad["measurements"][-1]["poolMetrics"]["connectionTimeouts"] = 1
            write("catalog-50000-evidence/r07/catalog-50000.json", bad)
            self.assertEqual(
                evaluate(root, SHA, "FULL", 5)["warmCatalogVerdict"], "HOLD"
            )
            (root / "catalog-504-evidence/r07/catalog-504.json").unlink()
            with self.assertRaises(OSError):
                evaluate(root, SHA, "FULL", 5)


if __name__ == "__main__":
    unittest.main()
