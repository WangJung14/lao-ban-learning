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


if __name__ == "__main__":
    unittest.main()
