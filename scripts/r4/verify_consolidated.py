"""Read-only exact-head consolidated evidence check using authenticated gh CLI."""

import argparse
import json
import subprocess
import tempfile
from pathlib import Path
from subprocess import SubprocessError

WORKFLOWS = {
    "project": "ci.yml",
    "full": "r0710-elasticsearch-spike.yml",
    "offline": "task08b-offline-package.yml",
    "mixed": "task09-r4-mixed.yml",
    "resource": "task09-r4-resource-sizing.yml",
    "adaptive": "task09-r4-adaptive-cache.yml",
    "window": "task09-r4-page-window.yml",
    "flight": "task09-r4-single-flight.yml",
    "diverse": "task09-r4-mixed-search.yml",
}
ANCESTORS = (
    "5f6b862aa961df7717cbb3747ba3cda89970f56f",
    "b6cb7ac3ec88049b0984ca310bb6d62e2254c78e",
    "47958cebb707ba1f2e9108bbc2e11ccd427af8bf",
    "7d9cdb8b167d664567c65ad0cdd372a702440b78",
    "a07e5126b38db6cd93143cbea92d0c06da995e10",
    "55323963b9a6a6bd73779df9778183ec4784d499",
    "c00d585074cb48bd38cebe4cccfe32a17c66d255",
    "2f93adbfe932c6a09b2da3fc82f75dcd5d49e8be",
    "7c78e108d2b875c422e72eb66c882e8c0dd56ace",
)
HUMAN_GATES = [
    "approved resource/outage and per-request budgets",
    "actual exact-head HSK1, rights and released ZIP UAT",
    "production operations, security, recovery and retention",
    "Task09 decision freeze, native/language/security review",
    "independent QA and explicit PO/merge authorization",
]


def require(condition, message):
    if not condition:
        raise ValueError(message)


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def api(path):
    return json.loads(gh("api", path))


def select_run(runs, sha):
    exact = [r for r in runs if r["head_sha"] == sha and r["event"] == "push"]
    require(exact, "no exact-head push run")
    run = max(exact, key=lambda r: (r["run_number"], r["run_attempt"]))
    require(
        run["status"] == "completed" and run["conclusion"] == "success",
        f"run {run['id']} {run['status']}/{run['conclusion']}",
    )
    return run


def read_artifact(repo, run, artifact, filename):
    with tempfile.TemporaryDirectory() as tmp:
        gh(
            "run",
            "download",
            str(run),
            "--repo",
            repo,
            "--name",
            artifact,
            "--dir",
            tmp,
        )
        paths = list(Path(tmp).rglob(filename))
        require(len(paths) == 1, f"missing/ambiguous {artifact}/{filename}")
        return json.loads(paths[0].read_text(encoding="utf-8"))


def verify_full(data, sha):
    require(data["sha"] == sha, "FULL artifact SHA mismatch")
    require(data["mode"] == "FULL" and data["pool"] == 5, "wrong FULL mode/pool")
    require(data["rows"] == 101 and data["failedRows"] == 0, "FULL rows failed")
    require(data["baselineOk"] is True and data["controlsOk"] is True, "controls")
    require(data["warmVerdict"] == "WARM_TARGETS_MET", "warm target")
    require(data["scopedVerdict"] == "SCOPED_WARM_TARGETS_MET", "scoped target")


def verify_mixed(data, sha, words, waves, early):
    require(data["sha"] == sha, "mixed artifact SHA mismatch")
    require(data["datasetWords"] == words and data["waves"] == waves, "wrong cell")
    require(data["earlyAdmission"] is early, "wrong admission mode")
    require(data["poolSize"] == 5 and data["coldLimit"] == 2, "wrong pool/limit")
    require(data["accepted"] is True and data["recoveryVerified"] is True, "mixed")
    require(data["poolMetrics"]["connectionTimeouts"] == 0, "pool timeout")
    rows = data["requestSqlSamples"]
    require(len(rows) == waves * 20, "missing SQL samples")
    require(
        max(row["sql"]["executions"] for row in rows) == data["perRequestMaxSql"],
        "SQL maximum mismatch",
    )
    for kind, count in (("cold", 16), ("warm", 2), ("detail", 2)):
        group = data["groups"][kind]
        require(group["attempted"] == count * waves, "request count mismatch")
        require(group["ok"] + group["busy"] == count * waves, "HTTP outcome")
        if kind != "cold":
            require(group["busy"] == 0, "protected request rejected")
    require(data["groups"]["cold"]["ok"] > 0, "all cold rejected")
    return sum(v["aboveReference"] for v in data["requestSqlGroups"].values())


def verify_resource(data, sha, profile, pool, early):
    require(data["sha"] == sha, "resource artifact SHA mismatch")
    require(data["profile"] == profile and data["pool"] == pool, "wrong profile")
    require(data["early"] is early and data["evidenceValid"] is True, "resource")
    require(data["productionVerdict"] == "HOLD", "unexpected production approval")
    return data["screeningVerdict"]


ADAPTIVE_REVIEW_SHA = "7c78e108d2b875c422e72eb66c882e8c0dd56ace"
ADAPTIVE_REVIEW_RUN = 48210190190


def verify_adaptive_rejection(data):
    require(data["sha"] == ADAPTIVE_REVIEW_SHA, "adaptive review SHA mismatch")
    require(data["evidenceValid"] is True, "adaptive review evidence invalid")
    require(data["screeningCandidate"] is None, "adaptive review changed")
    require(
        data["selectionVerdict"] == "FURTHER_REMEDIATION_REQUIRED",
        "adaptive review verdict changed",
    )
    require(
        data["productionVerdict"] == "HOLD" and data["mergeVerdict"] == "HOLD",
        "unexpected adaptive approval",
    )
    policies = data["policies"]
    require(len(policies) == 2, "missing adaptive policy controls")
    require(
        {p["adaptiveCache"] for p in policies} == {False, True},
        "wrong adaptive policies",
    )
    require(
        all(p["cells"] == 6 and p["referencesMetEveryCell"] is False for p in policies),
        "adaptive review incomplete",
    )
    return {"decision": "ADAPTIVE_NOT_SELECTED", "sha": data["sha"]}


def verify_fairness_selection(data, sha):
    require(data["sha"] == sha, "fairness artifact SHA mismatch")
    require(data["evidenceValid"] is True, "fairness evidence invalid")
    require(
        data["productionVerdict"] == "HOLD" and data["mergeVerdict"] == "HOLD",
        "unexpected fairness approval",
    )
    require(
        data["selectionVerdict"] == "REPEATABLE_SYNTHETIC_REFERENCES_MET",
        "fairness policy references not met",
    )
    policies = data["policies"]
    require(len(policies) == 2, "incomplete paired evidence")
    require(
        {p["fairAdmission"] for p in policies} == {False, True},
        "wrong fairness controls",
    )
    require(all(p["cells"] == 6 for p in policies), "incomplete paired cells")
    candidate = data["screeningCandidate"]
    require(candidate is not None and candidate in policies, "no fairness candidate")
    require(candidate["referencesMetEveryCell"] is True, "fairness candidate failed")
    require(
        0 <= candidate["worstCold503"] <= 0.10
        and 0 <= candidate["worstSegment503"] <= 0.10,
        "fairness availability references not met",
    )
    segments = candidate["worstBySegment"]
    require(
        set(segments) == {"sequential", "random", "selective", "missing", "language"},
        "missing fairness segment evidence",
    )
    require(
        all(0 <= value <= 0.10 for value in segments.values()),
        "fairness segment references not met",
    )
    require(
        max(segments.values()) == candidate["worstSegment503"],
        "fairness segment maximum mismatch",
    )
    return candidate


def audit(repo, sha, base, policy="adaptive"):
    result = {
        "sha": sha,
        "develop": base,
        "policyGate": policy,
        "checks": {},
        "humanGates": HUMAN_GATES,
        "mergeVerdict": "HOLD",
        "productionVerdict": "HOLD",
    }
    checks = result["checks"]

    def check(name, action):
        try:
            checks[name] = {"status": "PASS", "evidence": action()}
        except (ValueError, KeyError, TypeError, OSError, SubprocessError) as exc:
            checks[name] = {"status": "HOLD", "reason": str(exc)}

    def lineage():
        actual = api(f"repos/{repo}/branches/develop")["commit"]["sha"]
        require(actual == base, "develop moved")
        for ancestor in (base, *ANCESTORS):
            comparison = api(f"repos/{repo}/compare/{ancestor}...{sha}")
            require(comparison["behind_by"] == 0, f"missing ancestor {ancestor}")
        return "all pinned ancestors retained"

    check("lineage", lineage)
    runs = {}
    workflows = dict(WORKFLOWS)
    if policy == "fairness":
        del workflows["adaptive"]
        workflows["fairness"] = "task09-r4-admission-fairness.yml"
    for name, file in workflows.items():

        def workflow(name=name, file=file):
            response = api(
                f"repos/{repo}/actions/workflows/{file}/runs"
                f"?head_sha={sha}&event=push&per_page=100"
            )
            run = select_run(response["workflow_runs"], sha)
            runs[name] = run["id"]
            return {"run": run["id"], "url": run["html_url"]}

        check(name, workflow)

    def full():
        data = read_artifact(
            repo, runs["full"], "r0717-release-verdict", "release-verdict.json"
        )
        verify_full(data, sha)
        return {"rows": data["rows"], "failed": data["failedRows"]}

    def offline():
        data = read_artifact(
            repo, runs["offline"], "offline-verifier-evidence", "verification.json"
        )
        require(data["verified"] is True, "ZIP verification missing")
        return {"archiveSha256": data["archiveSha256"], "counts": data["counts"]}

    def mixed():
        exceeded = 0
        for words in (10000, 50000):
            for waves in (5, 30):
                for early in (False, True):
                    flag = str(early).lower()
                    artifact = f"r4-mixed-{words}-early-{flag}-waves-{waves}"
                    data = read_artifact(
                        repo, runs["mixed"], artifact, f"mixed-{words}.json"
                    )
                    exceeded += verify_mixed(data, sha, words, waves, early)
        return {"cells": 8, "referenceExceedances": exceeded}

    def resource():
        cells = {}
        for profile in ("lean", "standard"):
            for pool in (5, 10):
                for early in (False, True):
                    flag = str(early).lower()
                    artifact = f"r4-sizing-{profile}-pool-{pool}-early-{flag}"
                    data = read_artifact(
                        repo, runs["resource"], artifact, "resource-verdict.json"
                    )
                    cells[artifact] = verify_resource(data, sha, profile, pool, early)
        return cells

    def adaptive():
        data = read_artifact(
            repo, runs["adaptive"], "r4-adaptive-selection", "selection.json"
        )
        require(data["sha"] == sha, "adaptive artifact SHA mismatch")
        require(data["evidenceValid"] is True, "adaptive evidence invalid")
        require(
            data["selectionVerdict"] == "REPEATABLE_SYNTHETIC_REFERENCES_MET",
            "adaptive policy references not met",
        )
        candidate = data["screeningCandidate"]
        require(candidate is not None, "no adaptive policy candidate")
        require(
            candidate["cells"] == 6 and candidate["referencesMetEveryCell"] is True,
            "incomplete adaptive policy evidence",
        )
        require(
            candidate["worstCold503"] <= 0.10 and candidate["worstSegment503"] <= 0.10,
            "adaptive availability references not met",
        )
        require(
            data["productionVerdict"] == "HOLD" and data["mergeVerdict"] == "HOLD",
            "unexpected approval",
        )
        return candidate

    def prior_adaptive():
        # Historical decision only, never current-head acceptance.
        run = api(f"repos/{repo}/actions/runs/{ADAPTIVE_REVIEW_RUN}")
        require(run["head_sha"] == ADAPTIVE_REVIEW_SHA, "wrong adaptive review run")
        require(
            run["status"] == "completed" and run["conclusion"] == "success",
            "adaptive review run incomplete",
        )
        data = read_artifact(
            repo, ADAPTIVE_REVIEW_RUN, "r4-adaptive-selection", "selection.json"
        )
        return verify_adaptive_rejection(data)

    def fairness():
        data = read_artifact(
            repo, runs["fairness"], "r4-fairness-selection", "selection.json"
        )
        return verify_fairness_selection(data, sha)

    for name, action in (
        ("fullArtifact", full),
        ("offlineArtifact", offline),
        ("mixedArtifacts", mixed),
        ("resourceArtifacts", resource),
    ):
        check(name, action)
    if policy == "fairness":
        check("adaptiveHistoricalRejection", prior_adaptive)
        check("fairnessArtifact", fairness)
    else:
        check("adaptiveArtifact", adaptive)
    result["automatedEvidenceComplete"] = all(
        row["status"] == "PASS" for row in checks.values()
    )
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", default="WangJung14/lao-ban-learning")
    parser.add_argument("--sha", required=True, help="full candidate commit SHA")
    parser.add_argument("--develop", required=True, help="reviewed develop SHA")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument(
        "--policy", choices=["adaptive", "fairness"], default="adaptive"
    )
    args = parser.parse_args()
    result = audit(args.repo, args.sha, args.develop, args.policy)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
    return 0 if result["automatedEvidenceComplete"] else 2


if __name__ == "__main__":
    raise SystemExit(main())
