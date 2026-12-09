"""Evaluate paired admission fairness evidence without authorizing deployment."""

import argparse
import json
import math
import statistics
from pathlib import Path

from select_adaptive import FAULTS, ROUNDS, SEGMENTS, require


def evaluate(root, sha):
    policies = []
    for fair in (False, True):
        rows = []
        for fault in FAULTS:
            for round_no in ROUNDS:
                directory = root / f"r4-fairness-{fault}-round-{round_no}"
                paths = list(
                    (directory / str(fair).lower()).rglob("resource-verdict.json")
                )
                require(
                    len(paths) == 1, f"missing or ambiguous pair {directory}/{fair}"
                )
                row = json.loads(paths[0].read_text(encoding="utf-8"))
                require(row["sha"] == sha, "wrong SHA")
                require(row["evidenceValid"] is True, "invalid evidence")
                require(row["productionVerdict"] == "HOLD", "unexpected approval")
                require(row["fault"] == fault, "wrong fault")
                require(row["fairAdmission"] is fair, "wrong fairness mode")
                require(row["adaptiveCache"] is False, "adaptive not frozen")
                require(row["pageWindowEnabled"] is True, "window disabled")
                require(row["singleFlightEnabled"] is True, "flight disabled")
                require(row["profile"] == "standard" and row["pool"] == 5, "profile")
                require(row["coldLimit"] == 2 and row["waitMs"] == 500, "admission")
                cold = row["groups"]["cold"]
                require(cold["attempted"] == 1920, "wrong cold count")
                require(cold["ok"] + cold["busy"] == 1920, "cold accounting")
                require(0 < cold["ok"] <= 1920, "invalid cold success")
                require(
                    math.isclose(row["cold503Fraction"], cold["busy"] / 1920),
                    "cold ratio mismatch",
                )
                parts = row["mixedSegments"]
                require(set(parts) == set(SEGMENTS), "wrong segments")
                for segment, count in SEGMENTS.items():
                    part = parts[segment]
                    require(part["attempted"] == count, "wrong segment count")
                    require(0 <= part["busy"] <= count, "wrong segment busy")
                    require(part["ok"] + part["busy"] == count, "segment accounting")
                require(sum(p["ok"] for p in parts.values()) == cold["ok"], "totals")
                for kind in ("warm", "detail"):
                    require(row["groups"][kind]["ok"] == 240, "protected failure")
                require(row["poolMetrics"]["connectionTimeouts"] == 0, "pool timeout")
                rows.append(row)
        worst = {
            key: max(row["mixedSegments"][key]["busy"] / n for row in rows)
            for key, n in SEGMENTS.items()
        }
        policies.append(
            {
                "fairAdmission": fair,
                "cells": len(rows),
                "worstCold503": max(r["cold503Fraction"] for r in rows),
                "worstBySegment": worst,
                "worstSegment503": max(worst.values()),
                "medianColdP95Ms": statistics.median(
                    r["groups"]["cold"]["p95SuccessMs"] for r in rows
                ),
                "referencesMetEveryCell": all(
                    r["screeningVerdict"] == "REFERENCES_MET"
                    and all(r["diagnostics"].values())
                    for r in rows
                )
                and max(worst.values()) <= 0.10,
            }
        )
    # Prefer the existing simpler policy if both qualify; no gate waiver.
    candidate = next((p for p in policies if p["referencesMetEveryCell"]), None)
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
        require(args.required_jobs == "success", "paired workload failed")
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
    print("R4_FAIRNESS_SELECTION " + json.dumps(result))
    return 0 if result["evidenceValid"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
