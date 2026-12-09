import copy
import unittest

from verify_resource import MIB, verify


class ResourceEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.report = {
            "sha": "abc",
            "accepted": True,
            "recoveryVerified": True,
            "datasetWords": 50000,
            "waves": 30,
            "poolSize": 5,
            "coldLimit": 2,
            "earlyAdmission": True,
            "resourceSizing": {
                "dbMemoryLimit": str(1024 * MIB),
                "dbMemoryPeak": 700 * MIB,
                "dbMemoryEvents": "oom 0\noom_kill 0",
                "dbCpuQuota": "100000 100000",
                "dbCpuStat": "usage_usec 100",
                "jvmMaxHeapBytes": 512 * MIB,
                "jvmAvailableProcessors": 1,
                "dbSizeBytes": 100,
                "esPrimaryStoreBytes": 200,
                "dbMaxConnections": 100,
            },
            "poolMetrics": {
                "connectionTimeouts": 0,
                "maxTotal": 5,
                "maxActive": 5,
            },
            "groups": {
                "cold": {"attempted": 480, "ok": 60, "busy": 420, "p95AllMs": 90},
                "warm": {"attempted": 60, "ok": 60, "busy": 0, "p95AllMs": 100},
                "detail": {"attempted": 60, "ok": 60, "busy": 0, "p95AllMs": 120},
            },
            "requestSqlSamples": [{"sql": {"executions": 7}} for _ in range(600)],
            "perRequestMaxSql": 7,
            "requestSqlGroups": {"detail-200": {"aboveReference": 0}},
        }
        self.es = {
            "memory.max": str(1536 * MIB),
            "memory.peak": str(1000 * MIB),
            "memory.events": "oom 0\noom_kill 0",
            "cpu.max": "100000 100000",
            "cpu.stat": "usage_usec 200",
        }

    def evaluate(self, report=None, es=None):
        return verify(
            self.report if report is None else report,
            self.es if es is None else es,
            "abc",
            "lean",
            5,
            True,
        )

    def test_valid_evidence_is_not_production_approval(self):
        result = self.evaluate()
        self.assertTrue(result["evidenceValid"])
        self.assertFalse(result["diagnostics"]["cold503Le10Pct"])
        self.assertEqual(result["screeningVerdict"], "REFERENCES_NOT_MET")
        self.assertEqual(result["productionVerdict"], "HOLD")

    def test_wrong_sha_fails(self):
        self.report["sha"] = "other"
        with self.assertRaisesRegex(ValueError, "SHA"):
            self.evaluate()

    def test_oom_fails(self):
        self.es["memory.events"] = "oom 1\noom_kill 1"
        with self.assertRaisesRegex(ValueError, "OOM"):
            self.evaluate()

    def test_resource_caps_must_be_observed(self):
        self.es["cpu.max"] = "200000 100000"
        with self.assertRaisesRegex(ValueError, "CPU quota"):
            self.evaluate()

    def test_missing_sql_or_timeout_fails(self):
        missing = copy.deepcopy(self.report)
        missing["requestSqlSamples"].pop()
        with self.assertRaisesRegex(ValueError, "SQL evidence"):
            self.evaluate(report=missing)
        self.report["poolMetrics"]["connectionTimeouts"] = 1
        with self.assertRaisesRegex(ValueError, "connection timeout"):
            self.evaluate()

    def test_protected_request_rejection_fails(self):
        self.report["groups"]["warm"].update(ok=59, busy=1)
        with self.assertRaisesRegex(ValueError, "protected request"):
            self.evaluate()

    def sustained(self):
        self.report.update(
            waves=120,
            sustained=True,
            fault="transport",
            elapsedSeconds=130,
            esSuccessDuringFault=0,
            remoteFailures=3,
            circuitOrBusy=20,
            recoveryMs=30000,
            dbSqlExecutionMs=4000,
            sqlHotspots=[{"query_id": "1", "total_ms": 4000}],
            fallbackPlans={"first": {}, "deep": {}},
            dbCpuStatBeforeWorkload=(
                "usage_usec 100\nnr_periods 1\nnr_throttled 0\nthrottled_usec 0"
            ),
            dbCpuStatAfterWorkload=(
                "usage_usec 200\nnr_periods 2\nnr_throttled 1\nthrottled_usec 20"
            ),
            capacityExperiment=True,
            waitMs=0,
            maxWaiters=0,
            queueCounts={
                "queued": 0,
                "queue_admitted": 0,
                "queue_timeout": 0,
                "queue_interrupted": 0,
            },
        )
        self.report["resourceSizing"].update(
            dbMemoryLimit=str(2048 * MIB),
            dbCpuQuota="200000 100000",
            jvmMaxHeapBytes=768 * MIB,
            jvmAvailableProcessors=2,
        )
        self.es.update({"memory.max": str(2048 * MIB), "cpu.max": "200000 100000"})
        for group in self.report["groups"].values():
            for key in ("attempted", "ok", "busy"):
                group[key] *= 4
            group["p95SuccessMs"] = group["p95AllMs"]
        self.report["requestSqlSamples"] *= 4

    def test_sustained_transport_evidence(self):
        self.sustained()
        result = verify(
            self.report,
            self.es,
            "abc",
            "standard",
            5,
            True,
            capacity=True,
            fault="transport",
        )
        self.assertEqual(result["dbCpuDelta"]["nr_throttled"], 1)
        self.assertEqual(result["productionVerdict"], "HOLD")

    def test_work_mem_must_be_applied_and_reset(self):
        self.sustained()
        self.report.update(
            scopedWorkMemMiB=8,
            defaultWorkMem="4MB",
            poolWorkMemAfter="4MB",
            workMemApplied=200,
        )

        def check():
            return verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
                work_mem_mib=8,
            )

        self.assertEqual(check()["workMemApplied"], 200)
        self.report["poolWorkMemAfter"] = "8MB"
        with self.assertRaisesRegex(ValueError, "leaked"):
            check()
        self.report["poolWorkMemAfter"] = "4MB"
        self.report["workMemApplied"] = 0
        with self.assertRaisesRegex(ValueError, "not applied"):
            check()

    def test_sustained_rejects_missing_fault_and_short_load(self):
        self.sustained()
        self.report["elapsedSeconds"] = 119
        with self.assertRaisesRegex(ValueError, "too short"):
            verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
            )
        self.report["elapsedSeconds"] = 120
        self.report["remoteFailures"] = 0
        with self.assertRaisesRegex(ValueError, "no remote failures"):
            verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
            )

    def test_cardinality_evidence_requires_guard_and_statistics(self):
        self.sustained()
        self.report.update(
            cardinalityExperiment=True,
            scopedExistsGuard=True,
            extendedStats=True,
            existsGuardCalls=240,
            statisticsEvidence={
                "columns": [
                    {"column_name": name, "target": 1000}
                    for name in ("grams", "key_value", "channel", "release_id")
                ],
                "extended": [{"statistics_name": "r4_key_scope_stats"}],
            },
            pairedGuardParityCases=45,
            pairedGuardPlans={
                name: {}
                for name in (
                    "equality-first",
                    "equality-deep",
                    "exists-first",
                    "exists-deep",
                )
            },
        )

        def check():
            return verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
                exists_guard=True,
                extended_stats=True,
            )

        self.assertEqual(check()["pairedGuardParityCases"], 45)
        self.report["existsGuardCalls"] = 0
        with self.assertRaisesRegex(ValueError, "not exercised"):
            check()
        self.report["existsGuardCalls"] = 240
        self.report["statisticsEvidence"]["columns"][0]["target"] = 100
        with self.assertRaisesRegex(ValueError, "wrong statistics target"):
            check()
        self.report["statisticsEvidence"]["columns"][0]["target"] = 1000
        self.report["pairedGuardParityCases"] = 44
        with self.assertRaisesRegex(ValueError, "incomplete guard parity"):
            check()

    def test_window_evidence_requires_loads_hits_and_exact_parity(self):
        self.sustained()
        self.report.update(
            windowExperiment=True,
            pageWindowEnabled=True,
            windowHits=300,
            windowLoads=100,
            rankingCalls=100,
            windowBoundaryCases=9,
        )

        def check():
            return verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
                page_window=True,
            )

        self.assertEqual(check()["rankingCalls"], 100)
        self.report["windowBoundaryCases"] = 8
        with self.assertRaisesRegex(ValueError, "boundary parity"):
            check()
        self.report["windowBoundaryCases"] = 9
        self.report["rankingCalls"] = 101
        with self.assertRaisesRegex(ValueError, "loads do not match"):
            check()
        self.report["rankingCalls"] = 100
        self.report["windowHits"] = 0
        with self.assertRaisesRegex(ValueError, "cache not exercised"):
            check()

    def test_mixed_search_requires_raw_segments_pollution_and_rights(self):
        self.sustained()
        segments = {
            "sequential": 720,
            "random": 480,
            "selective": 360,
            "missing": 240,
            "language": 120,
        }
        summaries = {}
        rows = []
        for segment, attempts in segments.items():
            ok = attempts // 8
            summaries[segment] = {
                "attempted": attempts,
                "ok": ok,
                "busy": attempts - ok,
                "p95AllMs": 100,
            }
            rows.extend(
                {
                    "segment": segment,
                    "status": 200 if i < ok else 503,
                    "sql": {"executions": 7},
                }
                for i in range(attempts)
            )
        rows.extend(
            {"segment": "protected", "status": 200, "sql": {"executions": 7}}
            for _ in range(480)
        )
        self.report.update(
            windowExperiment=True,
            pageWindowEnabled=False,
            windowHits=0,
            windowLoads=0,
            rankingCalls=240,
            windowBoundaryCases=9,
            mixedSearchExperiment=True,
            mixedSegments=summaries,
            mixedSearchParity=480,
            workloadEvictions=100,
            workloadOversize=0,
            requestSqlSamples=rows,
            pollutionEvidence={
                "distinctKeys": 80,
                "evictions": 17,
                "targetReloads": 1,
            },
            rightsEvidence={
                "scoped404": 2,
                "globalEmpty": 2,
                "visibleReleases": 0,
                "warmCacheHits": 1,
            },
        )

        def check():
            return verify(
                self.report,
                self.es,
                "abc",
                "standard",
                5,
                True,
                capacity=True,
                fault="transport",
                page_window=False,
                diverse=True,
            )

        self.assertTrue(check()["evidenceValid"])
        self.report["rightsEvidence"]["globalEmpty"] = 1
        with self.assertRaisesRegex(ValueError, "restricted release"):
            check()
        self.report["rightsEvidence"]["globalEmpty"] = 2
        self.report["pollutionEvidence"]["targetReloads"] = 0
        with self.assertRaisesRegex(ValueError, "pollution test"):
            check()
        self.report["pollutionEvidence"]["targetReloads"] = 1
        self.report["requestSqlSamples"][0]["status"] = 503
        with self.assertRaisesRegex(ValueError, "raw segment status"):
            check()


if __name__ == "__main__":
    unittest.main()
