"""R07.11: real versioned mapping, Java wire documents and live analyzer regression."""

import argparse
import importlib
import base64
import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import uuid

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/r0710"))
spike = importlib.import_module("spike")

RELEASE = "00000000-0000-4000-8000-000000000100"
LEVEL = "00000000-0000-4000-8000-000000000200"
T1 = "00000000-0000-4000-8000-000000000301"
T2 = "00000000-0000-4000-8000-000000000302"
MAPPING = ROOT / "backend/src/main/resources/search/dictionary-v1.json"
require = spike.require
request = spike.request


def wire_documents(docs):
    source = ROOT / "backend/src/main/java/com/laoban/catalog"
    rows = []
    for d in docs:
        fields = [
            ",".join(base64.b64encode(v.encode()).decode() for v in d[ch])
            for ch in spike.CHANNELS
        ]
        rows.append(
            "\t".join(
                [
                    "D",
                    d["entity"],
                    d["type"],
                    d["release"],
                    d["digest"],
                    d["topic"],
                    *fields,
                ]
            )
        )
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(
            [
                "javac",
                "-encoding",
                "UTF-8",
                "-d",
                tmp,
                str(source / "domain/SearchNormalizer.java"),
                str(source / "domain/DictionaryRanking.java"),
                str(source / "infrastructure/search/DictionaryIndexDocument.java"),
                str(Path(__file__).with_name("DocumentFixture.java")),
            ],
            check=True,
        )
        result = subprocess.run(
            ["java", "-cp", tmp, "DocumentFixture"],
            input="\n".join(rows) + "\n",
            encoding="utf-8",
            capture_output=True,
            check=True,
        )
    out = [json.loads(line) for line in result.stdout.splitlines()]
    require(len(out) == len(docs), "Mapper lost documents")
    require(len({d["id"] for d in out}) == len(out), "Document identity collision")
    for raw, doc in zip(docs, out, strict=True):
        s = doc["source"]
        require(
            s["schema"] == 1 and s["rank_version"] == 1 and s["normalizer"] == 2,
            "Version contract mismatch",
        )
        require(
            s["entity"] == raw["entity"]
            and s["digest"] == raw["digest"]
            and s["revision"] == raw["revision"]
            and s["type"] == raw["type"],
            "Wire identity mismatch",
        )
        for ch in spike.CHANNELS:
            require(
                set(s[ch]) == set(raw[ch]) and s[ch] == s[ch + "_wc"],
                "Normalized key drift",
            )
    return out


def body(case, offset, size):
    b = spike.query_body(case, offset, size)
    filters = b["query"]["bool"]["filter"]
    for f in filters:
        term = f["term"]
        if "release" in term:
            term["release"] = RELEASE
        if "topic" in term:
            term["topic"] = {"t1": T1, "t2": T2}[term["topic"]]
    filters.extend(
        {"term": {k: v}}
        for k, v in {"level": LEVEL, "schema": 1, "rank_version": 1}.items()
    )
    b["_source"].extend(["schema", "rank_version", "level"])
    return b


def check(index, case, offset, size, conn=None, body_builder=body):
    r = request(
        "POST",
        "/" + index + "/_search?allow_partial_search_results=false",
        body_builder(case, offset, size),
        conn,
    )
    require(not r["timed_out"] and r["_shards"]["failed"] == 0, "Partial result")
    hits = r["hits"]
    require(
        hits["total"] == {"value": len(case["hits"]), "relation": "eq"},
        "Exact total mismatch",
    )
    actual = []
    for hit in hits["hits"]:
        s = hit["_source"]
        require(
            s["release"] == RELEASE
            and s["digest"] == spike.DIGEST
            and s["level"] == LEVEL
            and s["schema"] == 1
            and s["rank_version"] == 1
            and s["normalizer"] == 2
            and s["revision"] == 1,
            "Wrong generation or revision",
        )
        require(
            not case["topic"] or {"t1": T1, "t2": T2}[case["topic"]] in s["topic"],
            "Wrong topic membership",
        )
        actual.append((s["entity"], s["type"], hit["_score"]))
    require(actual == case["hits"][offset : offset + size], "Java oracle mismatch")


def build(index, docs, index_mapping=None):
    start = time.monotonic()
    request(
        "PUT",
        "/" + index,
        index_mapping
        if index_mapping is not None
        else json.loads(MAPPING.read_text(encoding="utf-8")),
    )
    # Deliberately inconsistent documents must be excluded even if physically present.
    for k, v in (
        ("schema", 99),
        ("rank_version", 99),
        ("normalizer", 99),
        ("level", "00000000-0000-4000-8000-000000000999"),
    ):
        doc = copy.deepcopy(docs[0])
        doc["id"] = "decoy-" + k
        doc["source"][k] = v
        docs.append(doc)
    for pos in range(0, len(docs), 500):
        batch = docs[pos : pos + 500]
        lines = []
        for d in batch:
            lines += [
                json.dumps({"create": {"_id": d["id"]}}),
                json.dumps(d["source"], ensure_ascii=False),
            ]
        r = request("POST", "/" + index + "/_bulk", ("\n".join(lines) + "\n").encode())
        require(
            not r["errors"]
            and len(r["items"]) == len(batch)
            and all(x["create"]["status"] == 201 for x in r["items"]),
            "Bulk failure",
        )
    request("POST", "/" + index + "/_refresh")
    require(
        request("GET", "/" + index + "/_count")["count"] == len(docs),
        "Document count mismatch",
    )
    return time.monotonic() - start


def analyzer_checks(index, sample, cjk_fields=True):
    for field, text, expected in [
        ("HANZI_SIMPLIFIED.cjk_aux", "学习汉语", ["学习", "习汉", "汉语"]),
        ("HANZI_TRADITIONAL.cjk_aux", "學習漢語", ["學習", "習漢", "漢語"]),
        ("HANZI_SIMPLIFIED.cjk_aux", "学", ["学"]),
        ("HANZI_SIMPLIFIED", "学习汉语", ["学习汉语"]),
        ("PINYIN_TONE", "mǎ|", ["mǎ|"]),
        ("PINYIN_PLAIN", "lü", ["lü"]),
        ("VI", "hoc tap", ["hoc tap"]),
    ]:
        analysis = {"field": field, "text": text}
        if field.endswith(".cjk_aux") and not cjk_fields:
            analysis = {"analyzer": "cjk", "text": text}
        tokens = request("POST", "/" + index + "/_analyze", analysis)["tokens"]
        require([t["token"] for t in tokens] == expected, "Analyzer drift: " + field)
    # Strict dynamic mapping must reject unmodeled fields, not silently map them.
    bad = dict(sample["source"], unexpected="must be rejected")
    try:
        request("PUT", "/" + index + "/_doc/invalid-extra-field", bad)
    except spike.SpikeError as exc:
        require(
            "HTTP 400" in str(exc) and "strict_dynamic_mapping_exception" in str(exc),
            "Unexpected mapping error",
        )
    else:
        raise spike.SpikeError("Strict dynamic mapping failed")
    # Multi-topic exact filter regression independent of ranking fixture.
    doc = copy.deepcopy(sample["source"])
    doc["topic"] = [T1, T2]
    doc["release"] = "00000000-0000-4000-8000-000000000999"
    request("PUT", "/" + index + "/_doc/multi-topic-test?refresh=true", doc)
    for topic in (T1, T2):
        r = request(
            "POST",
            "/" + index + "/_count",
            {
                "query": {
                    "bool": {
                        "filter": [
                            {"term": {"release": doc["release"]}},
                            {"term": {"topic": topic}},
                        ]
                    }
                }
            },
        )
        require(r["count"] == 1, "Multi-topic membership mismatch")
    request("DELETE", "/" + index + "/_doc/multi-topic-test?refresh=true")
    return 10


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--words", type=int, choices=[504, 10000, 50000], required=True)
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()
    require(not args.output.exists(), "Refusing to overwrite evidence")
    info = request("GET", "/")
    require(
        info["cluster_name"] == "laoban-r0710-spike"
        and info["version"]["number"] == "8.19.26",
        "Unexpected cluster",
    )
    docs, cases, sha = spike.fixture(args.words)
    wire = wire_documents(docs)
    index = "r0711-" + uuid.uuid4().hex
    report = {
        "sourceSha": subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True
        ).strip(),
        "fixtureSha256": sha,
        "schema": 1,
        "rankVersion": 1,
        "normalizer": 2,
        "datasetWords": args.words,
        "mergeVerdict": "HOLD",
        "measurements": [],
    }
    try:
        report["buildSeconds"] = build(index, wire)
        report["mappingChecks"] = analyzer_checks(index, wire[0], cjk_fields=False)
        checks = 0
        for case in cases.values():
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
                check(index, case, offset, 20)
                checks += 1
        report["parityChecks"] = checks
        try:
            body(cases["broad"], 10000, 20)
        except ValueError:
            report["beyondWindowRejected"] = True
        else:
            raise spike.SpikeError("Result window not enforced")
        for name in ("selective", "broad", "single", "missing", "deep", "topic"):
            case = cases["broad" if name == "deep" else name]
            offset = min(9980, len(case["hits"]) // 2) if name == "deep" else 0
            for workers in (1, 20):
                spike.measure(index, case, offset, workers, 2, checker=check)
                row = {
                    "scenario": name,
                    "offset": offset,
                    **spike.measure(index, case, offset, workers, 5, checker=check),
                }
                report["measurements"].append(row)
                print("R0711_RESULT", json.dumps(row), flush=True)
                require(row["errors"] == 0, "Search parity/load error")
        stats = request("GET", "/" + index + "/_stats/store")
        report["indexBytes"] = stats["_all"]["primaries"]["store"]["size_in_bytes"]
        report["verdict"] = (
            "CANDIDATE_ONLY"
            if all(
                row["candidate"]
                for row in report["measurements"]
                if row["workers"] == 20
            )
            else "NO_SCREENING_CANDIDATE"
        )
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("x", encoding="utf-8") as out:
            json.dump(report, out, indent=2)
        request("DELETE", "/" + index)
    print(
        "R0711_GATE",
        json.dumps({k: v for k, v in report.items() if k != "measurements"}),
    )


if __name__ == "__main__":
    main()
