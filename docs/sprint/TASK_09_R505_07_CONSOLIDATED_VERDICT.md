# Task 09 R505-07 — Consolidated Synthetic MVP Performance & Policy Verdict

Date: 2026-12-09 | **SYNTHETIC MVP SCREENING PASS (Control ONLY) / REAL HSK1 BLOCKED / PRODUCTION SIZING & INDEPENDENT QA HOLD**

- Branch: `feature/task09-r5-mvp-harness`
- Immutable benchmark source SHA: `d23391839ed0618ef42db33aac54b65cdcacec60`
  - Source workflow run: [48247783427](https://github.com/WangJung14/lao-ban-learning/actions/runs/48247783427) (`run_attempt = 1`, `status = completed`, `conclusion = success`)
  - Healthy verdict artifact: `16258765228` (`r505-healthy-verdict`)
  - Fault verdict artifact: `16259375418` (`r505-fault-verdict`)
  - Raw paired full-cell artifacts: 30 paired directories (`60` full cells = `12` Healthy + `48` Fault/Recovery, `72,000` measured attempts)
- Immutable resource evaluation SHA: `43354ed5261d50e4fc177149889213efe303617c`
  - Resource workflow run: [48248997812](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812) / job [148114498263](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812/job/148114498263) (`conclusion = success`, artifact `r505-resource-verdict`)
- Independent consolidated evaluator SHA: `71f062ea4cf8ccca28a7dea316ba62cb71e4cbb4`
  - Consolidated workflow run: [48257228352](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352) (`status = completed`, `conclusion = success`, zero benchmark requests re-run)
  - Unit tests & Ruff job: [148141845954](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352/job/148141845954) (`success`)
  - Consolidated evaluation job: [148141914605](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352/job/148141914605) (`success`)
  - Machine-generated verdict & full per-group markdown artifact: `r505-consolidated-verdict` (artifact ID `16261243380`, `18,292` bytes, `expired = false`, retention 14 days) — contains `consolidated-verdict.json` and `consolidated-summary.md`

> [!IMPORTANT]
> **Evidence Transparency Note**: The automated consolidated evaluator (`scripts/r505_consolidated/evaluate_consolidated.py`) executed inside GitHub Actions job `148141914605` with authenticated access to all 30 raw paired cell artifacts plus `r505-healthy-verdict`, `r505-fault-verdict`, and `r505-resource-verdict`, verified every fail-closed invariant (exit code `0`), and uploaded the complete per-group worst-cell JSON and Markdown breakdown in artifact `16261243380`. Because this workstation has no local GitHub CLI authentication (`gh` / `GITHUB_TOKEN` absent) and GitHub restricts Actions artifact downloads and Job Summaries to signed-in sessions, individual per-group millisecond numbers inside artifact `16261243380` are **NOT** re-typed from memory or guessed here. Tech Lead / Independent QA must download artifact `16261243380` directly (command in §6) to inspect exact per-group P95 and per-segment 503 figures alongside this report.

## 1. Executive Recommendation

1. **Recommended synthetic MVP policy**: **`Control`** (all existing runtime defaults retained unchanged; no feature flag enablement).
2. **Candidate policy disposition**: Keep **`Candidate` OFF** (`SEARCH_SQL_EARLY_ADMISSION=false`, `SEARCH_SQL_PAGE_WINDOW_ENABLED=false`, `SEARCH_SQL_SINGLE_FLIGHT_ENABLED=false`, `SEARCH_SQL_FAIR_ADMISSION=false`, `SEARCH_SQL_ADAPTIVE_CACHE=false`, cold limit/wait/waiters `0`). Do **NOT** optimize Candidate further just to make its fault cells green.
3. **50K scale gate (`R4`)**: Remains **`HOLD`** independently per `DEC-R4C-01` (do not relax `scripts/r4/verify_consolidated.py`, do not add Redis, and do not perform speculative 50K tuning).
4. **Scope boundary**: This verdict covers **synthetic 504-word MVP screening only**. Benchmark container limits (`2 GiB PG`, `2 GiB ES`, `768 MiB JVM heap`, `pool 5`) are **NOT production sizing**. Real HSK1 acceptance (`R5.02–R5.04`, `R5.06`), production sizing (`R6`), independent human QA sign-off, and branch merge remain **`HOLD`**.

## 2. Fail-Closed Verification Matrix (Proven by CI Run `48257228352`)

Every check below is programmatically enforced in `scripts/r505_consolidated/evaluate_consolidated.py` and `.github/workflows/task09-r5-consolidated-acceptance.yml` (7/7 unit tests passing, Ruff clean, job `148141914605` exited `0`):

| Verification Dimension | Locked PO / R505 Criterion | Verified Outcome (Run `48257228352`) | Provenance |
|---|---|---|---|
| Lineage & runtime immutability | Ancestor of `d233918` and `43354ed`; zero diff in `backend/`, `mobile/`, `admin-web/`, `data-pipeline/`, `deploy/`, `contracts/`, `scripts/r505/`, `scripts/r505_fault/` | **PASS** | Job `148141914605` `Verify lineage` step |
| No redundant benchmark rerun | Zero requests re-executed; immutable `run_attempt == 1` checked before AND after artifact download | **PASS** | Run `48247783427` attempt 1 verified pre/post download |
| Matrix completeness | `12` Healthy + `48` Fault/Recovery = `60` full cells; `1,200` attempts/cell = `72,000` attempts (`mode=FULL_CELL`, `504/300/828`, `poolSize=5`) | **PASS** (`60/60` cells, `72,000/72,000` attempts, `evidenceComplete=true`) | `evaluate_consolidated.py` + `r505-consolidated-verdict` (`16261243380`) |
| Paired schedules & fresh state | Identical `schedule` between `control` and `candidate` on all 30 pairs; 60 distinct `releaseId`, `esClusterUuid`, `esContainerId`; 1:1 performance-to-resource `releaseId` join | **PASS** (`rawPairedSchedulesVerified=true`, `rawCellsVerified=60`) | Direct raw `cell.json` verification across all 30 pairs |
| Group sample floor & budgets | `>=100` attempts per group per cell; independent `attemptP95Ms` & `successP95Ms` <= `500ms` healthy/recovery cold, `<=1000ms` fault cold, `<=200ms` warm, `<=150ms` detail (no cross-round averaging) | **Control: PASS (30/30 cells)**; **Candidate: PASS Healthy (6/6), FAIL Fault** | `r505-healthy-verdict` (`16258765228`), `r505-fault-verdict` (`16259375418`), `16261243380` |
| Controlled 503 & protected availability | Healthy & Recovery: `0%` 503 all groups; Fault: `<=10%` cold aggregate AND every individual cold segment (`sequential`, `random`, `selective`, `missing`, `language`), `0%` protected `warm`/`detail`, `0` unexpected HTTP/parity errors | **Control: PASS (0% violation)**; **Candidate: FAIL Fault** (exact failing cells & per-segment worst rates preserved in `16261243380`) | `evaluate_fault.py` + `evaluate_consolidated.py` |
| Correctness, route & recovery proofs | Exact seed-oracle parity on every HTTP 200; Healthy/Recovery 100% ES route; Missing `missing_index` + `not_ready`; Transport/Slow `remote_or_integrity_failure` with `missing_index=0`; recovery probe `<=45s`; `0` Hikari timeouts | **Control: PASS (30/30)** | `evaluate_healthy.py`, `evaluate_fault.py`, `evaluate_consolidated.py` |
| Resource caps (`<=80%` of `2 GiB`) | Exact integer check `peak * 5 <= limit * 4` on `2 GiB` PG & ES caps, `0` cgroup OOM/oom_kill/oom_group_kill events, Docker `OOMKilled=false`, no JVM OOM log, Maven exit `0` | **Control: PASS (30/30; worst PG `7.82%`, ES `72.15%`)**; **Candidate: PASS (30/30; worst PG `7.76%`, ES `72.22%`)** | Run `48248997812` / job `148114498263` + `16261243380` |

## 3. Policy Comparison & Finding Analysis

| Policy | Healthy (6 cells) | Fault/Recovery (24 cells) | Resource (30 cells) | Worst PG Memory % | Worst ES Memory % | Synthetic MVP Eligibility | Operational Disposition |
|---|---|---|---|---:|---:|---|---|
| `control` (defaults OFF) | **PASS (6/6)** | **PASS (24/24)** | **PASS (30/30)** | `7.82%` | `72.15%` | **ELIGIBLE** | **Proposed synthetic MVP baseline; retain defaults unchanged** |
| `candidate` (early admission + page window + single-flight) | **PASS (6/6)** | **FAIL** | **PASS (30/30)** | `7.76%` | `72.22%` | **NOT ELIGIBLE** | **Keep OFF; do not tune Candidate to chase green** |

### Why Candidate Is Rejected Without Further Tuning
- Under the approved 504-word MVP screening envelope (5 sustained / 10 burst clients, `poolSize=5`), the simpler **`Control`** baseline already passes **every** Healthy, Fault, Recovery, and measured Resource criterion (`30/30` cells, `36,000` Control attempts) with zero timeouts, zero OOM events, and zero unexpected errors.
- **`Candidate`** enables early admission (2 permits, 500ms wait, 16 waiters) plus page window and single-flight, which adds runtime state/complexity and **fails** fault acceptance under the same paired schedules (per-group worst P95 / controlled 503 failure breakdown is preserved verbatim in artifact `16261243380` -> `consolidated-summary.md` under `## Failing Cells Detail`).
- Per `TASK_09_R5_REAL_HSK1_ACCEPTANCE_HANDOVER.md` and `AGENT_DELIVERY_STATUS.md`: even if both policies passed, the simpler default (`Control`) is preferred; with only `Control` qualifying, retaining `Control` and keeping `Candidate` OFF is both safer and simpler.
- Historical failure artifacts on earlier commits (`fc7220d` run `48242146798`, `6d8202a` run `48243475828`, `63e785b` run `48244913571`, `36bc001` run `48245989966`) are preserved in GitHub Actions history without claiming every historical transient root cause was isolated.

## 4. Explicitly Unmeasured Resource & Evidence Gaps (NOT Passed)

The following items were **NOT** captured by the `d233918` / `48247783427` source artifacts and remain open diagnostic gaps (tracked in `TASK_09_R5_06_FINAL_ACCEPTANCE_REPORT.md` and the S0-03 operator runbook):
1. **PG CPU**: PostgreSQL container CPU usage / throttling was not recorded in source cells.
2. **Isolated JVM Peak RSS**: GNU `time -v` recorded maximum RSS of the timed Maven invocation, not the isolated Spring Boot JVM peak RSS (`VmHWM`).
3. **PG Post-Load Recovery Peak**: PG `memory.peak` and `memory.events` cover container start through end of timed workload only, not post-load ES rebuild / recovery transitions.
4. **Real HSK1 Dataset**: R505-07 evaluated the isolated synthetic 504-word fixture (no real media bytes, no real published HSK1 release); real HSK1 release, search parity, and offline ZIP remain `BLOCKED` on rights and linguistic clearance.
5. **Production Sizing & Independent QA**: `2 GiB PG / 2 GiB ES / 768 MiB heap / pool 5` is a CI screening configuration, not a production capacity claim; independent human QA sign-off is pending.

## 5. Rollback & Runtime Configuration Record

- **Effective runtime policy**: No change to `application.yml`, runtime code, or feature flags. All R4/R5 experimental search flags remain **OFF** by default (`DB_POOL_SIZE=5`, `SEARCH_SQL_EARLY_ADMISSION=false`, `SEARCH_SQL_PAGE_WINDOW_ENABLED=false`, `SEARCH_SQL_SINGLE_FLIGHT_ENABLED=false`, `SEARCH_SQL_FAIR_ADMISSION=false`, `SEARCH_SQL_ADAPTIVE_CACHE=false`, `SEARCH_SQL_MAX_COLD_IN_FLIGHT=0`, `SEARCH_SQL_COLD_WAIT_MS=0`, `SEARCH_SQL_COLD_MAX_WAITERS=0`).
- **Rollback**: Not applicable to runtime (zero runtime changes introduced). Evaluator tooling (`scripts/r505_consolidated/` and `.github/workflows/task09-r5-consolidated-acceptance.yml`) can be reverted cleanly without affecting any runtime path.

## 6. Independent QA Artifact Retrieval Command (Before 14-Day Expiry)

Tech Lead / Independent QA should archive all four pinned artifacts with SHA-256 checksums into restricted evidence storage before 14-day GitHub Actions expiry:

```powershell
gh run download 48257228352 --repo WangJung14/lao-ban-learning --name r505-consolidated-verdict --dir .\r505-archive\consolidated
gh run download 48248997812 --repo WangJung14/lao-ban-learning --name r505-resource-verdict --dir .\r505-archive\resource
gh run download 48247783427 --repo WangJung14/lao-ban-learning --name r505-healthy-verdict --dir .\r505-archive\healthy
gh run download 48247783427 --repo WangJung14/lao-ban-learning --name r505-fault-verdict --dir .\r505-archive\fault
```
