"""Rank repeated bounded outage experiments; never approve production."""

import argparse
import json
import statistics
from pathlib import Path

CELLS = ((2, 0), (3, 250), (2, 500))
ROUNDS = (1, 2, 3)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def evaluate(root, sha):
    policies = []
    for cold, wait in CELLS:
        rows = []
        for run in ROUNDS:
            name = f"r4-capacity-cold-{cold}-wait-{wait}-round-{run}"
            files = list((root / name).rglob("resource-verdict.json"))
            require(len(files) == 1, f"missing or ambiguous {name}")
            row = json.loads(files[0].read_text(encoding="utf-8"))
            require(row["sha"] == sha, "wrong SHA")
            require(row["profile"] == "standard" and row["pool"] == 5, "wrong profile")
            require(row["early"] is True, "wrong admission mode")
            require(row["coldLimit"] == cold and row["waitMs"] == wait, "wrong cell")
            require(row["evidenceValid"] is True, "invalid evidence")
            require(row["productionVerdict"] == "HOLD", "unexpected approval")
            group = row["groups"]
            require(group["cold"]["attempted"] == 480, "wrong cold count")
            require(group["cold"]["ok"] + group["cold"]["busy"] == 480, "cold status")
            require(group["cold"]["ok"] > 0, "all cold rejected")
            for kind in ("warm", "detail"):
                require(group[kind]["attempted"] == 60, "wrong protected count")
                require(group[kind]["ok"] == 60, "protected request rejected")
            require(row["poolMetrics"]["connectionTimeouts"] == 0, "pool timeout")
            require(row["diagnostics"]["sqlReferencesMet"] is True, "SQL references")
            rows.append(row)

        def worst(kind, field):
            return max(r["groups"][kind][field] for r in rows)

        def median(kind, field):
            return statistics.median(r["groups"][kind][field] for r in rows)

        busy = [r["groups"]["cold"]["busy"] / 480 for r in rows]
        protected = all(
            r["groups"]["warm"]["p95AllMs"] <= 200
            and r["groups"]["detail"]["p95AllMs"] <= 150
            and r["dbPeakFraction"] <= 0.8
            and r["esPeakFraction"] <= 0.8
            for r in rows
        )
        policies.append(
            {
                "coldLimit": cold,
                "waitMs": wait,
                "rounds": len(rows),
                "cold503Median": statistics.median(busy),
                "cold503Worst": max(busy),
                "warmP95WorstMs": worst("warm", "p95AllMs"),
                "detailP95WorstMs": worst("detail", "p95AllMs"),
                "coldSuccessP95MedianMs": median("cold", "p95SuccessMs"),
                "protectedReferencesMetEveryRound": protected,
                "allReferencesMetEveryRound": protected and max(busy) <= 0.10,
            }
        )
    eligible = [p for p in policies if p["protectedReferencesMetEveryRound"]]
    candidate = min(
        eligible,
        key=lambda p: (
            p["cold503Worst"],
            p["cold503Median"],
            p["coldSuccessP95MedianMs"],
            p["coldLimit"],
            p["waitMs"],
        ),
        default=None,
    )
    return {
        "sha": sha,
        "evidenceValid": True,
        "policies": policies,
        "screeningCandidate": candidate,
        "selectionVerdict": (
            "REPEATABLE_REFERENCES_MET"
            if candidate and candidate["allReferencesMetEveryRound"]
            else "FURTHER_REMEDIATION_REQUIRED"
        ),
        "productionVerdict": "HOLD",
        "mergeVerdict": "HOLD",
        "scope": "three independent runner repeats per policy; not paired or soak",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--required-jobs", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        require(args.required_jobs == "success", "required workload job failed")
        result = evaluate(args.root, args.sha)
    except (OSError, ValueError, KeyError, TypeError) as exc:
        result = {
            "sha": args.sha,
            "evidenceValid": False,
            "error": str(exc),
            "productionVerdict": "HOLD",
            "mergeVerdict": "HOLD",
        }
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print("R4_CAPACITY_SELECTION " + json.dumps(result))
    return 0 if result["evidenceValid"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
