"""Candidate admission model only, not actual PG latency or production limiter."""

import concurrent.futures
import json
import threading

# Pool 5 was actual FULL benchmark setting; reserve capacity for other lanes.
# 2 permits is a candidate, not approved SLO or production setting.
gate = threading.BoundedSemaphore(2)
started = threading.Barrier(3)
release = threading.Event()
lock = threading.Lock()
active = 0
peak = 0


def admitted(work):
    global active, peak
    if not gate.acquire(blocking=False):
        return "BUSY"
    try:
        with lock:
            active += 1
            peak = max(peak, active)
        try:
            return work()
        finally:
            with lock:
                active -= 1
    finally:
        gate.release()


def hold():
    started.wait(timeout=5)
    assert release.wait(5)
    return "OK"


with concurrent.futures.ThreadPoolExecutor(max_workers=20) as pool:
    first = [pool.submit(admitted, hold) for _ in range(2)]
    started.wait(timeout=5)
    try:
        excess = [pool.submit(admitted, lambda: "UNEXPECTED") for _ in range(18)]
        assert [f.result(timeout=5) for f in excess] == ["BUSY"] * 18
    finally:
        release.set()
    assert [f.result(timeout=5) for f in first] == ["OK", "OK"]
assert peak == 2 and active == 0


def error():
    raise RuntimeError("database failure")


try:
    admitted(error)
except RuntimeError:
    pass
else:
    raise AssertionError("error lost")
assert admitted(lambda: "OK") == "OK"
print(
    json.dumps(
        {
            "status": "PASS",
            "workers": 20,
            "peakAdmitted": peak,
            "busy": 18,
            "scope": "host admission model only; no PG queries, HTTP, latency or actual load-shedding policy",
        }
    )
)
