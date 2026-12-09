"""Unit tests for operator Git preflight, V20 restore verification, and container cleanup."""

from __future__ import annotations

import hashlib
import unittest
from pathlib import Path

from operator_session_guard import (
    EMPTY_SHA256,
    EXPECTED_QA_SHA,
    EXPECTED_V20_TABLES,
    CommandResult,
    verify_container_cleanup,
    verify_git_provenance,
    verify_restore_tables,
)

MAIN_SHA = "a2f7361aa8dfd4f5ec10a74999c35dd809a6e22a"
MAIN_BRANCH = "agent/sprint-0-5-design-acceptance"
MAIN_REPO = Path("/fake/main-repo")
QA_REPO = Path("/fake/qa-repo")


def make_git_runner(
    *,
    main_branch: str = MAIN_BRANCH,
    main_sha: str = MAIN_SHA,
    main_status: str = "",
    qa_sha: str = EXPECTED_QA_SHA,
    qa_status: str = "",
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
            return CommandResult(0, f"{repo}\n", "")
        if cmd == "branch --show-current":
            return CommandResult(0, f"{main_branch}\n", "")
        if cmd == "rev-parse HEAD":
            sha = main_sha if is_main else qa_sha
            return CommandResult(0, f"{sha}\n" if sha else "", "")
        if cmd == "status --porcelain":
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
    """S05-TL-07: Git provenance preflight tests."""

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
        self.assertTrue(report["mainRepo"]["clean"])
        self.assertTrue(report["qaRepo"]["clean"])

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

    def test_dirty_main_working_tree_fails_preflight(self) -> None:
        report = verify_git_provenance(
            MAIN_REPO,
            MAIN_BRANCH,
            MAIN_SHA,
            QA_REPO,
            EXPECTED_QA_SHA,
            runner=make_git_runner(main_status=" M docs/sprint/file.md\n"),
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
    """S05-TL-08: 32-table V20 fingerprint & disposable container cleanup tests."""

    def test_valid_32_table_restore_passes_and_declares_scope(self) -> None:
        fp_text, actual_text = build_valid_v20_fingerprint_and_actual()
        report = verify_restore_tables(fp_text, actual_text)
        self.assertTrue(report["passed"])
        self.assertEqual(report["verifiedTableCount"], 32)
        self.assertEqual(
            report["verificationScope"], "TABLE_SET_AND_ROW_COUNT_PARITY_ONLY"
        )
        self.assertFalse(report["contentHashParityVerified"])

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

    def test_container_cleanup_verified_success(self) -> None:
        def runner(argv: list[str]) -> CommandResult:
            if argv[:3] == ["docker", "rm", "-f"]:
                return CommandResult(0, "laoban-s05-restore-1\n", "")
            if argv[:2] == ["docker", "inspect"]:
                return CommandResult(1, "", "Error: No such object")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, "", "")
            return CommandResult(1, "", "unexpected")

        report = verify_container_cleanup("laoban-s05-restore-1", runner=runner)
        self.assertTrue(report["cleanupVerified"])
        self.assertTrue(report["containerRemoved"])
        self.assertEqual(report["errors"], [])

    def test_container_cleanup_rm_failure_detected(self) -> None:
        def runner(argv: list[str]) -> CommandResult:
            if argv[:3] == ["docker", "rm", "-f"]:
                return CommandResult(1, "", "permission denied")
            if argv[:2] == ["docker", "inspect"]:
                return CommandResult(1, "", "No such object")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, "", "")
            return CommandResult(1, "", "unexpected")

        report = verify_container_cleanup("laoban-s05-restore-1", runner=runner)
        self.assertFalse(report["cleanupVerified"])
        self.assertTrue(any("docker rm -f" in e for e in report["errors"]))

    def test_container_still_exists_after_cleanup_detected(self) -> None:
        def runner(argv: list[str]) -> CommandResult:
            if argv[:3] == ["docker", "rm", "-f"]:
                return CommandResult(0, "laoban-s05-restore-1\n", "")
            if argv[:2] == ["docker", "inspect"]:
                return CommandResult(0, '[{"Id":"still-here"}]', "")
            if argv[:3] == ["docker", "ps", "-a"]:
                return CommandResult(0, "laoban-s05-restore-1\n", "")
            return CommandResult(1, "", "unexpected")

        report = verify_container_cleanup("laoban-s05-restore-1", runner=runner)
        self.assertFalse(report["cleanupVerified"])
        self.assertFalse(report["containerRemoved"])
        self.assertTrue(
            any("still exists after docker rm -f" in e for e in report["errors"])
        )


if __name__ == "__main__":
    unittest.main()
