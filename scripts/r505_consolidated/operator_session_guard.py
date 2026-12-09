"""Fail-closed guards for Operator acceptance sessions (S05-TL-07 & S05-TL-08).

Provides three independently testable subcommands invoked by
`docs/sprint/TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md` (Steps A and C):
1. `preflight-git`: Verifies main and R5-QA repository identity, expected branch,
   approved 40-hex HEAD SHA, clean `git status --porcelain`, and zero-exit Git calls.
2. `verify-restore-fingerprint`: Validates all 3 fields of the 32-table V20
   fingerprint (`public.<table>|<count>|<sha256>`), enforces exact 32 unique expected
   tables with no duplicates/missing/unexpected tables, compares actual restored DB
   table set and row counts, and explicitly scopes verification to table-set and
   row-count parity (never claiming unverified non-empty content-hash parity).
3. `verify-container-cleanup`: Executes `docker rm -f <name>`, checks its exit code,
   and confirms via `docker inspect` and `docker ps -a` that the disposable container
   no longer exists.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path
from typing import Any

SHA40_RE = re.compile(r"^[0-9a-f]{40}$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
CONTAINER_ID_RE = re.compile(r"^[0-9a-f]{64}$")
TABLE_NAME_RE = re.compile(r"^public\.[a-z][a-z0-9_]*$")
CONTAINER_NAME_RE = re.compile(r"^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,120}$")
OWNER_LABEL_KEY = "laoban.s05.owner"
OWNER_LABEL_VAL_RE = re.compile(r"^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,120}$")
EMPTY_SHA256 = hashlib.sha256(b"").hexdigest()
EXPECTED_QA_SHA = "6fe66c0ec04123bcaac7150333556d2370b56348"
MAX_BOUNDED_INT = (1 << 63) - 1

EXPECTED_V20_TABLES: frozenset[str] = frozenset(
    {
        "public.catalog_releases",
        "public.character_revision_media",
        "public.character_revisions",
        "public.characters",
        "public.content_audit_logs",
        "public.content_import_items",
        "public.content_import_jobs",
        "public.content_level_drafts",
        "public.content_topic_drafts",
        "public.curriculums",
        "public.flyway_schema_history",
        "public.foundation_metadata",
        "public.identity_action_grants",
        "public.identity_otp_challenges",
        "public.identity_pending_registrations",
        "public.identity_rate_windows",
        "public.identity_refresh_tokens",
        "public.identity_sessions",
        "public.identity_users",
        "public.levels",
        "public.media_assets",
        "public.media_objects",
        "public.media_uploads",
        "public.release_word_topics",
        "public.release_words",
        "public.topics",
        "public.word_character_links",
        "public.word_revision_examples",
        "public.word_revision_media",
        "public.word_revisions",
        "public.word_source_mappings",
        "public.words",
    }
)
EXPECTED_V20_TABLE_COUNT = 32


@dataclass(frozen=True)
class CommandResult:
    returncode: int
    stdout: str
    stderr: str


CommandRunner = Callable[[list[str]], CommandResult]


def _default_runner(argv: list[str]) -> CommandResult:
    try:
        proc = subprocess.run(
            argv,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=60,
            check=False,
        )
        return CommandResult(proc.returncode, proc.stdout, proc.stderr)
    except (OSError, subprocess.TimeoutExpired) as exc:
        return CommandResult(127, "", str(exc))


def _norm_path(path: Path) -> str:
    return os.path.normcase(str(path.resolve()))


def _check_single_repo(
    label: str,
    repo_path: Path,
    expected_sha: str,
    expected_branch: str | None,
    runner: CommandRunner,
    errors: list[str],
) -> dict[str, Any]:
    info: dict[str, Any] = {
        "repo": str(repo_path),
        "resolvedRoot": None,
        "repoRootMatched": False,
        "expectedSha": expected_sha,
        "expectedBranch": expected_branch,
        "actualBranch": None,
        "actualSha": None,
        "clean": False,
        "passed": False,
    }
    if not SHA40_RE.fullmatch(expected_sha):
        errors.append(f"{label}: expected SHA is not a valid 40-hex commit hash")
        return info

    repo_str = str(repo_path)
    inside = runner(["git", "-C", repo_str, "rev-parse", "--is-inside-work-tree"])
    if inside.returncode != 0 or inside.stdout.strip() != "true":
        errors.append(
            f"{label}: git rev-parse --is-inside-work-tree failed "
            f"(exit={inside.returncode})"
        )
        return info

    toplevel = runner(["git", "-C", repo_str, "rev-parse", "--show-toplevel"])
    actual_root_str = toplevel.stdout.strip()
    if toplevel.returncode != 0 or not actual_root_str:
        errors.append(
            f"{label}: git rev-parse --show-toplevel failed "
            f"(exit={toplevel.returncode})"
        )
        return info

    info["resolvedRoot"] = actual_root_str
    repo_ok = True
    if _norm_path(Path(actual_root_str)) != _norm_path(repo_path):
        errors.append(
            f"{label}: repository root mismatch "
            f"(actual={actual_root_str}, expected={repo_path})"
        )
        repo_ok = False
    else:
        info["repoRootMatched"] = True

    if expected_branch is not None:
        branch_res = runner(["git", "-C", repo_str, "branch", "--show-current"])
        actual_branch = branch_res.stdout.strip()
        info["actualBranch"] = actual_branch
        if branch_res.returncode != 0 or not actual_branch:
            errors.append(
                f"{label}: git branch --show-current failed or detached HEAD "
                f"(exit={branch_res.returncode})"
            )
            repo_ok = False
        elif actual_branch != expected_branch:
            errors.append(
                f"{label}: branch mismatch (actual={actual_branch}, "
                f"expected={expected_branch})"
            )
            repo_ok = False

    sha_res = runner(["git", "-C", repo_str, "rev-parse", "HEAD"])
    actual_sha = sha_res.stdout.strip()
    info["actualSha"] = actual_sha
    if sha_res.returncode != 0:
        errors.append(f"{label}: git rev-parse HEAD failed (exit={sha_res.returncode})")
        repo_ok = False
    elif not actual_sha:
        errors.append(f"{label}: git rev-parse HEAD returned empty SHA")
        repo_ok = False
    elif not SHA40_RE.fullmatch(actual_sha):
        errors.append(f"{label}: git rev-parse HEAD returned invalid SHA {actual_sha}")
        repo_ok = False
    elif actual_sha != expected_sha:
        errors.append(
            f"{label}: SHA mismatch (actual={actual_sha}, expected={expected_sha})"
        )
        repo_ok = False

    status_res = runner(
        ["git", "-C", repo_str, "status", "--porcelain=v1", "--untracked-files=all"]
    )
    if status_res.returncode != 0:
        errors.append(
            f"{label}: git status --porcelain failed (exit={status_res.returncode})"
        )
        repo_ok = False
    elif status_res.stdout.strip():
        dirty_count = len(status_res.stdout.strip().splitlines())
        errors.append(
            f"{label}: working tree is dirty ({dirty_count} porcelain entries)"
        )
        repo_ok = False
    else:
        info["clean"] = True

    info["passed"] = repo_ok
    return info


def verify_git_provenance(
    main_repo: Path,
    expected_main_branch: str,
    expected_main_sha: str,
    qa_repo: Path,
    expected_qa_sha: str = EXPECTED_QA_SHA,
    runner: CommandRunner = _default_runner,
) -> dict[str, Any]:
    """Verify full Git provenance for both main and R5-QA repositories."""
    errors: list[str] = []
    if not expected_main_branch or not expected_main_branch.strip():
        errors.append("mainRepo: expected branch must be non-empty")
    main_info = _check_single_repo(
        "mainRepo",
        main_repo,
        expected_main_sha,
        expected_main_branch.strip() if expected_main_branch else "",
        runner,
        errors,
    )
    qa_info = _check_single_repo(
        "qaRepo",
        qa_repo,
        expected_qa_sha,
        None,
        runner,
        errors,
    )
    return {
        "schemaVersion": 1,
        "passed": len(errors) == 0 and main_info["passed"] and qa_info["passed"],
        "errors": errors,
        "mainRepo": main_info,
        "qaRepo": qa_info,
    }


def parse_and_validate_fingerprint(
    text: str,
    expected_tables: frozenset[str] = EXPECTED_V20_TABLES,
) -> tuple[dict[str, tuple[int, str]], list[str]]:
    """Validate all 3 fields of original-v20-fingerprint.txt and exact 32-table set."""
    parsed: dict[str, tuple[int, str]] = {}
    errors: list[str] = []
    lines = text.lstrip("\ufeff").splitlines()
    if not lines:
        errors.append("fingerprint file is empty")
        return parsed, errors

    for line_no, raw_line in enumerate(lines, start=1):
        line = raw_line.strip()
        if not line:
            errors.append(f"fingerprint line {line_no}: blank line not allowed")
            continue
        parts = line.split("|")
        if len(parts) != 3:
            errors.append(
                f"fingerprint line {line_no}: expected 3 pipe-separated fields, "
                f"got {len(parts)}"
            )
            continue
        table, count_text, digest = parts
        if not TABLE_NAME_RE.fullmatch(table):
            errors.append(f"fingerprint line {line_no}: invalid table name '{table}'")
            continue
        if table in parsed:
            errors.append(f"fingerprint line {line_no}: duplicate table '{table}'")
            continue
        if not re.fullmatch(r"[0-9]+", count_text):
            errors.append(
                f"fingerprint line {line_no}: invalid row count '{count_text}'"
            )
            continue
        count = int(count_text)
        if count > MAX_BOUNDED_INT:
            errors.append(f"fingerprint line {line_no}: row count out of range")
            continue
        if not SHA256_RE.fullmatch(digest):
            errors.append(
                f"fingerprint line {line_no}: third field is not a 64-hex SHA-256 digest"
            )
            continue
        if count == 0 and digest != EMPTY_SHA256:
            errors.append(
                f"fingerprint line {line_no}: 0-row table '{table}' digest "
                f"does not match empty-content SHA-256"
            )
            continue
        if table not in expected_tables:
            errors.append(
                f"fingerprint line {line_no}: unexpected table '{table}' "
                "outside V20 schema"
            )
            continue
        parsed[table] = (count, digest)

    if len(parsed) != len(expected_tables):
        errors.append(
            f"fingerprint table count mismatch: parsed={len(parsed)}, "
            f"expected={len(expected_tables)}"
        )
    missing_in_fp = sorted(expected_tables - set(parsed))
    if missing_in_fp:
        errors.append(
            f"fingerprint missing expected V20 tables: {', '.join(missing_in_fp)}"
        )
    return parsed, errors


def parse_actual_table_counts(text: str) -> tuple[dict[str, int], list[str]]:
    """Parse `public.<table>|<count>` output emitted from restored PostgreSQL."""
    actual: dict[str, int] = {}
    errors: list[str] = []
    for line_no, raw_line in enumerate(text.lstrip("\ufeff").splitlines(), start=1):
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split("|")
        if len(parts) != 2:
            errors.append(
                f"actual counts line {line_no}: expected 'table|count', got '{line}'"
            )
            continue
        table, count_text = parts
        if not TABLE_NAME_RE.fullmatch(table):
            errors.append(f"actual counts line {line_no}: invalid table name '{table}'")
            continue
        if table in actual:
            errors.append(f"actual counts line {line_no}: duplicate table '{table}'")
            continue
        if not re.fullmatch(r"[0-9]+", count_text):
            errors.append(
                f"actual counts line {line_no}: invalid row count '{count_text}'"
            )
            continue
        count = int(count_text)
        if count > MAX_BOUNDED_INT:
            errors.append(f"actual counts line {line_no}: row count out of range")
            continue
        actual[table] = count
    return actual, errors


def verify_restore_tables(
    fingerprint_text: str,
    actual_counts_text: str,
    expected_tables: frozenset[str] = EXPECTED_V20_TABLES,
) -> dict[str, Any]:
    """Compare validated 32-table V20 fingerprint against actual restored DB tables."""
    fp_map, errors = parse_and_validate_fingerprint(fingerprint_text, expected_tables)
    actual_map, actual_errors = parse_actual_table_counts(actual_counts_text)
    errors.extend(actual_errors)

    missing_actual = sorted(set(fp_map) - set(actual_map))
    extra_actual = sorted(set(actual_map) - set(fp_map))
    if missing_actual:
        errors.append(f"actual DB missing tables: {', '.join(missing_actual)}")
    if extra_actual:
        errors.append(
            f"actual DB has unexpected extra tables: {', '.join(extra_actual)}"
        )
    if len(actual_map) != len(expected_tables):
        errors.append(
            f"actual DB table count mismatch: actual={len(actual_map)}, "
            f"expected={len(expected_tables)}"
        )

    verified_count = 0
    for table in sorted(set(fp_map) & set(actual_map)):
        expected_rows, _ = fp_map[table]
        actual_rows = actual_map[table]
        if actual_rows != expected_rows:
            errors.append(
                f"row count mismatch on {table}: actual={actual_rows}, "
                f"expected={expected_rows}"
            )
        else:
            verified_count += 1

    return {
        "schemaVersion": 1,
        "passed": len(errors) == 0 and verified_count == len(expected_tables),
        "verificationScope": "TABLE_SET_AND_ROW_COUNT_PARITY_ONLY",
        "contentHashParityVerified": False,
        "contentHashNote": (
            "Third fingerprint field (64-hex SHA-256, plus empty-table SHA-256 for "
            "0-row tables) is structurally validated; byte-exact non-empty table "
            "content-hash parity is NOT claimed because the original operator "
            "row-serializer SQL is not stored in this repository."
        ),
        "expectedTableCount": len(expected_tables),
        "fingerprintTableCount": len(fp_map),
        "actualTableCount": len(actual_map),
        "verifiedTableCount": verified_count,
        "errors": errors,
    }


def verify_container_cleanup(
    container_id: str,
    expected_owner_label: str,
    expected_container_name: str | None = None,
    runner: CommandRunner = _default_runner,
) -> dict[str, Any]:
    """Verify exact 64-hex container ID & ownership label before deleting by ID only."""
    errors: list[str] = []
    if not CONTAINER_ID_RE.fullmatch(container_id):
        errors.append(
            f"refusing cleanup: container ID is not a 64-hex Docker ID: '{container_id}'"
        )
    if not OWNER_LABEL_VAL_RE.fullmatch(expected_owner_label):
        errors.append(
            f"refusing cleanup: invalid expected ownership label: '{expected_owner_label}'"
        )
    if expected_container_name is not None and not CONTAINER_NAME_RE.fullmatch(
        expected_container_name
    ):
        errors.append(
            f"refusing cleanup: invalid expected container name: '{expected_container_name}'"
        )
    if errors:
        return {
            "schemaVersion": 2,
            "containerId": container_id,
            "expectedOwnerLabel": expected_owner_label,
            "expectedContainerName": expected_container_name,
            "ownershipVerified": False,
            "rmAttempted": False,
            "rmExitCode": None,
            "postInspectExitCode": None,
            "containerRemoved": False,
            "cleanupVerified": False,
            "errors": errors,
        }

    # Inspect exact 64-hex container ID & ownership label BEFORE any deletion.
    inspect_fmt = (
        f'{{{{.Id}}}}|{{{{index .Config.Labels "{OWNER_LABEL_KEY}"}}}}|{{{{.Name}}}}'
    )
    pre_inspect = runner(["docker", "inspect", "--format", inspect_fmt, container_id])
    if pre_inspect.returncode != 0:
        errors.append(
            f"pre-delete docker inspect failed for {container_id} "
            f"(exit={pre_inspect.returncode}); refusing unsafe cleanup"
        )
        return {
            "schemaVersion": 2,
            "containerId": container_id,
            "expectedOwnerLabel": expected_owner_label,
            "expectedContainerName": expected_container_name,
            "ownershipVerified": False,
            "rmAttempted": False,
            "rmExitCode": None,
            "postInspectExitCode": None,
            "containerRemoved": False,
            "cleanupVerified": False,
            "errors": errors,
        }

    parts = pre_inspect.stdout.strip().split("|")
    if len(parts) != 3:
        errors.append(
            "pre-delete docker inspect returned malformed metadata; refusing cleanup"
        )
        return {
            "schemaVersion": 2,
            "containerId": container_id,
            "expectedOwnerLabel": expected_owner_label,
            "expectedContainerName": expected_container_name,
            "ownershipVerified": False,
            "rmAttempted": False,
            "rmExitCode": None,
            "postInspectExitCode": None,
            "containerRemoved": False,
            "cleanupVerified": False,
            "errors": errors,
        }

    actual_id, actual_owner, actual_name = parts
    clean_name = actual_name.lstrip("/")
    if actual_id != container_id:
        errors.append(
            f"container ID mismatch before deletion "
            f"(actual={actual_id}, expected={container_id}); refusing cleanup"
        )
    if actual_owner != expected_owner_label:
        errors.append(
            f"ownership label '{OWNER_LABEL_KEY}' mismatch "
            f"(actual='{actual_owner}', expected='{expected_owner_label}'); "
            "refusing to delete non-owned container"
        )
    if expected_container_name is not None and clean_name != expected_container_name:
        errors.append(
            f"container name mismatch for owned ID "
            f"(actual='{clean_name}', expected='{expected_container_name}'); "
            "refusing cleanup"
        )
    if errors:
        return {
            "schemaVersion": 2,
            "containerId": container_id,
            "expectedOwnerLabel": expected_owner_label,
            "expectedContainerName": expected_container_name,
            "ownershipVerified": False,
            "rmAttempted": False,
            "rmExitCode": None,
            "postInspectExitCode": None,
            "containerRemoved": False,
            "cleanupVerified": False,
            "errors": errors,
        }

    # Remove strictly by exact 64-hex container ID (never by name).
    rm_res = runner(["docker", "rm", "-f", container_id])
    if rm_res.returncode != 0:
        errors.append(f"docker rm -f {container_id} failed (exit={rm_res.returncode})")

    post_inspect = runner(["docker", "inspect", container_id])
    if post_inspect.returncode == 0:
        errors.append(
            f"container {container_id} still exists after docker rm -f "
            "(docker inspect succeeded)"
        )

    ps_res = runner(
        [
            "docker",
            "ps",
            "-a",
            "--no-trunc",
            "--filter",
            f"id={container_id}",
            "--format",
            "{{.ID}}",
        ]
    )
    if ps_res.returncode != 0:
        errors.append(f"docker ps -a verification failed (exit={ps_res.returncode})")
    else:
        listed = [line.strip() for line in ps_res.stdout.splitlines() if line.strip()]
        if container_id in listed:
            errors.append(
                f"container {container_id} still listed in docker ps -a after cleanup"
            )

    removed = post_inspect.returncode != 0 and (
        ps_res.returncode == 0
        and container_id
        not in [line.strip() for line in ps_res.stdout.splitlines() if line.strip()]
    )
    return {
        "schemaVersion": 2,
        "containerId": container_id,
        "expectedOwnerLabel": expected_owner_label,
        "expectedContainerName": expected_container_name,
        "ownershipVerified": True,
        "rmAttempted": True,
        "rmExitCode": rm_res.returncode,
        "postInspectExitCode": post_inspect.returncode,
        "containerRemoved": removed,
        "cleanupVerified": len(errors) == 0 and removed,
        "errors": errors,
    }


def _write_report(path: Path | None, payload: dict[str, Any]) -> None:
    if path is None:
        return
    if path.suffix.lower() != ".json":
        raise ValueError("output path must end with .json")
    with path.open("x", encoding="utf-8") as handle:
        json.dump(payload, handle, indent=2)
        handle.write("\n")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    p_git = sub.add_parser("preflight-git")
    p_git.add_argument("--main-repo", type=Path, required=True)
    p_git.add_argument("--expected-main-branch", required=True)
    p_git.add_argument("--expected-main-sha", required=True)
    p_git.add_argument("--qa-repo", type=Path, required=True)
    p_git.add_argument("--expected-qa-sha", default=EXPECTED_QA_SHA)
    p_git.add_argument("--output", type=Path, default=None)

    p_fp = sub.add_parser("verify-restore-fingerprint")
    p_fp.add_argument("--fingerprint", type=Path, required=True)
    p_fp.add_argument("--actual-counts", type=Path, required=True)
    p_fp.add_argument("--output", type=Path, default=None)

    p_clean = sub.add_parser("verify-container-cleanup")
    p_clean.add_argument("--container-id", required=True)
    p_clean.add_argument("--expected-owner-label", required=True)
    p_clean.add_argument("--expected-container-name", default=None)
    p_clean.add_argument("--output", type=Path, default=None)

    args = parser.parse_args(argv)
    if args.command == "preflight-git":
        report = verify_git_provenance(
            args.main_repo,
            args.expected_main_branch,
            args.expected_main_sha,
            args.qa_repo,
            args.expected_qa_sha,
        )
        ok = bool(report["passed"])
    elif args.command == "verify-restore-fingerprint":
        fp_text = args.fingerprint.read_text(encoding="utf-8-sig")
        actual_text = args.actual_counts.read_text(encoding="utf-8-sig")
        report = verify_restore_tables(fp_text, actual_text)
        ok = bool(report["passed"])
    else:
        report = verify_container_cleanup(
            args.container_id,
            args.expected_owner_label,
            args.expected_container_name,
        )
        ok = bool(report["cleanupVerified"])

    _write_report(args.output, report)
    print(json.dumps(report))
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
