"""R07.11.01 controlled experiment, not production search code."""

import argparse
import importlib
import copy
import functools
import json
import os
from pathlib import Path
import platform
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/r0711"))
verify = importlib.import_module("verify")
spike = importlib.import_module("spike")

request, require = spike.request, spike.require
VARIANTS = ("r0710", "r0711", "no_cjk", "native_prefix", "keyword_only")
SCENARIOS = ("selective", "broad", "single", "missing", "deep", "topic")
DECOYS = ["decoy-" + k for k in ("schema", "rank_version", "normalizer", "level")]


def mapping_variant(variant):
    m = json.loads(
        Path(__file__)
        .with_name("dictionary-with-cjk-baseline.json")
        .read_text(encoding="utf-8")
    )
    props = m["mappings"]["properties"]
    if variant in ("no_cjk", "native_prefix", "keyword_only"):
        for ch in ("HANZI_SIMPLIFIED", "HANZI_TRADITIONAL"):
            props[ch].pop("fields", None)
    if variant == "keyword_only":
        for ch in spike.CHANNELS:
            props.pop(ch + "_wc")
    return m


def query_variant(case, offset, size, variant, diagnostic=None):
    if variant == "r0710":
        return spike.query_body(case, offset, size)
    b = verify.body(case, offset, size)
    if variant in ("native_prefix", "keyword_only"):
        ranked = b["query"]["bool"]["must"][0]
        if "dis_max" in ranked:
            clauses = []
            for ch, needle, (exact, prefix, contains, tie) in zip(
                spike.CHANNELS, case["keys"], spike.WEIGHTS, strict=True
            ):
                if not needle:
                    continue
                tests = [
                    (exact, {"term": {ch: needle}}),
                    (prefix, {"prefix": {ch: {"value": needle}}}),
                ]
                if contains:
                    field = ch if variant == "keyword_only" else ch + "_wc"
                    tests.append(
                        (
                            contains,
                            {
                                "wildcard": {
                                    field: {"value": "*" + spike.escape(needle) + "*"}
                                }
                            },
                        )
                    )
                clauses.extend(
                    {"constant_score": {"filter": q, "boost": 2 * score + tie}}
                    for score, q in tests
                )
            ranked["dis_max"]["queries"] = clauses
    if diagnostic:
        # BOTH diagnostic queries exclude the same four known injected decoys.
        # Reduced scope is NEVER a candidate or allowed in runtime.
        require(
            variant == "r0711" and diagnostic in ("full", "reduced"),
            "Invalid diagnostic",
        )
        q = b["query"]["bool"]
        q["must_not"] = [{"ids": {"values": DECOYS}}]
        if diagnostic == "reduced":
            q["filter"] = [
                f
                for f in q["filter"]
                if not set(f["term"]) & {"schema", "rank_version", "level"}
            ]
    return b


def checker(variant, diagnostic=None):
    if variant == "r0710":
        return spike.check_search
    return functools.partial(
        verify.check,
        body_builder=functools.partial(
            query_variant, variant=variant, diagnostic=diagnostic
        ),
    )


def profile(index, case, offset, variant, diagnostic=None):
    b = query_variant(case, offset, 20, variant, diagnostic)
    b["profile"] = True
    result = request(
        "POST", "/" + index + "/_search?allow_partial_search_results=false", b
    )
    require(
        not result["timed_out"]
        and result["_shards"]["failed"] == 0
        and result["hits"]["total"] == {"value": len(case["hits"]), "relation": "eq"},
        "Profile query incomplete",
    )
    return {"tookMs": result["took"], "profile": result["profile"]}


def scenario(cases, name):
    case = cases["broad" if name == "deep" else name]
    offset = min(9980, len(case["hits"]) // 2) if name == "deep" else 0
    return case, offset


def parity(index, cases, check):
    count = 0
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
            count += 1
    try:
        check(index, cases["broad"], 10000, 20)
    except ValueError:
        return count
    raise spike.SpikeError("Window not enforced")


def sample(index, case, offset, check, seconds):
    warm = spike.measure(index, case, offset, 20, 2, checker=check)
    require(warm["errors"] == 0, "Warmup failed")
    row = spike.measure(index, case, offset, 20, seconds, checker=check)
    require(row["errors"] == 0 and row["successes"] > 0, "Measured parity/load error")
    return row


def build(index, variant, raw, wire):
    if variant == "r0710":
        return spike.create_index(index, raw)
    docs = copy.deepcopy(wire)
    if variant == "keyword_only":
        for d in docs:
            for ch in spike.CHANNELS:
                d["source"].pop(ch + "_wc")
    return verify.build(index, docs, mapping_variant(variant))


def run_variant(variant, round_no, raw, wire, cases, seconds, report):
    index = "r071101-" + uuid.uuid4().hex
    entry = {
        "variant": variant,
        "round": round_no,
        "measurements": [],
        "profiles": {},
        "metadataDiagnostics": [],
    }
    report["runs"].append(entry)
    try:
        entry["buildSeconds"] = build(index, variant, raw, wire)
        check = checker(variant)
        if variant != "r0710":
            source = copy.deepcopy(wire[0])
            if variant == "keyword_only":
                for ch in spike.CHANNELS:
                    source["source"].pop(ch + "_wc")
            entry["mappingChecks"] = verify.analyzer_checks(
                index, source, cjk_fields=variant == "r0711"
            )
        entry["parityChecks"] = parity(index, cases, check)
        # Capture actual segment/store stats; no forced merge, same refresh policy.
        stats = request("GET", "/" + index + "/_stats/store,segments,docs")["_all"][
            "primaries"
        ]
        entry["indexBytes"] = stats["store"]["size_in_bytes"]
        entry["segments"] = stats["segments"]["count"]
        entry["documents"] = stats["docs"]["count"]
        order = SCENARIOS if round_no == 1 else tuple(reversed(SCENARIOS))
        for name in order:
            case, offset = scenario(cases, name)
            row = {
                "scenario": name,
                "offset": offset,
                **sample(index, case, offset, check, seconds),
            }
            entry["measurements"].append(row)
            print(
                "R071101_RESULT",
                json.dumps({"variant": variant, "round": round_no, **row}),
                flush=True,
            )
        # Profile separately, outside all timed runs; timings are not benchmark measurements.
        for name in ("broad", "single", "deep"):
            case, offset = scenario(cases, name)
            entry["profiles"][name] = profile(index, case, offset, variant)
        if variant == "r0711":
            modes = ("full", "reduced") if round_no == 1 else ("reduced", "full")
            for mode in modes:
                for name in ("selective", "broad", "deep"):
                    case, offset = scenario(cases, name)
                    diag = checker(variant, mode)
                    diag(index, case, offset, 20)
                    row = {
                        "mode": mode,
                        "scenario": name,
                        "offset": offset,
                        **sample(index, case, offset, diag, seconds),
                    }
                    entry["metadataDiagnostics"].append(row)
                    entry["profiles"]["diagnostic-" + mode + "-" + name] = profile(
                        index, case, offset, variant, mode
                    )
                    print(
                        "R071101_METADATA",
                        json.dumps({"round": round_no, **row}),
                        flush=True,
                    )
        print(
            "R071101_VARIANT",
            json.dumps(
                {
                    k: v
                    for k, v in entry.items()
                    if k not in ("measurements", "profiles", "metadataDiagnostics")
                }
            ),
            flush=True,
        )
    finally:
        request("DELETE", "/" + index)


def evaluate(report):
    # Both repeats must satisfy every scenario, no averaging away a failed run.
    # R07.10 and reduced metadata diagnostics are never eligible for adoption.
    eligible = []
    for variant in VARIANTS[1:]:
        entries = [e for e in report["runs"] if e["variant"] == variant]
        if (
            len(entries) == 2
            and {e["round"] for e in entries} == {1, 2}
            and all(
                len(e["measurements"]) == len(SCENARIOS)
                and {r["scenario"] for r in e["measurements"]} == set(SCENARIOS)
                and e.get("parityChecks", 0) > 0
                and e.get("mappingChecks") == 10
                and all(
                    r["candidate"]
                    and r["errors"] == 0
                    and r["successes"] >= 100
                    and r["p95Ms"] is not None
                    and r["p95Ms"] <= 200
                    for r in e["measurements"]
                )
                for e in entries
            )
        ):
            eligible.append(variant)
    return {
        "eligibleScreeningVariants": eligible,
        "verdict": "CANDIDATE_ONLY" if eligible else "NO_SCREENING_CANDIDATE",
        "mergeVerdict": "HOLD",
        "adoption": "REVIEW_REQUIRED",
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--words", type=int, choices=[504, 10000, 50000], default=50000)
    p.add_argument("--seconds", type=int, choices=[5, 30], default=5)
    p.add_argument("--output", required=True, type=Path)
    args = p.parse_args()
    require(not args.output.exists(), "Refusing to overwrite evidence")
    info = request("GET", "/")
    require(
        info["cluster_name"] == "laoban-r0710-spike"
        and info["version"]["number"] == "8.19.26",
        "Unexpected cluster",
    )
    raw, cases, fixture_sha = spike.fixture(args.words)
    wire = verify.wire_documents(raw)
    report = {
        "sourceSha": subprocess.check_output(
            ["git", "rev-parse", "HEAD"], cwd=ROOT, text=True
        ).strip(),
        "fixtureSha256": fixture_sha,
        "datasetWords": args.words,
        "mode": "SAME_RUNNER_SEQUENTIAL_SCREENING",
        "workers": 20,
        "seconds": args.seconds,
        "esVersion": info["version"]["number"],
        "host": platform.platform(),
        "logicalCpuCount": os.cpu_count(),
        "runs": [],
        "mergeVerdict": "HOLD",
        "verdict": "INCOMPLETE",
    }
    try:
        for round_no, order in enumerate((VARIANTS, tuple(reversed(VARIANTS))), 1):
            for variant in order:
                run_variant(variant, round_no, raw, wire, cases, args.seconds, report)
        report.update(evaluate(report))
        print(
            "R071101_GATE",
            json.dumps({k: v for k, v in report.items() if k != "runs"}),
            flush=True,
        )
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("x", encoding="utf-8") as f:
            json.dump(report, f, indent=2)


if __name__ == "__main__":
    main()
