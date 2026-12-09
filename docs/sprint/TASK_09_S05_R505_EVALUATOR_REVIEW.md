# Task 09 Sprint 0.5 (WP1) — R505-07 Consolidated Evaluator Hardening & Mutation Review

Date: 2026-12-09 | **Branch:** `agent/sprint-0-5-design-acceptance` | **Code Scope:** `scripts/r505_consolidated/` only (zero changes outside permitted evaluator/test scope)

## 1. Hardening Summary

In Sprint 0 (`schemaVersion: 1`), `scripts/r505_consolidated/evaluate_consolidated.py` verified matrix completeness, paired schedules, unique IDs, and budget metadata, **but relied on upstream report flags** (`entry["passed"]`, `row["passed"]`, `verdict["policies"]`, `resource["eligiblePolicies"]`) and did **not** independently recompute per-group P95 latencies, controlled 503 counts, unexpected responses, or raw cgroup/OOM files directly from raw `samples` and container artifacts.

In Sprint 0.5 WP1 (`schemaVersion: 2`), `evaluate_consolidated.py` was hardened to fail closed against every class of forged or inconsistent upstream report:
- **Zero blind trust in upstream flags**: Every group `passed`, cell `passed`, resource `pg.passed`/`es.passed`/cell `passed`, and top-level `policies`/`resourcePolicies`/`performancePolicies`/`eligiblePolicies`/`verdict`/`combinedVerdict` is independently recomputed; any contradiction with upstream flags is recorded as a `forged/inconsistent` problem and forces `consolidatedVerdict = HOLD`.
- **Full raw recomputation when `--raw-root` is supplied**: Reads every raw `cell.json` (`1,200` samples, wave composition 30/20/20/15/15, unique `(wave, slot)` identities, `nanos` latencies, route counters, recovery probe) and raw resource files (`es-memory.peak`, `es-memory.max`, `es-memory.events`, `es-oom-killed.txt`, `es-cpu.max`, `exit-code.txt`, `process-time.txt`, `es-identity.json`, `es-container-id.txt`, `maven.log`, `elasticsearch.log`), independently recomputing P95 (all attempts & successful attempts), controlled 503 rates, unexpected errors, memory caps (`peak * 5 <= limit * 4`), and OOM log/exit-137 detection, failing closed on any divergence from summary verdicts.
- **Unchanged PO-approved thresholds**: Healthy/recovery cold `<=500ms`, fault cold `<=1000ms`, warm `<=200ms`, detail `<=150ms`, `>=100` attempts/group, healthy/recovery/protected `0%` 503, fault cold `<=10%` aggregate AND per segment, PG/ES `<=80%` of `2 GiB`, JVM max heap `768 MiB`, recovery probe `<=45s`, `0` timeouts, `0` OOM. Zero benchmark requests were re-run.

## 2. Before / After Tamper-Detection Matrix

| Adversarial / Tamper Scenario | S0 Evaluator (`v1`) | S0.5 Hardened Evaluator (`v2`) | Proving Mutation Test (`test_evaluate_consolidated.py`) |
|---|---|---|---|
| Attempt P95 or Success P95 exceeds budget while upstream `passed=True` | Missed (trusted `entry["passed"]`) | **Detected & HOLD** (`forged/inconsistent passed flag`) | `test_mutation_forged_group_p95_attempt_and_success_detected` |
| Group attempts `< 100` or deviates from exact 30/20/20/15/15 wave plan | Partial (`<100` checked; exact plan distribution unchecked) | **Detected & HOLD** (`attempts != expected`) | `test_mutation_tampered_request_count_and_missing_group_fail_closed` |
| Missing group inside a cell | Detected | **Detected & HOLD** (`missing required group`) | `test_mutation_tampered_request_count_and_missing_group_fail_closed` |
| Non-zero 503 on Healthy or protected `warm`/`detail` flagged `passed=True` | Missed (trusted `entry["passed"]`) | **Detected & HOLD** (`recompute_group_passed` forces `False`, flags forgery) | `test_mutation_forged_503_on_healthy_protected_and_segment_fail_closed` |
| Cold segment `>10%` 503 while aggregate cold `<=10%` flagged `passed=True` | Missed (trusted `entry["passed"]`) | **Detected & HOLD** (exact integer `controlled * 10 <= attempts` per segment) | `test_mutation_forged_503_on_healthy_protected_and_segment_fail_closed` |
| Unexpected HTTP/parity error flagged `passed=True` | Missed (trusted `entry["passed"]`) | **Detected & HOLD** (`unexpected == 0` enforced + sum check) | `test_mutation_unexpected_error_and_forged_top_level_policy_flag` |
| Top-level `policies`/`eligiblePolicies`/`verdict` forged `True`/`PASS` despite failed cell | Missed if cell `passed` forged or top-level diverged | **Detected & HOLD** (every top-level dict/verdict recomputed & compared) | `test_mutation_unexpected_error_and_forged_top_level_policy_flag` |
| Duplicate cell or missing cell | Detected | **Detected & HOLD** | `test_mutation_duplicate_cell_and_missing_cell_fail_closed` |
| Wrong SHA, wrong `healthySha`, wrong `sourceRunId`, or reused/mismatched `releaseId` | Detected | **Detected & HOLD** (plus UUID/64-hex container validation) | `test_mutation_wrong_sha_run_id_and_release_id_mismatch` |
| Resource peak `80% + 1 byte` flagged `passed=True` | Detected via `pg`/`es` pass check | **Detected & HOLD** (`peak * 5 <= limit * 4` + cell pass recomputation) | `test_mutation_resource_over_80pct_and_oom_with_forged_pass` |
| Cgroup `oom=1` / `dockerOomKilled=True` / exit `137` flagged `passed=True` | Partial (did not cross-check `oomObserved` against `memoryEvents` or exit `137`) | **Detected & HOLD** (recomputes `oomObserved`, `dockerOomKilled`, exit `137`/`9`) | `test_mutation_resource_over_80pct_and_oom_with_forged_pass` |
| Unpaired raw schedule between `control` and `candidate` | Detected | **Detected & HOLD** | `test_mutation_raw_unpaired_schedule_tampered_sample_and_raw_oom_log` |
| Raw `samples` latency tampered while summary verdict claims low P95 | Missed (only checked sample count) | **Detected & HOLD** (recomputes raw P95 & counts from `samples` and compares `<= 1e-6` ms) | `test_mutation_raw_unpaired_schedule_tampered_sample_and_raw_oom_log` |
| Hidden `OutOfMemoryError` in raw `maven.log` / `elasticsearch.log` | Missed (did not read raw logs) | **Detected & HOLD** (scans raw `maven.log` & `elasticsearch.log` with `OOM_LOG_PATTERN`) | `test_mutation_raw_unpaired_schedule_tampered_sample_and_raw_oom_log` |

## 3. Exact-Head CI Trigger Scope Note (For Tech Lead)

- `.github/workflows/task09-r5-consolidated-acceptance.yml` currently listens on `push` only for `branches: [feature/task09-r5-mvp-harness]` plus `workflow_dispatch`.
- Per WP1 scope constraint (`chỉ scripts/r505_consolidated/ và test/evidence docs liên quan. Nếu cần sửa ngoài phạm vi này, dừng và trình Tech Lead`), this workflow file was **NOT** modified in Sprint 0.5.
- **Action for Tech Lead**: Trigger `Task 09 R5 consolidated synthetic MVP verdict` via `workflow_dispatch` on branch `agent/sprint-0-5-design-acceptance` (exact final SHA) — or approve adding `agent/sprint-0-5-design-acceptance` to the workflow trigger — so the hardened `v2` evaluator executes against all 60 immutable raw artifacts of run `48247783427` and resource run `48248997812` on GitHub Actions. All CLI arguments and artifact paths are 100% backward-compatible with the existing workflow.
