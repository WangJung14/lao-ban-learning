"""Read-only consolidated acceptance; never changes the gate register or releases."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import stat
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CF07 = ROOT / "docs/spikes/09R.01/cf07"
FINAL = ROOT / "docs/spikes/09S.02/final"
REGISTER = ROOT / "docs/sprint/TASK_09_FINAL_DECISION_REGISTER.json"
sys.path.insert(0, str(CF07))
from evidence import reconcile, compare_package  # noqa: E402
from source_audit import source, read, require  # noqa: E402

MAX_MEDIA = {"audio": (2 * 1024 * 1024, "mp3"), "strokes": (512 * 1024, "json")}
INTEGRATION = "5f6b862aa961df7717cbb3747ba3cda89970f56f"
DESIGN_FORK = "a2c22b28cd17826fa5d71565a3f5b8c2d0386509"
GATES = {
    "D0",
    "D1",
    "G-INTEGRATION",
    "G-CORE",
    "G-QUIZ",
    "G-MEM",
    "G-SECURITY",
    "G-RECOVERY",
    "G-RESOURCE",
}


def check_register(reg):
    require(reg["integrationHead"] == INTEGRATION, "INTEGRATION_PIN")
    require(
        len(reg["decisions"]) == 14
        and {d["id"] for d in reg["decisions"]}
        == {f"DEC09-{n:02}" for n in range(1, 15)}
        and all(
            d["status"] == "PO_APPROVED" and d["approvalEvidence"]
            for d in reg["decisions"]
        ),
        "PRODUCT_APPROVAL",
    )
    require(
        len(reg["gates"]) == len(GATES) and {g["id"] for g in reg["gates"]} == GATES,
        "GATE_REGISTER",
    )
    require(
        len(reg["changeRequests"]) == 1
        and reg["changeRequests"][0]["id"] == "CR09-01"
        and reg["changeRequests"][0]["status"] == "PO_APPROVED_PHASE_SCOPE",
        "SCOPE_APPROVAL",
    )
    return {"approved": 14, "gates": {g["id"]: g["status"] for g in reg["gates"]}}


def plain_path(path):
    # Local operator-controlled, quiescent copy only. No concurrent malicious
    # filesystem writer assumed; do not use as a production sandbox.
    path = Path(os.path.abspath(path))
    for p in reversed((path, *path.parents)):
        st = p.lstat()
        require(not stat.S_ISLNK(st.st_mode), "SYMLINK")
        require(
            not getattr(st, "st_file_attributes", 0)
            & getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0x400),
            "REPARSE_POINT",
        )
    return path


def verify_object(root, kind, digest, expected_size=None):
    require(
        isinstance(digest, str)
        and len(digest) == 64
        and all(c in "0123456789abcdef" for c in digest),
        "MEDIA_DIGEST",
    )
    maximum, ext = MAX_MEDIA[kind]
    path = plain_path(root / kind / digest[:2] / f"{digest}.{ext}")
    require(path.is_file(), "MEDIA_REGULAR_FILE")
    st = path.stat()
    require(0 < st.st_size <= maximum, "MEDIA_SIZE")
    if expected_size is not None:
        require(
            type(expected_size) is int and st.st_size == expected_size,
            "MEDIA_DECLARED_SIZE",
        )
    with path.open("rb") as f:
        raw = f.read(maximum + 1)
    require(
        len(raw) == st.st_size and hashlib.sha256(raw).hexdigest() == digest,
        "MEDIA_HASH",
    )
    require(path.stat().st_mtime_ns == st.st_mtime_ns, "MEDIA_CHANGED")
    return len(raw)


def verify_media(character_report, audio_report, storage, report_pins):
    root = plain_path(storage)
    require(root.is_dir(), "STORAGE_ROOT")
    cr, c = read(character_report)
    ar, a = read(audio_report)
    require(
        hashlib.sha256(cr).hexdigest() == report_pins["characterReportSha256"]
        and hashlib.sha256(ar).hexdigest() == report_pins["audioReportSha256"],
        "REPORT_CHANGED",
    )
    # Reconciliation must have passed first; do not infer that all links are
    # current/live merely from these report files.
    audio = {}
    for w in c["words"].values():
        for e in w["audioAssets"]:
            old = audio.setdefault(e["sha256"], e["sizeBytes"])
            require(old == e["sizeBytes"], "MEDIA_DIGEST_SIZE_CONFLICT")
    strokes = {e["sha256"] for e in c["characters"].values()}
    defaults = {e["sourceId"] for e in a["items"]}
    require(len(defaults) == 504 and len(c["characters"]) == 300, "MEDIA_SCOPE")
    total = 0
    for digest, size in sorted(audio.items()):
        total += verify_object(root, "audio", digest, size)
    for digest in sorted(strokes):
        total += verify_object(root, "strokes", digest)
    return {
        "defaultWordReferences": len(defaults),
        "strokeCharacterReferences": len(c["characters"]),
        "uniqueAudioObjects": len(audio),
        "uniqueStrokeObjects": len(strokes),
        "verifiedBytes": total,
        "scope": "REPORT_PINNED_LOCAL_BYTES_ONLY",
    }


def run_command(argv, *, cwd=ROOT, timeout=600):
    # No shell, no arbitrary commands from config, no raw stdout/stderr in
    # report (may contain local paths, source text or secrets).
    try:
        p = subprocess.run(
            argv,
            cwd=cwd,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
            check=False,
        )
        return p.returncode, p.stdout
    except (OSError, subprocess.TimeoutExpired):
        return 124, ""


def git_value(*args, cwd=ROOT):
    code, out = run_command(["git", *args], cwd=cwd, timeout=30)
    require(code == 0, "GIT_UNAVAILABLE")
    return out.strip()


def row(name, status, scope, detail=None):
    out = {"check": name, "status": status, "scope": scope}
    if detail is not None:
        out["detail"] = detail
    return out


def safe_check(name, scope, fn):
    try:
        return row(name, "PASS", scope, fn())
    except Exception as e:
        # Do not echo arbitrary exception strings which can contain raw
        # private source, paths or credentials.
        return row(name, "FAIL", scope, {"errorType": type(e).__name__})


def build_report(args):
    checks = []
    head = git_value("rev-parse", "HEAD")
    clean = not git_value("status", "--porcelain", "--untracked-files=no")
    checks.append(
        row(
            "repository",
            "PASS" if clean else "FAIL",
            "design tracked checkout only",
            {"trackedClean": clean},
        )
    )
    code, base = run_command(["git", "merge-base", INTEGRATION, head], timeout=30)
    base = base.strip()
    if code != 0:
        checks.append(
            row(
                "integration-topology",
                "BLOCKED",
                "integration commit or history unavailable",
            )
        )
    elif base == INTEGRATION:
        checks.append(
            row(
                "integration-topology",
                "PASS",
                "ancestry only, not merge approval",
                {"mergeBase": base},
            )
        )
    elif base == DESIGN_FORK:
        checks.append(
            row(
                "integration-topology",
                "BLOCKED",
                "known split: design does not contain latest integration commits",
                {"mergeBase": base, "integrationAncestor": False},
            )
        )
    else:
        checks.append(row("integration-topology", "FAIL", "unexpected branch fork"))
    if args.integration_worktree:

        def integration_check():
            checkout = plain_path(args.integration_worktree)
            require(checkout.is_dir() and checkout != ROOT, "SEPARATE_CHECKOUT")
            require(
                git_value("rev-parse", "HEAD", cwd=checkout) == INTEGRATION,
                "INTEGRATION_PIN",
            )
            require(
                not git_value(
                    "status", "--porcelain", "--untracked-files=no", cwd=checkout
                ),
                "INTEGRATION_DIRTY",
            )
            return {"head": INTEGRATION, "trackedClean": True}

        checks.append(
            safe_check(
                "integration-checkout",
                "separate pinned runtime checkout",
                integration_check,
            )
        )
    else:
        checks.append(
            row(
                "integration-checkout",
                "BLOCKED",
                "separate exact runtime checkout not supplied",
            )
        )
    reg = json.loads(REGISTER.read_text(encoding="utf-8"))
    checks.append(
        safe_check(
            "product-register", "product status only", lambda: check_register(reg)
        )
    )
    # Each check is independently visible; missing inputs never count as PASS.
    valid_source = False
    rows = None
    if args.source:
        try:
            rows, info = source(args.source)
            checks.append(
                row("raw-source", "PASS", "private source identity and structure", info)
            )
            valid_source = True
        except Exception as e:
            checks.append(
                row(
                    "raw-source",
                    "FAIL",
                    "private source identity and structure",
                    {"errorType": type(e).__name__},
                )
            )
    else:
        checks.append(row("raw-source", "BLOCKED", "missing source"))
    if valid_source:

        def reading_check():
            code, raw = run_command(
                ["node", str(FINAL / "audit-private.mjs"), str(args.source)]
            )
            require(code == 0, "PINYIN_PROCESS")
            data = json.loads(raw)
            require(
                data["ok"] == 504
                and data["positions"] == 828
                and data["erhua"] == 14
                and data["syllables"] == 814
                and data["errors"] == [],
                "PINYIN_COUNTS",
            )
            return {k: data[k] for k in ("ok", "positions", "erhua", "syllables")}

        checks.append(
            safe_check(
                "contextual-reading",
                "syntax only; editorial review separate",
                reading_check,
            )
        )
    else:
        checks.append(row("contextual-reading", "BLOCKED", "source prerequisite"))
    reports_pass = False
    if valid_source and args.audio_report and args.character_report:
        result = safe_check(
            "report-reconciliation",
            "historical report consistency only",
            lambda: reconcile(rows, args.audio_report, args.character_report),
        )
        checks.append(result)
        reports_pass = result["status"] == "PASS"
    else:
        checks.append(
            row(
                "report-reconciliation",
                "BLOCKED",
                "source and both full reports required",
            )
        )
    if reports_pass and args.media_root:
        checks.append(
            safe_check(
                "media-bytes",
                "report-pinned quiescent storage; no live DB assertion",
                lambda: verify_media(
                    args.character_report,
                    args.audio_report,
                    args.media_root,
                    result["detail"],
                ),
            )
        )
    else:
        checks.append(
            row(
                "media-bytes",
                "BLOCKED",
                "reconciled reports and local storage root required",
            )
        )
    if valid_source and all(
        (args.archive, args.archive_sha256, args.release_id, args.content_digest)
    ):
        checks.append(
            safe_check(
                "offline-archive",
                "archive structure/hash only",
                lambda: compare_package(
                    rows,
                    args.archive,
                    args.archive_sha256,
                    args.release_id,
                    args.content_digest,
                ),
            )
        )
    else:
        checks.append(
            row(
                "offline-archive",
                "BLOCKED",
                "eligible archive and independently trusted pins required",
            )
        )
    if args.research_tests:
        for name, argv in (
            (
                "cf07-tests",
                [sys.executable, "-m", "unittest", "discover", "-s", str(CF07)],
            ),
            (
                "zip-tests",
                [sys.executable, "-m", "unittest", "discover", "-s", "scripts/offline"],
            ),
            ("closure-probe", ["node", str(FINAL / "full-probe.mjs")]),
            ("framing-probe", ["node", str(CF07 / "test_framing.mjs")]),
        ):
            code, _ = run_command(argv)
            checks.append(
                row(
                    name,
                    "PASS" if code == 0 else "FAIL",
                    "synthetic research only",
                    {"exitCode": code},
                )
            )
    else:
        checks.append(row("research-tests", "NOT_RUN", "optional synthetic checks"))
    for name, scope in (
        (
            "live-db-reverify",
            "fresh hybrid and character full verification against quiescent live draft",
        ),
        (
            "editorial-rights",
            "actual approved readings, senses, audio, stroke, edition and distribution rights",
        ),
        ("db-media-restore", "operator backup restored to isolated DB/storage"),
        ("native-security-fsrs-recovery", "real device tests, actual learner restore"),
        (
            "cold-mixed-resource",
            "independent integration performance and resource evidence",
        ),
        ("independent-review", "reviewer-signed gate-specific acceptance"),
    ):
        checks.append(row(name, "NOT_RUN", scope))
    return {
        "schemaVersion": 1,
        "createdAt": datetime.now(timezone.utc).isoformat(),
        "designHead": head,
        "integrationHead": INTEGRATION,
        "checks": checks,
        "acceptance": "HOLD",
        "merge": "HOLD",
        "warning": "Read-only evidence collection. No technical gate closure, publication or independent approval.",
    }


def write_report(path, report):
    # A fresh file only. Do not overwrite another report or source/backup.
    path = Path(path).absolute()
    require(path.suffix.lower() == ".json", "REPORT_EXTENSION")
    require(path.parent.is_dir(), "REPORT_PARENT")
    plain_path(path.parent)
    with path.open("x", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
        f.write("\n")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in (
        "source",
        "audio-report",
        "character-report",
        "media-root",
        "archive",
        "integration-worktree",
    ):
        p.add_argument("--" + name, type=Path)
    for name in ("archive-sha256", "release-id", "content-digest"):
        p.add_argument("--" + name)
    p.add_argument("--research-tests", action="store_true")
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()
    try:
        report = build_report(args)
        write_report(args.output, report)
        counts = {
            s: sum(c["status"] == s for c in report["checks"])
            for s in ("PASS", "FAIL", "BLOCKED", "NOT_RUN")
        }
        print(
            json.dumps(
                {
                    "acceptance": "HOLD",
                    "checks": counts,
                    "designHead": report["designHead"],
                }
            )
        )
        return 2 if counts["FAIL"] else 3
    except Exception as e:
        print(json.dumps({"acceptance": "HOLD", "errorType": type(e).__name__}))
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
