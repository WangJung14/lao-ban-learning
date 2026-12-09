"""R07.10 scoped Elasticsearch experiment. No production endpoints or credentials."""

import argparse
import base64
import concurrent.futures
import hashlib
import http.client
import json
import math
from pathlib import Path
import subprocess
import tempfile
import time
import uuid

CHANNELS = (
    "HANZI_SIMPLIFIED",
    "HANZI_TRADITIONAL",
    "PINYIN_PLAIN",
    "PINYIN_TONE",
    "VI",
)
WEIGHTS = (
    (1000, 800, 600, 1),
    (1000, 800, 600, 0),
    (900, 700, 550, 0),
    (950, 750, 0, 0),
    (850, 650, 500, 0),
)
DIGEST = "a" * 64
WINDOW = 10000
ROOT = Path(__file__).resolve().parents[2]
PORT = 19210


class SpikeError(RuntimeError):
    pass


def require(condition, message):
    if not condition:
        raise SpikeError(message)


def decode(value):
    return base64.b64decode(value).decode("utf-8")


def escape(value):
    return value.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")


def query_body(case, offset, size):
    if offset < 0 or size < 1 or size > 100 or offset + size > WINDOW:
        raise ValueError(
            "Outside spike result window: route to authoritative SQL in future adapter"
        )
    filters = [
        {"term": {"release": "a"}},
        {"term": {"digest": DIGEST}},
        {"term": {"normalizer": 2}},
    ]
    if case["type"] != "ALL":
        filters.append({"term": {"type": case["type"]}})
    if case["topic"]:
        filters.append({"term": {"topic": case["topic"]}})
    clauses = []
    for ch, needle, (exact, prefix, contains, tie) in zip(
        CHANNELS, case["keys"], WEIGHTS
    ):
        if not needle:
            continue
        escaped = escape(needle)
        tests = [
            (exact, {"term": {ch: needle}}),
            (prefix, {"wildcard": {ch + "_wc": {"value": escaped + "*"}}}),
        ]
        if contains:
            tests.append(
                (contains, {"wildcard": {ch + "_wc": {"value": "*" + escaped + "*"}}})
            )
        clauses.extend(
            {"constant_score": {"filter": q, "boost": 2 * score + tie}}
            for score, q in tests
        )
    ranked = (
        {"dis_max": {"queries": clauses, "tie_breaker": 0}}
        if clauses
        else {"match_none": {}}
    )
    return {
        "query": {"bool": {"filter": filters, "must": [ranked]}},
        "track_total_hits": True,
        "from": offset,
        "size": size,
        "sort": [{"_score": "desc"}, {"type": "desc"}, {"entity": "asc"}],
        "_source": [
            "entity",
            "type",
            "revision",
            "release",
            "digest",
            "normalizer",
            "topic",
        ],
    }


def mapping():
    props = {
        k: {"type": "keyword"} for k in ("entity", "type", "release", "digest", "topic")
    }
    props.update({k: {"type": "integer"} for k in ("revision", "normalizer")})
    for ch in CHANNELS:
        props[ch] = {"type": "keyword"}
        props[ch + "_wc"] = {"type": "wildcard"}
    return {
        "settings": {
            "number_of_shards": 1,
            "number_of_replicas": 0,
            "refresh_interval": "-1",
            "max_result_window": WINDOW,
        },
        "mappings": {"dynamic": "strict", "properties": props},
    }


def request(method, path, body=None, conn=None):
    own = conn is None
    conn = conn or http.client.HTTPConnection("127.0.0.1", PORT, timeout=30)
    try:
        raw = (
            body
            if isinstance(body, bytes)
            else (json.dumps(body).encode() if body is not None else None)
        )
        conn.request(
            method,
            path,
            body=raw,
            headers={
                "Content-Type": "application/x-ndjson"
                if isinstance(body, bytes)
                else "application/json"
            },
        )
        resp = conn.getresponse()
        data = resp.read()
        require(200 <= resp.status < 300, f"HTTP {resp.status}: {data[:500]!r}")
        return json.loads(data)
    finally:
        if own:
            conn.close()


def fixture(words):
    source = ROOT / "backend/src/main/java/com/laoban/catalog/domain"
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(
            [
                "javac",
                "-encoding",
                "UTF-8",
                "-d",
                tmp,
                str(source / "SearchNormalizer.java"),
                str(source / "DictionaryRanking.java"),
                str(Path(__file__).with_name("Fixture.java")),
            ],
            check=True,
        )
        result = subprocess.run(
            ["java", "-cp", tmp, "Fixture", str(words)],
            check=True,
            capture_output=True,
            encoding="utf-8",
        )
    docs, cases = [], {}
    for line in result.stdout.splitlines():
        parts = line.split("\t")
        if parts[0] == "D":
            _, entity, kind, release, digest, topic, *fields = parts
            doc = {
                "entity": entity,
                "type": kind,
                "release": release,
                "digest": digest,
                "topic": topic,
                "normalizer": 2,
                "revision": 1,
            }
            for ch, field in zip(CHANNELS, fields, strict=True):
                values = [decode(v) for v in field.split(",")] if field else []
                doc[ch] = doc[ch + "_wc"] = values
            docs.append(doc)
        elif parts[0] == "Q":
            _, name, kind, topic, *fields = parts
            cases[name] = {
                "type": kind,
                "topic": topic,
                "keys": [decode(v) for v in fields],
                "hits": [],
            }
        elif parts[0] == "H":
            _, name, entity, kind, rank = parts
            cases[name]["hits"].append((entity, kind, int(rank)))
        else:
            raise SpikeError("Unexpected fixture row")
    require(len(docs) == words + max(5, words // 10) + 2, "Incomplete fixture")
    require(len(cases) == 14, "Incomplete cases")
    return docs, cases, hashlib.sha256(result.stdout.encode()).hexdigest()


def create_index(index, docs):
    start = time.perf_counter()
    request("PUT", "/" + index, mapping())
    for pos in range(0, len(docs), 500):
        lines = []
        for doc in docs[pos : pos + 500]:
            key = ":".join(
                str(doc[k]) for k in ("release", "digest", "type", "entity", "revision")
            )
            lines.extend(
                (
                    json.dumps({"create": {"_id": key}}),
                    json.dumps(doc, ensure_ascii=False),
                )
            )
        result = request(
            "POST", "/" + index + "/_bulk", ("\n".join(lines) + "\n").encode()
        )
        require(
            not result.get("errors")
            and len(result["items"]) == len(docs[pos : pos + 500])
            and all(x["create"]["status"] == 201 for x in result["items"]),
            "Bulk failure",
        )
    request("POST", "/" + index + "/_refresh")
    require(
        request("GET", "/" + index + "/_count")["count"] == len(docs),
        "Index count mismatch",
    )
    return time.perf_counter() - start


def check_search(index, case, offset, size, conn=None):
    response = request(
        "POST",
        "/" + index + "/_search?allow_partial_search_results=false",
        query_body(case, offset, size),
        conn,
    )
    require(
        not response["timed_out"] and response["_shards"]["failed"] == 0,
        "Incomplete response",
    )
    hits = response["hits"]
    require(
        hits["total"]["relation"] == "eq"
        and hits["total"]["value"] == len(case["hits"]),
        "Exact total mismatch",
    )
    actual = []
    for row in hits["hits"]:
        d = row["_source"]
        require(
            d["release"] == "a"
            and d["digest"] == DIGEST
            and d["normalizer"] == 2
            and d["revision"] == 1,
            "Scope or revision mismatch",
        )
        require(not case["topic"] or d["topic"] == case["topic"], "Topic mismatch")
        actual.append((d["entity"], d["type"], row["_score"]))
    require(
        actual == case["hits"][offset : offset + size],
        "Ordered rank/page parity mismatch",
    )


def percentile(values, fraction):
    return (
        round(sorted(values)[math.ceil(len(values) * fraction) - 1], 3)
        if values
        else None
    )


def measure(index, case, offset, workers, seconds, checker=check_search):
    deadline = time.monotonic() + seconds

    def worker():
        times, errors = [], 0
        conn = http.client.HTTPConnection("127.0.0.1", PORT, timeout=30)
        try:
            while time.monotonic() < deadline:
                start = time.perf_counter()
                try:
                    checker(index, case, offset, 20, conn)
                except Exception:
                    errors += 1
                    conn.close()
                    # Fail closed. Never count bad parity as a successful response.
                    break
                times.append((time.perf_counter() - start) * 1000)
        finally:
            conn.close()
        return times, errors

    start = time.monotonic()
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        batches = list(pool.map(lambda _: worker(), range(workers)))
    elapsed = time.monotonic() - start
    times = [t for batch, _ in batches for t in batch]
    errors = sum(e for _, e in batches)
    return {
        "workers": workers,
        "seconds": seconds,
        "successes": len(times),
        "errors": errors,
        "p50Ms": percentile(times, 0.5),
        "p95Ms": percentile(times, 0.95),
        "p99Ms": percentile(times, 0.99),
        "successRps": round(len(times) / elapsed, 2),
        "candidate": errors == 0
        and len(times) >= 100
        and percentile(times, 0.95) <= 200,
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--words", type=int, choices=[504, 10000, 50000], required=True)
    p.add_argument("--seconds", type=int, default=5, choices=[5, 120])
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()
    require(not args.output.exists(), "Refusing to overwrite evidence")
    info = request("GET", "/")
    require(info["cluster_name"] == "laoban-r0710-spike", "Refusing non-spike cluster")
    require(info["version"]["number"] == "8.19.26", "Unexpected Elasticsearch version")
    docs, cases, digest = fixture(args.words)
    index = "r0710-" + uuid.uuid4().hex
    report = {
        "mode": "ES_DIRECT_SCOPED_SCREENING",
        "sourceSha": subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True
        ).strip(),
        "version": info["version"]["number"],
        "datasetWords": args.words,
        "documentsIncludingDecoys": len(docs),
        "fixtureSha256": digest,
        "measurements": [],
        "mergeVerdict": "HOLD",
    }
    try:
        report["buildSeconds"] = create_index(index, docs)
        # First, last within window, deep, missing and out-of-range within window.
        checks = 0
        for name, case in cases.items():
            total = len(case["hits"])
            for offset in sorted(
                {
                    0,
                    20,
                    min(9980, max(0, total - 20)),
                    min(9980, total // 2),
                    min(9980, total + 20),
                }
            ):
                check_search(index, case, offset, 20)
                checks += 1
        report["parityChecks"] = checks
        try:
            query_body(cases["broad"], 10000, 20)
        except ValueError:
            report["beyondWindowRejected"] = True
        else:
            raise SpikeError("Unbounded window accepted")
        for name in ("selective", "broad", "single", "missing", "deep", "topic"):
            case = cases["broad" if name == "deep" else name]
            offset = min(9980, len(case["hits"]) // 2) if name == "deep" else 0
            for workers in (1, 20):
                measure(index, case, offset, workers, 2)
                row = {
                    "scenario": name,
                    "offset": offset,
                    **measure(index, case, offset, workers, args.seconds),
                }
                report["measurements"].append(row)
                print("R0710_RESULT", json.dumps(row), flush=True)
                require(row["errors"] == 0, "Measurement request or parity failed")
        stats = request("GET", "/" + index + "/_stats/store")
        report["indexBytes"] = stats["_all"]["primaries"]["store"]["size_in_bytes"]
        report["verdict"] = (
            "CANDIDATE_ONLY"
            if all(x["candidate"] for x in report["measurements"] if x["workers"] == 20)
            else "NO_SCREENING_CANDIDATE"
        )
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("x", encoding="utf-8") as out:
            json.dump(report, out, indent=2)
        request("DELETE", "/" + index)
    print(
        "R0710_GATE",
        json.dumps({k: v for k, v in report.items() if k != "measurements"}),
    )


if __name__ == "__main__":
    main()
