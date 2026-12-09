"""Opt-in local HTTP benchmark; no credentials or write requests.

Use an eligible synthetic published release. This measures the supplied deployment,
not an automatic NFR acceptance or database query-count benchmark.
"""

import argparse
import concurrent.futures
import json
import math
import statistics
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())


def percentile(values, q):
    return sorted(values)[max(0, math.ceil(q * len(values)) - 1)]


def measure(base, path, seconds, workers):
    deadline = time.monotonic() + seconds

    def worker():
        results = []
        while time.monotonic() < deadline:
            start = time.perf_counter()
            size = 0
            try:
                with OPENER.open(base + path, timeout=10) as response:
                    status = response.status
                    size = len(response.read(8 * 1024 * 1024 + 1))
                    if size > 8 * 1024 * 1024:
                        status = 0
            except urllib.error.HTTPError as exc:
                status = exc.code
                exc.close()
            except (OSError, TimeoutError):
                status = 0
            results.append(((time.perf_counter() - start) * 1000, status, size))
        return results

    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        results = [
            item
            for batch in pool.map(lambda _: worker(), range(workers))
            for item in batch
        ]
    times = [item[0] for item in results if item[1] == 200]
    statuses = {}
    for _, status, _ in results:
        statuses[str(status)] = statuses.get(str(status), 0) + 1
    return {
        "workers": workers,
        "requestedSeconds": seconds,
        "requests": len(results),
        "statuses": statuses,
        "errorRate": (len(results) - len(times)) / len(results) if results else 1,
        "p50Ms": round(percentile(times, 0.50), 2) if times else None,
        "p95Ms": round(percentile(times, 0.95), 2) if times else None,
        "p99Ms": round(percentile(times, 0.99), 2) if times else None,
        "meanResponseBytes": round(statistics.mean([row[2] for row in results]), 2)
        if results
        else 0,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--level-id", required=True)
    parser.add_argument("--release-id", required=True)
    parser.add_argument("--word-id", required=True)
    parser.add_argument("--character-id", required=True)
    parser.add_argument("--keyword", default="xue")
    parser.add_argument("--warmup", type=int, default=30)
    parser.add_argument("--seconds", type=int, default=120)
    parser.add_argument("--workers", type=int, nargs="+", default=[1, 20])
    parser.add_argument("--dataset-label", required=True)
    parser.add_argument(
        "--environment", required=True, help="Hardware, DB version and pool size"
    )
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    url = urllib.parse.urlsplit(base)
    if (
        url.scheme != "http"
        or url.hostname not in {"localhost", "127.0.0.1", "::1"}
        or url.username
        or url.password
        or url.path
        or url.query
        or url.fragment
    ):
        parser.error("Only a local loopback HTTP base URL is allowed")
    if (
        not 1 <= args.seconds <= 600
        or not 0 <= args.warmup <= 120
        or any(not 1 <= n <= 50 for n in args.workers)
    ):
        parser.error("Invalid load bounds")
    if args.output.exists():
        parser.error("Output must not already exist")
    import uuid

    for value in (args.level_id, args.release_id, args.word_id, args.character_id):
        try:
            uuid.UUID(value)
        except ValueError:
            parser.error("IDs must be UUIDs")

    def query(**values):
        return urllib.parse.urlencode(values)

    paths = {
        "search": "/api/v1/search?"
        + query(keyword=args.keyword, releaseId=args.release_id),
        "browse": "/api/v1/words?" + query(releaseId=args.release_id),
        "wordDetail": "/api/v1/words/"
        + args.word_id
        + "?"
        + query(releaseId=args.release_id),
        "characterDetail": "/api/v1/characters/"
        + args.character_id
        + "?"
        + query(releaseId=args.release_id),
        "reverse": "/api/v1/characters/"
        + args.character_id
        + "/words?"
        + query(releaseId=args.release_id),
    }
    with OPENER.open(
        base + "/api/v1/levels/" + args.level_id + "/release", timeout=10
    ) as response:
        release = json.load(response)
    if release["id"] != args.release_id:
        parser.error("Active release does not match requested release")
    for name, path in paths.items():
        with OPENER.open(base + path, timeout=10) as response:
            payload = json.load(response)
        if name in {"search", "browse", "reverse"} and not payload.get("items"):
            parser.error(name + " fixture has no results")
        if (
            name in {"wordDetail", "characterDetail"}
            and payload.get("releaseId") != args.release_id
        ):
            parser.error(name + " fixture release mismatch")
    output = {
        "dataset": args.dataset_label,
        "environment": args.environment,
        "releaseId": args.release_id,
        "counts": release["counts"],
        "measurements": {},
    }
    for name, path in paths.items():
        output["measurements"][name] = []
        for workers in args.workers:
            if args.warmup:
                measure(base, path, args.warmup, workers)
            result = measure(base, path, args.seconds, workers)
            output["measurements"][name].append(result)
            print(name, json.dumps(result, ensure_ascii=False), flush=True)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(output, target, indent=2)
        target.write("\n")


if __name__ == "__main__":
    main()
