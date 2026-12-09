"""Unit tests for operator Git preflight, V20 restore verification, and container cleanup."""

from __future__ import annotations

import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from operator_session_guard import (
    EMPTY_SHA256,
    EXPECTED_QA_SHA,
    EXPECTED_V20_TABLES,
    OWNER_LABEL_KEY,
    CommandResult,
    main as guard_main,
    verify_container_cleanup,
    verify_git_provenance,
    verify_restore_tables,
)

MAIN_SHA = "fe51b2d9e3ed0a6e966359b6cfef0e72f18aa4b5"
MAIN_BRANCH = "agent/sprint-0-5-design-acceptance"
MAIN_REPO = Path("/fake/main-repo")
QA_REPO = Path("/fake/qa-repo")
VALID_CID = "a" * 64
OWNER_LABEL = "laoban-s05-restore-20261209-171500"
CONTAINER_NAME = "laoban-s05-restore-20261209-171500"


def make_git_runner(
    *,
    main_branch: str = MAIN_BRANCH,
    main_sha: str = MAIN_SHA,
    main_status: str = "",
    main_toplevel: Path | None = None,
    qa_sha: str = EXPECTED_QA_SHA,
    qa_status: str = "",
    qa_toplevel: Path | None = None,
    fail_cmd: tuple[str, str] | None = None,
):
    def runner(argv: list[str]) -> CommandResult:
        repo = argv[2]
        is_main = repo == str(MAIN_REPO)
        cmd = " ".join(argv[3:])
        if fail_cmd is not None:
            target_label, target_cmd = fail_cmd
            if (
                (target_label == "main" and is_main)
                or (target_label == "qa" and not is_main)
            ) and cmd == target_cmd:
                return CommandResult(128, "", "fatal: simulated git error")
        if cmd == "rev-parse --is-inside-work-tree":
            return CommandResult(0, "true\n", "")
        if cmd == "rev-parse --show-toplevel":
            root = (
                (main_toplevel or MAIN_REPO).resolve()
                if is_main
                else (qa_toplevel or QA_REPO).resolve()
            )
            return CommandResult(0, f"{root}\n", "")
        if cmd == "branch --show-current":
            return CommandResult(0, f"{main_branch}\n", "")
        if cmd == "rev-parse HEAD":
            sha = main_sha if is_main else qa_sha
            return CommandResult(0, f"{sha}\n" if sha else "", "")
        if cmd == "status --porcelain=v1 --untracked-files=all":
            status = main_status if is_main else qa_status
            return CommandResult(0, status, "")
        return CommandResult(1, "", f"unexpected command: {argv}")

    return runner


def build_valid_v20_fingerprint_and_actual() -> tuple[str, str]:
    fp_lines: list[str] = []
    actual_lines: list[str] = []
    for idx, table in enumerate(sorted(EXPECTED_V20_TABLES)):
        count = 0 if idx % 7 == 0 else idx + 1
        digest = (
            EMPTY_SHA256
            if count == 0
            else hashlib.sha256(f"{table}:{count}".encode()).hexdigest()
        )
        fp_lines.append(f"{table}|{count}|{digest}")
        actual_lines.append(f"{table}|{count}")
    return "\n".join(fp_lines) + "\n", "\n".join(actual_lines) + "\n"


class OperatorPreflightGitTest(unittest.TestCase):
    """S05-TL-07 + Round 3: Git provenance preflight tests."""

    def test_valid_main_and_qa_repos_pass(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(),
        )
        self.assertTrue(report["passed"])
        self.assertEqual(report["errors"], [])
        self.assertTrue(report["mainRepo"]["repoRootMatched"])
        self.assertTrue(report["qaRepo"]["repoRootMatched"])
        self.assertTrue(report["mainRepo"]["clean"])
        self.assertTrue(report["qaRepo"]["clean"])

    def test_repo_root_mismatch_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_toplevel=Path("/fake/other-parent-repo")),
        )
        self.assertFalse(report["passed"])
        self.assertFalse(report["mainRepo"]["repoRootMatched"])
        self.assertTrue(any("repository root mismatch" in e for e in report["errors"]))

    def test_wrong_branch_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_branch="develop"),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(any("branch mismatch" in e for e in report["errors"]))

    def test_wrong_sha_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_sha="b" * 40),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(any("SHA mismatch" in e for e in report["errors"]))

    def test_dirty_main_working_tree_including_untracked_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_status="?? data-pipeline/review_strokes.py\n"),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(
            any("mainRepo: working tree is dirty" in e for e in report["errors"])
        )

    def test_dirty_qa_working_tree_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(qa_status="?? stray.tmp\n"),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(
            any("qaRepo: working tree is dirty" in e for e in report["errors"])
        )

    def test_git_command_failure_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(fail_cmd=("main", "rev-parse HEAD")),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(any("rev-parse HEAD failed" in e for e in report["errors"]))

    def test_empty_sha_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_sha=""),
        )
        self.assertFalse(report["passed"])
        self.assertTrue(any("returned empty SHA" in e for e in report["errors"]))


class RestoreFingerprintAndCleanupTest(unittest.TestCase):
    """S05-TL-08 + Round 3: BOM-safe V20 fingerprint & ID/label-owned cleanup tests."""

    def test_valid_32_table_restore_passes_and_declares_scope(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        report = verify_restore_tables(fp_text, actual_text)
        self.assertTrue(report["passed"])
        self.assertEqual(report["verifiedTableCount"], 32)
        self.assertEqual(
            report["verificationScope"], "TABLE_SET_AND_ROW_COUNT_PARITY_ONLY"
        )
        self.assertFalse(report["contentHashParityVerified"])

    def test_utf8_bom_and_bom_free_inputs_both_pass_cli_and_parser(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        # Direct parser with BOM on both inputs.
        report = verify_restore_tables("\ufeff" + fp_text, "\ufeff" + actual_text)
        self.assertTrue(report["passed"])
        self.assertEqual(report["verifiedTableCount"], 32)

        # CLI with Windows PowerShell 5.1 UTF-8-BOM files AND BOM-free UTF-8 files.
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            for label, encoding in (("bom", "utf-8-sig"), ("nobom", "utf-8")):
                fp_file = tmp_dir / f"fp-{label}.txt"
                actual_file = tmp_dir / f"actual-{label}.txt"
                out_file = tmp_dir / f"out-{label}.json"
                fp_file.write_text(fp_text, encoding=encoding)
                actual_file.write_text(actual_text, encoding=encoding)
                rc = guard_main(
                    [
                        "verify-restore-fingerprint",
                        "--fingerprint",
                        str(fp_file),
                        "--actual-counts",
                        str(actual_file),
                        "--output",
                        str(out_file),
                    ]
                )
                self.assertEqual(rc, 0)
                payload = json.loads(out_file.read_text(encoding="utf-8"))
                self.assertTrue(payload["passed"])
                self.assertEqual(payload["verifiedTableCount"], 32)

    def test_fingerprint_missing_line_and_count_not_32_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        truncated_fp = "\n".join(fp_text.splitlines()[:-1]) + "\n"
        report = verify_restore_tables(truncated_fp, actual_text)
        self.assertFalse(report["passed"])
        self.assertTrue(
            any("fingerprint table count mismatch" in e for e in report["errors"])
        )
        self.assertTrue(
            any(
                "fingerprint missing expected V20 tables" in e for e in report["errors"]
            )
        )

    def test_fingerprint_duplicate_table_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        lines = fp_text.splitlines()
        dup_fp = "\n".join(lines[:-1] + [lines[0]]) + "\n"
        report = verify_restore_tables(dup_fp, actual_text)
        self.assertFalse(report["passed"])
        self.assertTrue(any("duplicate table" in e for e in report["errors"]))

    def test_fingerprint_malformed_format_and_bad_digest_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        lines = fp_text.splitlines()
        bad_fields = lines.copy()
        bad_fields[0] = "public.catalog_releases|4"
        report1 = verify_restore_tables("\n".join(bad_fields) + "\n", actual_text)
        self.assertFalse(report1["passed"])
        self.assertTrue(
            any("expected 3 pipe-separated fields" in e for e in report1["errors"])
        )

        bad_digest = lines.copy()
        bad_digest[1] = "public.character_revision_media|303|not-a-sha256"
        report2 = verify_restore_tables("\n".join(bad_digest) + "\n", actual_text)
        self.assertFalse(report2["passed"])
        self.assertTrue(
            any("not a 64-hex SHA-256 digest" in e for e in report2["errors"])
        )

    def test_fingerprint_unexpected_table_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        extra_line = f"public.rogue_table|1|{'a' * 64}"
        report = verify_restore_tables(fp_text + extra_line + "\n", actual_text)
        self.assertFalse(report["passed"])
        self.assertTrue(any("unexpected table" in e for e in report["errors"]))

    def test_actual_db_missing_table_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        missing_actual = "\n".join(actual_text.splitlines()[:-1]) + "\n"
        report = verify_restore_tables(fp_text, missing_actual)
        self.assertFalse(report["passed"])
        self.assertTrue(any("actual DB missing tables" in e for e in report["errors"]))

    def test_actual_db_extra_table_fails(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        extra_actual = actual_text + "public.unexpected_extra_table|5\n"
        report = verify_restore_tables(fp_text, extra_actual)
        self.assertFalse(report["passed"])
        self.assertTrue(
            any("actual DB has unexpected extra tables" in e for e in report["errors"])
        )

    def test_container_cleanup_refuses_name_only_or_invalid_id(self) -> None:
        calls: list[list[str]] = []

        def runner(argv: list[str]) -> CommandResult:
            calls.append(argv)
            return CommandResult(0, "", "")

        report = verify_container_cleanup(
            CONTAINER_NAME, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["rmAttempted"])
        self.assertEqual(calls, [])
        self.assertTrue(any("64-hex Docker ID" in e for e in report["errors"]))

    def test_container_cleanup_refuses_wrong_or_missing_owner_label(self) -> None:
        calls: list[list[str]] = []

        def runner(argv: list[str]) -> CommandResult:
            calls.append(argv)
            if argv[:3] == ["docker", "inspect", "--format"]:
                return CommandResult(
                    0, f"{VALID_CID}|wrong-owner|/{CONTAINER_NAME}\n", ""
                )
            return CommandResult(0, "", "")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["ownershipVerified"])
        self.assertFalse(report["rmAttempted"])
        self.assertFalse(any(cmd[:2] == ["docker", "rm"] for cmd in calls))
        self.assertTrue(any(OWNER_LABEL_KEY in e for e in report["errors"]))

    def test_container_cleanup_refuses_id_or_name_collision(self) -> None:
        calls: list[list[str]] = []

        def runner(argv: list[str]) -> CommandResult:
            calls.append(argv)
            if argv[:3] == ["docker", "inspect", "--format"]:
                return CommandResult(
                    0, f"{VALID_CID}|{OWNER_LABEL}|/unrelated-prod-pg\n", ""
                )
            return CommandResult(0, "", "")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["rmAttempted"])
        self.assertFalse(any(cmd[:2] == ["docker", "rm"] for cmd in calls))
        self.assertTrue(any("container name mismatch" in e for e in report["errors"]))

    def test_container_cleanup_refuses_when_pre_inspect_fails(self) -> None:
        calls: list[list[str]] = []

        def runner(argv: list[str]) -> CommandResult:
            calls.append(argv)
            return CommandResult(1, "", "docker daemon unreachable")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["rmAttempted"])
        self.assertFalse(any(cmd[:2] == ["docker", "rm"] for cmd in calls))
        self.assertTrue(any("pre-delete docker inspect" in e for e in report["errors"]))

    def test_container_cleanup_verified_success_deletes_strictly_by_id(self) -> None:
        calls: list[list[str]] = []

        def runner(argv: list[str]) -> CommandResult:
            calls.append(argv)
            if argv[:3] == ["docker", "inspect", "--format"]:
                return CommandResult(
                    0, f"{VALID_CID}|{OWNER_LABEL}|/{CONTAINER_NAME}\n", ""
                )
            if argv == ["docker", "rm", "-f", VALID_CID]:
                return CommandResult(0, f"{VALID_CID}\n", "")
            if argv == ["docker", "inspect", VALID_CID]:
                return CommandResult(1, "", "Error: No such object")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, "", "")
            return CommandResult(1, "", f"unexpected: {argv}")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertTrue(report["ownershipVerified"])
        self.assertTrue(report["rmAttempted"])
        self.assertTrue(report["cleanupVerified"])
        self.assertTrue(report["containerRemoved"])
        self.assertIn(["docker", "rm", "-f", VALID_CID], calls)

    def test_container_cleanup_rm_failure_detected(self) -> None:
        def runner(argv: list[str]) -> CommandResult:
            if argv[:3] == ["docker", "inspect", "--format"]:
                return CommandResult(
                    0, f"{VALID_CID}|{OWNER_LABEL}|/{CONTAINER_NAME}\n", ""
                )
            if argv[:3] == ["docker", "rm", "-f"]:
                return CommandResult(1, "", "permission denied")
            if argv[:2] == ["docker", "inspect"]:
                return CommandResult(1, "", "No such object")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, "", "")
            return CommandResult(1, "", "unexpected")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertTrue(any("docker rm -f" in e for e in report["errors"]))

    def test_container_still_exists_after_cleanup_detected(self) -> None:
        def runner(argv: list[str]) -> CommandResult:
            if argv[:3] == ["docker", "inspect", "--format"]:
                return CommandResult(
                    0, f"{VALID_CID}|{OWNER_LABEL}|/{CONTAINER_NAME}\n", ""
                )
            if argv[:3] == ["docker", "rm", "-f"]:
                return CommandResult(0, f"{VALID_CID}\n", "")
            if argv[:2] == ["docker", "inspect"]:
                return CommandResult(0, f'[{{"Id":"{VALID_CID}"}}]', "")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, f"{VALID_CID}\n", "")
            return CommandResult(1, "", "unexpected")

        report = verify_container_cleanup(
            VALID_CID, OWNER_LABEL, CONTAINER_NAME, runner=runner
        )
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["containerRemoved"])
        self.assertTrue(
            any("still exists after docker rm -f" in e for e in report["errors"])
        )


if __name__ == "__main__":
    unittest.main()
