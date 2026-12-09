# Task 09 Sprint 0.5 (`DEC-WF-04`) — Final Consolidated Handoff Report

Date: 2026-12-09 | **Proposed Verdict:** **`READY_FOR_TECH_LEAD_REVIEW`** | **All Technical & Release Gates:** **`HOLD`** | **Learning Runtime Authorization:** **`false`** | **Candidate Default:** **`OFF`** | **Merge / Deploy / Publish:** **`HOLD / DISABLED`**

- **Branch:** `agent/sprint-0-5-design-acceptance`
- **Baseline SHA:** `f965c1f2139c9298eb11455a009d955a4b49897d` (from `feature/task09-r5-mvp-harness`)
- **DEC-WF-04 Start HEAD:** `e421a2ad141c1a958405d62b5aafd699b89f560a`
- **Sprint 0.5 Reviewed Base SHA (Round 1):** `42adc2e2cc1da910ed808150364d7179fcdd47d8` (`S05-TL-01`..`S05-TL-04`)
- **Sprint 0.5R Round 1 Reviewed Base SHA:** `a2f7361aa8dfd4f5ec10a74999c35dd809a6e22a` (`S05-TL-05`..`S05-TL-08`)
- **Sprint 0.5R Round 2 Reviewed Base SHA:** `fe51b2d9e3ed0a6e966359b6cfef0e72f18aa4b5` (`S05-TL-05`/`06` code review PASS; bounded Round 3 Operator safety/compatibility & raw SQL maxima extraction)
- **Exact-Head CI Status on Sprint 0.5R Round 3 Remediation SHA:** `NOT_RUN` (Tech Lead triggers `workflow_dispatch` on `task09-r5-consolidated-acceptance.yml` separately after review; exact-head CI is **not** claimed green here)
- **Machine-readable Sprint 0.5 Evidence Matrix:** [TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json](TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json)

## 1. Work Package Completion Matrix (WP0–WP6)

| WP | Scope | Status | Primary Deliverables | Key Verification / Blocker Note |
|---|---|---|---|---|
| `WP0` | Preflight, provenance & artifact manifest | `READY_FOR_REVIEW` (`BLOCKED_ENVIRONMENT` on local GitHub artifact ZIP download) | [TASK_09_S05_EVIDENCE_PROVENANCE.md](TASK_09_S05_EVIDENCE_PROVENANCE.md), [TASK_09_S05_ARTIFACT_MANIFEST.json](TASK_09_S05_ARTIFACT_MANIFEST.json) | Git ancestry & clean tree PASS; 22 local R5 backup files hashed read-only; CI runs `48247783427`, `48248997812`, `48257228352`, `48258505250` linked; local `.zip` archival requires authenticated `gh` before 14-day expiry |
| `WP1` | R505-07 consolidated evaluator hardening & mutation tests (`S05-TL-01`, `S05-TL-03`, `S05-TL-05`, `S05-TL-06` + Round 3 raw SQL maxima) | `READY_FOR_REVIEW` (local 20/20 evaluator tests + Ruff PASS; exact-head CI `workflow_dispatch` `NOT_RUN`) | [evaluate_consolidated.py](../../scripts/r505_consolidated/evaluate_consolidated.py), [test_evaluate_consolidated.py](../../scripts/r505_consolidated/test_evaluate_consolidated.py), [TASK_09_S05_R505_EVALUATOR_REVIEW.md](TASK_09_S05_R505_EVALUATOR_REVIEW.md) | Hardened to `schemaVersion: 2`: mandatory 60/60 raw verification, raw CPU cross-verification (`S05-TL-05` code review PASS), overflow-safe numeric checks (`S05-TL-06` code review PASS), raw `maxSqlExecutions`/`maxSqlSelects` extraction & reconciliation from existing `cell.json`, defensive malformed-input handling, 20/20 unit+mutation+regression tests PASS. Workflow file untouched per scope |
| `WP2` | R5.06 Operator acceptance matrix & consolidated runbook (`S05-TL-02`, `S05-TL-07`, `S05-TL-08` + Round 3 ID/label cleanup, BOM/TCP, repo-root) | `READY_FOR_REVIEW` (`BLOCKED_ENVIRONMENT` / `BLOCKED_RIGHTS` / Step B `BLOCKED / NOT_READY`) | [TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md](TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md), [operator_session_guard.py](../../scripts/r505_consolidated/operator_session_guard.py), [test_operator_session_guard.py](../../scripts/r505_consolidated/test_operator_session_guard.py), [verify_disposable_media_negatives.py](../../scripts/r505_consolidated/verify_disposable_media_negatives.py), [test_disposable_media_negatives.py](../../scripts/r505_consolidated/test_disposable_media_negatives.py) | Step B (`OP-06`) scoped to the 3 genuinely missing items (`PG CPU`, `isolated JVM VmHWM`, `PG post-recovery peak`); `maxSqlExecutions`/`maxSqlSelects` extracted from archived raw `cell.json`. Step A & standalone Step C enforce exact resolved repo root + branch + SHA + `--untracked-files=all`; Step C uses exact 64-hex container ID + `laoban.s05.owner` label pre-delete check, Windows PowerShell 5.1 BOM-safe & tested TCP closed-port check, and `batch_runner.py` negative verifier (`23/23` guard + `2/2` media tests PASS) |
| `WP3` | Eight BE-DESIGN candidate review dossiers (`09S.01`, `09E.01`, `09G.01`, `09K.01`, `09M.01`, `09R.01`, `09S.02`, `09R.05`) (`S05-TL-04` reconciled) | `READY_FOR_REVIEW` / `BLOCKED_REVIEW` | [TASK_09_S05_BE_DESIGN_REVIEW_PACKAGE.md](TASK_09_S05_BE_DESIGN_REVIEW_PACKAGE.md) | All 8 IDs traced to SRS/SDD/Backlog in exact dependency order; exact `V10__vocabulary_revision_details.sql` verified; **13** synthetic host verification probes reconciled and listed 1-to-1 with WP3 §9 and Evidence Matrix; zero tasks marked `APPROVED` or `READY_TO_CODE` |
| `WP4` | QA09-01..12 disposition & closure criteria | `READY_FOR_REVIEW` (`0/12` closed) | [TASK_09_S05_QA09_DISPOSITION_MATRIX.md](TASK_09_S05_QA09_DISPOSITION_MATRIX.md), [TASK_09_S05_QA09_DISPOSITION_MATRIX.json](TASK_09_S05_QA09_DISPOSITION_MATRIX.json) | All 12 findings preserved (`5 RESEARCH_PASS`, `7 PARTIAL`, `0 CLOSED`), with exact evidence refs, remaining gaps, owners/approvers, verification methods, and explicit closure criteria |
| `WP5` | Gate Phase Mapping & Sprint 1 DoR Proposal | `READY_FOR_REVIEW` (`PROPOSED_NOT_APPROVED`) | [TASK_09_S05_GATE_PHASE_MAPPING_PROPOSAL.md](TASK_09_S05_GATE_PHASE_MAPPING_PROPOSAL.md), [TASK_09_S05_DOR_MATRIX.json](TASK_09_S05_DOR_MATRIX.json) | Classifies all 13 gates across 5 phases to resolve circular dependencies without waiving any release gate; DoR for `09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`; 86-task DAG verified acyclic in automated tests; zero gate status modifications |
| `WP6` | Final handoff, evidence matrix & full automated verification | `READY_FOR_TECH_LEAD_REVIEW` | [TASK_09_SPRINT_0_5_FINAL_HANDOFF.md](TASK_09_SPRINT_0_5_FINAL_HANDOFF.md), [TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json](TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json), [test_s0_matrices.py](../../scripts/r505_consolidated/test_s0_matrices.py) | 113 Python tests (49 consolidated + 64 R4/R5/acceptance/offline) + 6 Java `MvpBenchmarkPlanTest` + Ruff (7 files) verified locally; Decision/Blocker/Inventory registers untouched |

## 1A. Sprint 0.5R Tech Lead Remediation Summary (`S05-TL-01`..`S05-TL-08`)

| Finding | Severity | Remediation Implemented (Round 1 from `42adc2e` + Round 2 from `a2f7361`) | Verification Proof |
|---|---|---|---|
| `S05-TL-01` | `HIGH` | Made `--raw-root` mandatory in CLI `main()` and required `raw_verified == True` AND `raw_cells_verified == 60` inside `evidenceComplete`. Omitted `raw_root=None` records an explicit non-gating problem and always returns `HOLD`. Updated `test_both_eligible_prefers_simpler_control` to supply full 60-cell raw evidence. | `test_omitted_raw_root_is_non_gating_and_returns_hold`, `test_partial_raw_evidence_fails_closed_hold`, `test_both_eligible_prefers_simpler_control` |
| `S05-TL-02` | `HIGH` | Removed all placeholder/comment-only commands from `TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md`. Explicitly marked Step B (`OP-06`) **`BLOCKED / NOT_READY`** with verified root-cause gaps in `CatalogPerformanceBenchmark.java` / `scripts/r505/run_paired.sh`. Replaced Step C (`OP-07`) with executable PG17 restore timing and `verify_disposable_media_negatives.py` invoking the actual `scripts/acceptance/batch_runner.py` verifier (`verify_object` + `plain_path`). | `test_disposable_media_negatives.py` (`2/2 PASS` on Windows proving `WINDOWS_NTFS_JUNCTION -> REPARSE_POINT`, `MEDIA_HASH`, and missing-file rejection via actual `batch_runner.py`) |
| `S05-TL-03` | `MEDIUM` | Hardened validation, summarization, failing-cell collection, attempt counting, and Markdown rendering with type-safe extraction helpers so null/non-dict groups, missing group fields, missing/malformed `pg`/`es` sections, and missing display fields always emit structured `HOLD` + clean Markdown (CLI exit `1`). | `test_mutation_null_and_non_dict_group_returns_structured_hold`, `test_mutation_missing_required_group_fields_returns_structured_hold`, `test_mutation_missing_or_malformed_pg_es_section_returns_structured_hold`, `test_mutation_missing_resource_display_fields_returns_structured_hold` |
| `S05-TL-04` | `LOW` | Reconciled synthetic host probe count to **13** across `TASK_09_S05_BE_DESIGN_REVIEW_PACKAGE.md` §9, this report (§1B below), and `TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json`, enforced by `test_s0_matrices.py`. | `test_sprint_0_5_registers_preserve_hold_gates_and_all_12_qa09` |
| `S05-TL-05` | `MEDIUM` | Added raw CPU cross-verification in `verify_raw_cell_and_resources` and `validate_and_recompute_resource_row`: compares `cell.json:processCpuSeconds` vs `appCpuMeasuredSeconds` (`<= 1e-6` s) and `es-cpu.stat` (`usage_usec`/`nr_throttled`/`throttled_usec`) vs `esCpuLifetimeSeconds`/`esCpuThrottledPeriods`/`esCpuThrottledSeconds`. Missing/malformed `es-cpu.stat` or any mismatch returns structured `HOLD` + CLI exit `1`. PG CPU stays `BLOCKED / NOT_READY`. | `test_mutation_cpu_diagnostics_cross_verified_against_raw_evidence` (9 raw/summary tamper cases + CLI exit `1`) |
| `S05-TL-06` | `MEDIUM` | Hardened `safe_int`, `safe_float`, `is_finite_number`, `safe_ratio`, `safe_percent`, `compute_p95_ms`, and `recompute_group_passed` with explicit `2^63 - 1` bounds and `OverflowError` guards; rejected `10**400`, `NaN`, `+Inf`, `-Inf`, and `bool` across P95, CPU, PG/ES `peakBytes`, and memory limits without tracebacks. | `test_mutation_numeric_overflow_nan_inf_and_bool_fail_closed` (10 cases + direct helper assertions + CLI exit `1`) |
| `S05-TL-07` | `HIGH` | Added `operator_session_guard.py preflight-git` invoked by both Step A and standalone Step C: requires configurable approved branch + 40-hex Main SHA (never hardcoded unapproved SHA) and QA SHA `6fe66c0ec04123bcaac7150333556d2370b56348`, zero-exit git calls, non-empty SHA, and clean `git status --porcelain` on both repos. | `OperatorPreflightGitTest` (`7/7 PASS`: valid + wrong branch, wrong SHA, dirty main, dirty QA, git error, empty SHA) |
| `S05-TL-08` | `MEDIUM` | Added `operator_session_guard.py verify-restore-fingerprint` (validating all 3 fields, exact 32 unique V20 tables, zero missing/extra/duplicate tables, explicitly declaring `TABLE_SET_AND_ROW_COUNT_PARITY_ONLY` and `contentHashParityVerified: false`) and `verify-container-cleanup` (`docker rm -f` exit code + `docker inspect` non-zero + `docker ps -a` absence check failing the session if cleanup fails or container remains). | `RestoreFingerprintAndCleanupTest` (`10/10 PASS` + real `original-v20-fingerprint.txt` 32/32 parse PASS) |

## 1B. Reconciled Synthetic Host Verification Probes (13 Probes)

Matches `TASK_09_S05_BE_DESIGN_REVIEW_PACKAGE.md` §9 and `TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json` 1-to-1:
1. `python docs/spikes/09S.02/final-freeze/verify.py` (`PACKET_INTEGRITY_PASS`, 19 ops / 80 schemas)
2. `node docs/spikes/09S.02/cf03/verify.mjs` (`PASS`: raw=15, closure=23, pinyin=30, inventory=407)
3. `node docs/spikes/09R.05/cf05/verify.mjs` (`PASS_RESEARCH`: 101/101)
4. `node docs/spikes/09R.05/r2/verify.mjs` (`PASS`: 30/30)
5. `python -m unittest discover -s docs/spikes/09R.01/cf07 -p 'test_*.py' -v` (`4/4 PASS`)
6. `node docs/spikes/09R.01/cf07/test_framing.mjs` (`PASS`: 5/5)
7. `node docs/spikes/09S.02/r1/verify.mjs <tmp>/r1` (`PASS`: 27/27, 6 digest vectors)
8. `node docs/spikes/09R.01/r3/verify.mjs <tmp>/r3-backup.bin` (`PASS`: 19/19, 1,000 events)
9. `python docs/spikes/09R.01/r3/restore_probe.py <tmp>/r3-backup.bin` (`PASS`: 3/3, 1,000 events)
10. `python docs/spikes/09R.01/r3/fallback_probe.py` (`PASS`: 20 workers, 2 admitted, 18 busy)
11. `node docs/spikes/09S.02/check-candidate.mjs` (`PASS`: 29/29)
12. `python docs/spikes/09R.01/resource_spike.py` (`PASS`: 504/10k/50k)
13. `node docs/spikes/09M.01/reference-model.mjs` (`PASS`: independent FSRS-6 numerical vectors)

## 2. Scope Compliance & Safety Verification

- **Changed paths**: Strictly limited to `scripts/r505_consolidated/` and `docs/sprint/TASK_09_S05_*` / `TASK_09_SPRINT_0_5_*`.
- **Untouched protected areas**: Zero modifications to `backend/`, `mobile/`, `admin-web/`, `data-pipeline/`, `deploy/`, `contracts/`, `.github/workflows/`, `V1–V30` migrations, `TASK_09_FINAL_DECISION_REGISTER.json`, `TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json`, `TASK_09A_05–08`, or PR #23.
- **No unauthorized actions**: Zero real DB writes, zero publication of draft `ace1789d-a392-41fe-92c2-390f039325a9`, zero `PENDING -> CLEARED` rights changes, zero private corpus/media/secret uploads, zero benchmark reruns, zero merges to `develop`/`main`.

## 3. Defects Found & Fixed During Sprint 0.5 + Rollback Plan

1. **Defect fixed in WP1 (`scripts/r505_consolidated/evaluate_consolidated.py`)**:
   - *Gap 1*: S0 `v1` evaluator trusted upstream `passed`, `policies`, and `eligiblePolicies` flags and did not recompute per-group P95/503/unexpected/resource/OOM checks from raw `samples` and cgroup/log files. **Fixed** in `v2` (`validate_and_recompute_perf_row`, `validate_and_recompute_resource_row`, `verify_raw_cell_and_resources`, top-level anti-forgery verification) and proven by 11 adversarial mutation tests.
   - *Gap 2*: Caught during mutation testing (`test_mutation_tampered_request_count_and_missing_group_fail_closed`): deleting a group from a malformed verdict caused `summarize_regime` to raise `KeyError` instead of returning a structured fail-closed `HOLD` JSON with `problems`. **Fixed** by guarding missing groups in `summarize_regime` and counting them as failed cells.
2. **Pre-existing tooling findings recorded (NOT modified outside scope)**:
   - `.github/workflows/task09-r5-consolidated-acceptance.yml` triggers on `push` only for `feature/task09-r5-mvp-harness` (plus `workflow_dispatch`), so pushing to `agent/sprint-0-5-design-acceptance` does not auto-run it; requires Tech Lead `workflow_dispatch` or trigger approval.
   - `docs/spikes/09S.01/d1-fence/writer_inventory.py` asserts exact PR #15 pin `5f6b862`; requires explicit repin during branch reconciliation (`QA09-07`/`QA09-08`).
   - 7 pre-existing Python files in `scripts/r505/`, `scripts/r505_fault/`, `scripts/r505_resources/` fail repo-wide `ruff format --check` (kept untouched to preserve immutable `d233918`/`43354ed` lineage).
   - Local Python lacks `openapi_spec_validator` (`docs/spikes/09S.02/d1-final/verify.py` skipped locally; historical CI validated 19 ops / 80 schemas / 29 negatives on `72e0a3e`).
3. **Rollback**: Zero runtime/schema/config impact. Reverting Sprint 0.5 commits on `agent/sprint-0-5-design-acceptance` restores exact baseline `e421a2a` cleanly.

## 4. Residual Risks & Required Decisions by Role

| Role | Decisions / Sign-Offs Required | Blocking Target |
|---|---|---|
| **Tech Lead** | (1) Trigger `workflow_dispatch` on `task09-r5-consolidated-acceptance.yml` for `agent/sprint-0-5-design-acceptance` (or approve adding branch trigger) to run hardened `v2` evaluator against live CI artifacts; (2) Review & sign off `09S.01`, `09S.02`, `09E.01`, `09M.01`, `09R.01`, `QA09-06/07` (canonical digest, writer lock graph, duty policy); (3) Approve Gate Phase Mapping (`ENTRY_GATE` vs `RELEASE_GATE`) and branch reconciliation plan (`PR15`/`PR16`/`PR23`/`R5`) | `D0`, `D1`, `G-INTEGRATION`, S1 entry |
| **Security Reviewer** | Review & sign off `09R.05`, `QA09-01` (3-day pilot cap), `QA09-11` (`DEC09-12` backup format/KDF/key lifecycle), `QA09-12` (`5m` enrollment / `60s` time TTLs, key custody/rotation/attestation), and `QA09-07` scoped duty policy + DB least privilege | `D0`, `D1`, `G-SECURITY`, `G-RECOVERY` |
| **Content / Linguistic Reviewer & Data/Legal Owner** | Review & attest `09E.01`, `09G.01`, `09K.01`, `QA09-10` (407 syllable inventory, 14 attached Erhua, 21 VI non-NFC, collision sets, sense/option rules) and clear legal redistribution rights for `hanzii-hsk1` text, 504 audio, and 300 strokes (`OP-03`) | `G-CORE`, `G-QUIZ`, `G-STROKE`, `G-MEDIA`, `R5.02–R5.04` |
| **Operator / DevOps** | Execute the executable steps of `TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md` §3 (Steps A, C, D): `acceptance.ps1`, timed disposable PG17 restore + `verify_disposable_media_negatives.py` (actual `batch_runner.py` verifier against 1-byte tamper, missing file, and Windows NTFS junction), and authenticated CI artifact archive before 14-day expiry. Step B (`OP-06`: `PG CPU` / `isolated JVM VmHWM` / `PG recovery peak` / `max SQL`) remains **`BLOCKED / NOT_READY`** pending Tech Lead approval of bounded harness instrumentation | `OP-06`, `OP-07`, `OP-08`, `R5.06`, `G-RECOVERY`, `G-RESOURCE` |
| **Independent QA** | Independently verify archived R505 artifacts (`16262665740` + new S0.5 `workflow_dispatch` artifact), replay operator evidence, verify reconciled exact-head combined CI, and sign off `R5.06` & `G-INTEGRATION` | `R5.06`, `G-INTEGRATION`, all 12 QA09 findings |
| **Product Owner** | (1) Accept `Control` synthetic MVP recommendation (`Candidate` OFF, `50K` HOLD); (2) Co-approve Gate Phase Mapping (`PROPOSED_NOT_APPROVED`) and team duty separation policy; (3) Decide explicit phase opening ONLY after entry gates are signed by authorized reviewers | `D0`, `G-INTEGRATION`, S1 authorization |

## 5. Post-Sprint 0.5 State (Strictly Unchanged)
- Gate Register (`D0`, `D1`, `G-INTEGRATION`, `G-CORE`, `G-QUIZ`, `G-MEM`, `G-SECURITY`, `G-RECOVERY`, `G-RESOURCE`, `G-STROKE`, `G-MEDIA`, `G-ASSESS`, `G-SCOPE`): **ALL `HOLD`**
- Learning Runtime Authorization: **`false`**
- Candidate Policy Default: **`OFF`**
- Merge / Deploy / Production: **`HOLD / DISABLED`**
- Sprint 1 (`09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`): **`BLOCKED`**
