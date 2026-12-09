"""Select a repeated synthetic cache policy; never authorize production."""

import argparse
import json
import statistics
from pathlib import Path

FAULTS = ("missing", "slow")
ROUNDS = (1, 2, 3)
SEGMENTS = {
    "sequential": 720,
    "random": 480,
    "selective": 360,
    "missing": 240,
    "language": 120,
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def evaluate(root, sha):
    policies = []
    for adaptive in (False, True):
        rows = []
        for fault in FAULTS:
            for round_no in ROUNDS:
                name = f"r4-adaptive-{fault}-{str(adaptive).lower()}-round-{round_no}"
                files = list((root / name).rglob("resource-verdict.json"))
                require(len(files) == 1, f"missing or ambiguous {name}")
                row = json.loads(files[0].read_text(encoding="utf-8"))
                require(row["sha"] == sha, "wrong SHA")
                require(row["evidenceValid"] is True, "invalid evidence")
                require(row["productionVerdict"] == "HOLD", "unexpected approval")
                require(
                    row["fault"] == fault and row["adaptiveCache"] is adaptive,
                    "wrong cell",
                )
                require(
                    row["pageWindowEnabled"] and row["singleFlightEnabled"],
                    "wrong policy",
                )
                require(
                    row["profile"] == "standard" and row["pool"] == 5, "wrong profile"
                )
                require(
                    row["coldLimit"] == 2 and row["waitMs"] == 500, "wrong admission"
                )
                cold = row["groups"]["cold"]
                require(cold["attempted"] == 1920, "wrong workload count")
                require(cold["ok"] + cold["busy"] == 1920, "wrong cold outcomes")
                require(cold["ok"] > 0, "no cold success")
                segments = row["mixedSegments"]
                require(set(segments) == set(SEGMENTS), "wrong segments")
                for segment, n in SEGMENTS.items():
                    part = segments[segment]
                    require(part["attempted"] == n, "wrong segment size")
                    require(part["ok"] + part["busy"] == n, "wrong segment outcomes")
                require(
                    sum(s["ok"] for s in segments.values()) == cold["ok"],
                    "wrong totals",
                )
                for kind in ("warm", "detail"):
                    require(row["groups"][kind]["ok"] == 240, "protected failure")
                require(row["poolMetrics"]["connectionTimeouts"] == 0, "pool timeout")
                rows.append(row)
        worst_segment = max(
            s["busy"] / s["attempted"]
            for r in rows
            for s in r["mixedSegments"].values()
        )
        policies.append(
            {
                "adaptiveCache": adaptive,
                "cells": len(rows),
                "worstCold503": max(r["cold503Fraction"] for r in rows),
                "worstSegment503": worst_segment,
                "medianRankingCallsPerColdSuccess": statistics.median(
                    r["rankingCallsPerColdSuccess"] for r in rows
                ),
                "medianColdSuccessP95Ms": statistics.median(
                    r["groups"]["cold"]["p95SuccessMs"] for r in rows
                ),
                "medianEvictions": statistics.median(
                    r["workloadEvictions"] for r in rows
                ),
                "referencesMetEveryCell": all(
                    r["screeningVerdict"] == "REFERENCES_MET"
                    and all(r["diagnostics"].values())
                    for r in rows
                )
                and worst_segment <= 0.10,
            }
        )
    current, adaptive = policies
    # Keep the simpler existing policy if both meet the gates. Promote adaptive only
    # if its worst segment is no worse and median ranking work improves by >= 10%.
    if adaptive["referencesMetEveryCell"] and (
        not current["referencesMetEveryCell"]
        or (
            adaptive["worstSegment503"] <= current["worstSegment503"]
            and adaptive["medianRankingCallsPerColdSuccess"]
            <= 0.9 * current["medianRankingCallsPerColdSuccess"]
        )
    ):
        candidate = adaptive
    elif current["referencesMetEveryCell"]:
        candidate = current
    else:
        candidate = None
    return {
        "sha": sha,
        "evidenceValid": True,
        "policies": policies,
        "screeningCandidate": candidate,
        "selectionVerdict": (
            "REPEATABLE_SYNTHETIC_REFERENCES_MET"
            if candidate
            else "FURTHER_REMEDIATION_REQUIRED"
        ),
        "productionVerdict": "HOLD",
        "mergeVerdict": "HOLD",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--required-jobs", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        require(args.required_jobs == "success", "required workload failed")
        result = evaluate(args.root, args.sha)
    except (OSError, ValueError, KeyError, TypeError, ArithmeticError) as exc:
        result = {
            "sha": args.sha,
            "evidenceValid": False,
            "error": str(exc),
            "productionVerdict": "HOLD",
            "mergeVerdict": "HOLD",
        }
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print("R4_ADAPTIVE_SELECTION " + json.dumps(result))
    return 0 if result["evidenceValid"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
