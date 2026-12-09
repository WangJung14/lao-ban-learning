import json
import tempfile
import unittest
from pathlib import Path

from evaluate_resources import LIMIT, HEAP, memory, resource_cell, evaluate, counters

SHA = "a" * 40
EVENTS = "low 0\nhigh 0\nmax 0\noom 0\noom_kill 0\noom_group_kill 0"


def fixture(path):
    path.mkdir(parents=True, exist_ok=True)
    schedule = [[{"group": "warm"} for _ in range(5)] for _ in range(240)]
    data = {
        "sha": SHA, "mode": "FULL_CELL", "scenario": "healthy",
        "clients": 5, "round": 1, "policy": "control", "waves": 240,
        "datasetWords": 504, "datasetCharacters": 300, "links": 828, "poolSize": 5,
        "offeredRequests": 1200, "completedRequests": 1200, "completed": True,
        "elapsedSeconds": 240.1, "schedule": schedule,
        "samples": [{"wave": w, "slot": s, "group": "warm"}
                    for w in range(240) for s in range(5)],
        "dbMemoryPeakBytes": 150_000_000, "dbMemoryLimit": LIMIT,
        "dbMemoryEvents": EVENTS, "jvmMaxHeapBytes": HEAP,
        "jvmHeapUsedAfterBytes": 100_000_000, "processCpuSeconds": 12.5,
        "connectionTimeouts": 0.0,
        "releaseId": "12345678-1234-1234-1234-123456789abc",
    }
    files = {
        "cell.json": json.dumps(data), "es-memory.peak": "1500000000",
        "es-memory.max": str(LIMIT), "es-memory.events": EVENTS,
        "es-oom-killed.txt": "false", "es-cpu.max": "200000 100000",
        "es-cpu.stat": "usage_usec 2000000\nnr_periods 10\nnr_throttled 1\nthrottled_usec 100",
        "exit-code.txt": "0", "maven.log": "BUILD SUCCESS", "elasticsearch.log": "ready",
        "process-time.txt": "Maximum resident set size (kbytes): 600000\nExit status: 0",
        "es-container-id.txt": "b" * 64,
        "es-identity.json": json.dumps({
            "cluster_name": "laoban-r0710-spike", "cluster_uuid": "cluster-1",
            "version": {"number": "8.19.26"},
        }),
    }
    for name, content in files.items():
        (path / name).write_text(content, encoding="utf-8")
    return data


class ResourceEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.path = self.root / "r505-healthy-full-5-round-1" / "control"
        self.data = fixture(self.path)

    def check(self):
        return resource_cell(self.path, SHA, "healthy", 5, 1, "control")

    def update(self, **values):
        self.data.update(values)
        (self.path / "cell.json").write_text(json.dumps(self.data))

    def test_valid_cell(self):
        self.assertTrue(self.check()["passed"])

    def test_exact_80_percent_boundary(self):
        maximum = LIMIT * 4 // 5
        self.assertTrue(memory(maximum, LIMIT, EVENTS, "PG")["passed"])
        self.assertFalse(memory(maximum + 1, LIMIT, EVENTS, "PG")["passed"])

    def test_oom_without_kill_fails(self):
        self.update(dbMemoryEvents=EVENTS.replace("oom 0", "oom 1"))
        self.assertFalse(self.check()["passed"])

    def test_es_oom_and_heap_oom(self):
        (self.path / "es-oom-killed.txt").write_text("true")
        self.assertFalse(self.check()["passed"])
        (self.path / "es-oom-killed.txt").write_text("false")
        (self.path / "maven.log").write_text("java.lang.OutOfMemoryError: Java heap space")
        self.assertFalse(self.check()["passed"])

    def test_memory_limit_and_missing_evidence(self):
        (self.path / "es-memory.max").write_text("max")
        with self.assertRaises(ValueError):
            self.check()
        (self.path / "es-memory.max").write_text(str(LIMIT))
        (self.path / "es-memory.peak").unlink()
        with self.assertRaises(OSError):
            self.check()

    def test_smoke_and_wrong_sha(self):
        self.update(mode="SMOKE")
        with self.assertRaises(ValueError):
            self.check()
        self.update(mode="FULL_CELL", sha="c" * 40)
        with self.assertRaises(ValueError):
            self.check()

    def test_timeout_and_duplicate_attempt(self):
        self.update(connectionTimeouts=1)
        self.assertFalse(self.check()["passed"])
        self.data["samples"][1] = self.data["samples"][0]
        self.update(samples=self.data["samples"])
        with self.assertRaises(ValueError):
            self.check()

    def test_invalid_counters(self):
        for bad in ("oom 0", "oom 0\noom_kill 0\noom 0", "oom -1\noom_kill 0"):
            with self.assertRaises(ValueError):
                counters(bad, "events", ("oom", "oom_kill"))

    def test_partial_matrix_cannot_pass(self):
        result = evaluate(self.root, SHA, 123, True)
        self.assertEqual(result["observedCells"], 1)
        self.assertEqual(result["resourceVerdict"], "HOLD")
        self.assertEqual(result["combinedVerdict"], "HOLD")
        self.assertFalse(result["evidenceComplete"])


if __name__ == "__main__":
    unittest.main()
