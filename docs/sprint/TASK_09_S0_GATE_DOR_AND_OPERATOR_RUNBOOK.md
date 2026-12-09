# Task 09 S0-03 — D0/D1/G-INTEGRATION Review, 12 QA09 Findings, S1 DoR & Single Operator Session Runbook

Date: 2026-12-09 | **HOLD — Author technical reconciliation & readiness package; NOT gate sign-off or Learning Runtime authorization**

- Companion machine-readable register: [TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json](TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json)
- Authoritative sources cross-checked: `TASK_09A_05_LEARNING_SRS.md` (52 FR / 33 Must / 14 Should / 5 Could / 104 AC / 27 NFR / 16 BR / 26 INV), `TASK_09A_06_MVP_SCOPE_RESPONSIBILITY_MATRIX.md`, `TASK_09A_07_LEARNING_SYSTEM_DESIGN_DOCUMENT.md` (SDD-T01–T14, SDD-ADR01–08), `TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md` (86 tasks, 259 task AC), `TASK_09_PO_SCOPE_APPROVAL_ADDENDUM.md`, `TASK_09_FINAL_DECISION_REGISTER.json`, `TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md`, `TASK_09_FINAL_CONSOLIDATED_ACCEPTANCE_DESIGN_FREEZE.md`, `TASK_09_CONSOLIDATED_QA_DESIGN_ACCEPTANCE_AUDIT.md`, `TASK_09_R1–R3` remediation docs, and `scripts/acceptance/batch-inventory.json`.

> [!WARNING]
> **Zero Learning Runtime code or `V31` migration is authorized today.** All 9 summary gates (`D0`, `D1`, `G-INTEGRATION`, `G-CORE`, `G-QUIZ`, `G-MEM`, `G-SECURITY`, `G-RECOVERY`, `G-RESOURCE`) and all 4 additional backlog feature gates (`G-MEDIA`, `G-STROKE`, `G-ASSESS`, `G-SCOPE`) remain **`HOLD`**. Across all 86 tasks in `09A.08`, the 8 `BE-DESIGN` (A0) items are `CANDIDATE_DELIVERED_NOT_ACCEPTED`, and all 78 downstream implementation/QA/release tasks in S1–S7+ are **`BLOCKED`** by unaccepted entry gates and dependencies.

## 1. Consolidated Disposition of the 12 QA09 Findings

Historical audit register (`docs/spikes/09S.02/qa-audit/audit-register.json`) and freeze review (`docs/spikes/09S.02/final-freeze/freeze-review.json`) are preserved unchanged. Zero findings have been independently closed (`independentSignoff = null`).

| ID | Severity | Gate | Current Technical Status | Topic & Remaining Closure Required | Required Reviewer / Approver |
|---|---|---|---|---|---|
| `QA09-01` | HIGH | `G-SECURITY` | `RESEARCH_PASS` | 3-day pilot lease max (`259,200,000 ms`) enforced in R1 research helper; actual server issuer + native runtime boundary + independent security acceptance remain | Security + Independent QA |
| `QA09-02` | HIGH | `G-RESOURCE` | `RESEARCH_PASS` | Combined 32 MiB (`33,554,432 B`) expanded cap checked in R1 shared helper; actual real HSK1 Catalog+Companion pair + protected device registry + resource acceptance remain | Tech Lead + Independent QA |
| `QA09-03` | MEDIUM | `D1` | `RESEARCH_PASS` | Conditional `RightsReceipt` schema rejects `restricted` + `offlineAllowed=true`; registered HTTP response regression + independent review remain | Tech Lead + Independent QA |
| `QA09-04` | MEDIUM | `D1` | `RESEARCH_PASS` | Review projection schema + server-derived comparator verified in R1; actual persisted response generation + independent review remain | Tech Lead + Independent QA |
| `QA09-05` | MEDIUM | `D1` | `RESEARCH_PASS` | Validation diagnostics `total`/`truncated`/invalid-digest semantic checker verified in R1; registered response producer + independent review remain | Tech Lead + Independent QA |
| `QA09-06` | HIGH | `D1` | `PARTIAL` | **Canonical digest**: R1/R2 aligned three-runtime payloads and synthetic 7,561-row ledger; still requires single-transaction join of actual Catalog v1 seal/rights, normalized Learning item ledger, exact `validationReportDigest` vs `validationDigest` formula sign-off | Tech Lead + Security + Independent QA |
| `QA09-07` | HIGH | `D1` | `PARTIAL` | **Writer lock/fence & duty separation**: R2 probed `user SHARE -> session SHARE -> curriculum SHARE -> level UPDATE -> catalog release UPDATE -> learning draft UPDATE -> assets sorted UPDATE` and 4-duty candidate (`editor/reviewer/rights/publisher` on `ADMIN`); requires complete cross-writer/FK/trigger graph (incl. import/draft/media/offline writers), explicit team-feasible duty policy decision, DB least privilege, and independent acceptance | Tech Lead + Security + PO |
| `QA09-08` | HIGH | `G-INTEGRATION` | `PARTIAL` | **Branch reconciliation & independent QA**: PR #15 (`5f6b862`), PR #16 (`197aa38`), PR #23 (`6fe66c0`), and R5 harness (`feature/task09-r5-mvp-harness`) are unmerged drafts; requires authorized reconciliation, exact-head combined required CI (Project + FULL + Offline + R5), real HSK1 local UAT, and independent QA | Tech Lead + Independent QA + PO |
| `QA09-09` | MEDIUM | `G-INTEGRATION` | `PARTIAL` | **Fallback performance & SLO**: R4 50K fairness remains HOLD (`R4-D01`); R5.05 synthetic 504-word Control PASS (Candidate FAIL); still requires real HSK1 live cold/mixed/outage + per-request max SQL + missing resource diagnostics (`PG CPU`, `isolated JVM RSS`, `PG recovery peak`) + approved MVP SLO | Backend + DevOps + Performance QA + PO |
| `QA09-10` | HIGH | `G-QUIZ` | `PARTIAL` | **Language & rights**: Raw source SHA/504/300/828 verified; 504 audio + 300 strokes all `PENDING`, placeholder `hanzii-hsk1` license, 21 VI non-NFC, 14 attached Erhua, 407 syllable inventory, 10 pinyin + 29 VI + 34 EN collision groups lack independent linguistic and legal clearance | Content/Linguistic Reviewer + Data Owner + Legal/PO |
| `QA09-11` | HIGH | `G-RECOVERY` | `PARTIAL` | **Backup & restore (DEC09-12 / NFR-015)**: R3 proved narrow synthetic `LBLR3V01` AES-256-GCM + `scrypt(32768,8,1)` host SQLite restore; requires full FSRS/quiz/learning event format, KDF/key/passphrase UX & security review, actual isolated PG/media restore + Windows junction test, and native Android/iOS restore acceptance | Security + Tech Lead + Independent QA |
| `QA09-12` | HIGH | `G-SECURITY` | `PARTIAL` | **Native trust & issuer**: R2 proved host P-256 enrollment + Ed25519 time anchor + PG nonce CAS; requires explicit approval of 5-min enrollment / 60-sec time TTLs, hardware attestation/key custody/rotation/revocation policy, durable issuer integration, native atomic anchor store, and real Android/iOS verification | Security + Tech Lead + Independent QA |

## 2. Sprint 1 Task DoR Audit (`09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`)

Every S1 task was checked against `TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md` (§2 Common DoR/DoD and task sections), `TASK_09A_05_LEARNING_SRS.md`, and `TASK_09A_07_LEARNING_SYSTEM_DESIGN_DOCUMENT.md`.

| Task ID & Title | Hard Dependencies | External Gates (All Currently `HOLD`) | Required Trace (FR / AC / NAC / BAC / SDD) | DoR Status Today | Exact Unblock Requirements |
|---|---|---|---|---|---|
| `09E.02` — Target persistence and validation | `09S.02` (`CANDIDATE_DELIVERED_NOT_ACCEPTED`) | `D0`, `D1`, `G-INTEGRATION`, `G-CORE`, `G-MEM` | `FR-061` (`AC-061-01/02`), `BAC-03`, `NAC-006`, `INV-01/05/19`, `SDD-T01/T03`; task `09E.02-AC01..03` | **BLOCKED** (`BLOCKED_POLICY` + `BLOCKED_DEPENDENCY`) | (1) Accept `09S.02` + `D0`/`D1` (incl. `QA09-06/07` canonical digest, item ledger, lock graph, duty policy, DEC09-02 content+TL approval); (2) Accept `G-INTEGRATION` on reconciled exact HEAD; (3) Approve entry phase of `G-CORE`/`G-MEM` (target identity/revision & semantic compatibility policy) |
| `09K.02` — Rubric and quiz-template persistence | `09E.02` (`BLOCKED`) | `D0`, `D1`, `G-INTEGRATION`, `G-QUIZ` | `FR-049..052` (`AC-049..052-01/02`), `BAC-07`, `INV-07/21`, `SDD-T04`; task `09K.02-AC01..03` | **BLOCKED** (`BLOCKED_POLICY` + `BLOCKED_DEPENDENCY`) | (1) `09E.02` accepted; (2) `D0`/`D1`/`G-INTEGRATION` accepted; (3) Linguistic/QA review of `G-QUIZ` entry criteria (`09G.01` Pinyin normalization + `09K.01` 4-kind rubric/collision/distractor/learned-pool policy, 14 Erhua, 21 NFC, 407 syllable inventory) |
| `09M.02` — Card definitions and review-policy content contract | `09E.02`, `09K.02`, `09M.01` (`CANDIDATE_DELIVERED_NOT_ACCEPTED`) | `D0`, `D1`, `G-INTEGRATION`, `G-MEM` | `FR-061/069` (`AC-061/069-01/02`), `BAC-12`, `INV-11..13/19`, `SDD-T03/T06`; task `09M.02-AC01..03` | **BLOCKED** (`BLOCKED_POLICY` + `BLOCKED_DEPENDENCY`) | (1) `09E.02` + `09K.02` + `09M.01` accepted; (2) `D0`/`D1`/`G-INTEGRATION` accepted; (3) TL/QA sign-off on `G-MEM` entry criteria (FSRS-6 `ts-fsrs@5.4.2`, retention `0.90`, exact learning/relearning steps, semantic compatibility policy, no server FSRS state) |
| `09F.01` — Character occurrence and stroke eligibility contract | `09S.02` (`CANDIDATE_DELIVERED_NOT_ACCEPTED`) | `D0`, `D1`, `G-INTEGRATION`, `G-STROKE` | `FR-036/038/040/043` (`AC-036/038/040/043-01/02`), `BAC-05`, `NAC-006/007`, `INV-06/08`, `SDD-T05`; task `09F.01-AC01..03` | **BLOCKED** (`BLOCKED_POLICY` + `BLOCKED_DEPENDENCY` + `BLOCKED_RIGHTS`) | (1) `09S.02` + `D0`/`D1`/`G-INTEGRATION` accepted; (2) `G-STROKE` entry criteria approved (stroke JSON schema/count contract, supplementary Unicode codepoint ordering, synthetic fixtures; real `HANZI_WRITER_DATA` ARPHICPL rights tracked for release gate) |
| `09H.01` — Audio asset eligibility and reading linkage | `09S.02`, `09G.01` (`CANDIDATE_DELIVERED_NOT_ACCEPTED`) | `D0`, `D1`, `G-INTEGRATION`, `G-MEDIA` | `FR-021/028/030/052` (`AC-021/028/030/052-01/02`), `BAC-04`, `NAC-007/016`, `INV-05/24`, `SDD-T05`; task `09H.01-AC01..03` | **BLOCKED** (`BLOCKED_POLICY` + `BLOCKED_DEPENDENCY` + `BLOCKED_RIGHTS`) | (1) `09S.02` + `09G.01` + `D0`/`D1`/`G-INTEGRATION` accepted; (2) `G-MEDIA` entry criteria approved (exact contextual reading linkage, same-hash independent per-asset rights policy, no unrelated TTS fallback; real audio rights tracked for release gate) |

### Downstream S2–S7+ Readiness Check
- **S2 (`09S.03–05`)**: `BLOCKED` — hard dependencies on S1 (`09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`) + `D1` writer lock graph (`QA09-07`), canonical digest (`QA09-06`), `DEC09-13` content+TL approval.
- **S3 (`09R.02–04`, `09R.06`)**: `BLOCKED` — hard dependencies on `09S.05`, `09R.01`, `09R.05`, `DEC09-08/09`, `G-SECURITY`, `G-RESOURCE`.
- **S4 (`09T.01`, `09S.06`)**: `BLOCKED` — hard dependencies on S3, independent QA exact-head verification, BE10/11 freeze, and PO phase authorization.
- **S5–S6 (`mobile/`) & S7+ (`admin-web/`, M1+, M2, release)**: `BLOCKED` — backend-first freeze (`09S.06`) and explicit PO authorization to open Mobile/Admin phases have not occurred; `mobile/` and `admin-web/` MUST remain untouched.

## 3. Proposed Gate Phase Mapping (Resolving Entry-vs-Release Circular Dependencies)

> [!CAUTION]
> **STATUS: `PROPOSED_NOT_APPROVED`**. This table documents circular dependencies found in `09A.06`/`09A.08`/`TASK_09_FINAL_DECISION_REGISTER.json` and proposes a clean split between **Implementation-Entry Proof** and **Release/Runtime Proof**. Coding Agent has **NOT** modified any gate status or approved this amendment. No S1 task becomes eligible until authorized reviewers (TL, Security, Content/Linguistic Reviewer, Independent QA, and PO) explicitly approve this mapping and sign off the entry column.

| Gate | Circular Dependency Identified | Proposed `ENTRY_GATE` Proof (Before S1 Coding) | Retained `RELEASE_GATE` Proof (Before Backend Freeze / Public Release — No Waiver) | Approving Authority |
|---|---|---|---|---|
| `D0` | 14/14 PO product choices approved, but technical/linguistic policy details remain open | Explicit TL/Security/Content sign-off on technical parameters for DEC09-02/03/07/08/09/11/12/13 (duty policy, TTLs, FSRS steps, M1 companion format, backup format direction) | All approved decisions traced to executed automated & device acceptance tests | PO + TL + Security + Content |
| `D1` | Requires registered HTTP/persisted responses (`QA09-03..07`) that only exist after S1/S2 code | Sign-off on V2 OpenAPI contract, unified canonical `validationReportDigest`/`validationDigest`/`rightsDigest` spec (`QA09-06`), complete writer lock graph & scoped duty policy (`QA09-07`), additive migration design | Actual PG17 persisted ledger/lock-wait integration tests, registered HTTP negative contract suite, ArchUnit, independent QA (`09T.01`) | Tech Lead + Security + Independent QA |
| `G-INTEGRATION` | Requires real HSK1 published UAT (blocked on legal rights) before S1 synthetic backend work | Authorized branch reconciliation (`PR15`/`PR16`/`PR23`/`R5`), exact-head Project + FULL + Offline CI, Control synthetic MVP verdict (`R505-07`), and single-session local baseline evidence (`R5.01–R5.04` technical + missing PG CPU/JVM RSS/recovery peak) | Actual cleared real HSK1 release UAT, real PG-vs-ES parity, real HSK1 ZIP, production ops/R6 | Tech Lead + Independent QA + PO |
| `G-CORE` | Currently requires real published 504-word companion package before `09E.02` can build target schema | Approved target/card identity, semantic compatibility, immutable revision contract (`09E.01`/`09S.02`) + synthetic 504-word fixture | Real reviewed 504 targets/cards, cleared media/text rights, actual Companion V2 build & independent verification (`09T.01`/`09T.05`) | PO + Content + TL (entry); Independent QA (release) |
| `G-QUIZ` | Requires real 504-word editorial quiz bundles before `09K.02` rubric persistence | Approved 4-kind rubric, Pinyin normalization (`09G.01`), collision rejection & distractor/learned-pool rules (`09K.01`) + golden negative fixtures | Independent linguistic sign-off on 407 syllable inventory, 14 Erhua, 21 VI non-NFC, real collision dispositions, and real reviewed bundles (`09T.05`) | Content + TL + QA |
| `G-MEM` | Requires native Android/iOS durable SQLite proof before backend `09M.02` policy contract | TL/QA approval of `ts-fsrs@5.4.2` FSRS-6 config (`0.90` retention, exact steps, rollback/v6 divergence rules) and backend card/policy schema (`09M.01`) | Real Android+iOS durable SQLite crash/concurrency/clock-rollback & golden vector proof (`09M.03–05`, `09T.03`) | TL + Independent QA |
| `G-STROKE` | Requires real cleared `HANZI_WRITER_DATA` & native WebView matcher before backend `09F.01` | Approved stroke schema/occurrence ordering contract (incl. supplementary Unicode) + synthetic stroke fixtures | Cleared `ARPHICPL.TXT` rights, real 300-character verification, native WebView spike & trace QA (`09I.01–03`, `09T.03`/`09T.05`) | TL + Content/Legal + Independent QA |
| `G-MEDIA` | Requires cleared real audio rights & offline mobile playback before backend `09H.01` | Approved exact reading linkage & per-asset rights policy (same-hash independent rights, no TTS fallback) + synthetic audio fixtures | Cleared redistribution licenses for all 504 audio assets (`AUDIO_CMN`, `KOKORO_TTS`, `LINGUA_LIBRE`, `WIKIMEDIA_COMMONS`), offline playback QA (`09H.03`, `09T.05`) | Data/Legal + TL + Independent QA |
| `G-SECURITY` | Requires signed real hardware attestation/issuer before S3 backend (`09R.06`) | Security sign-off on threat model, 3-day pilot cap (`QA09-01`), 5-min enrollment / 60-sec time TTLs (`QA09-12`), key separation, and local/test issuer contract | Production key custody/rotation/revocation, real Android/iOS device trust & clock/reboot tests, independent security audit (`09R.15`, `09T.07`) | Security + TL + Independent QA |
| `G-RECOVERY` | Requires real native learner backup/restore (S7) before backend work | Separate server PG/media restore verification (operator session) from future mobile encrypted backup spec (`DEC09-12`: KDF/AEAD/full history schema review before `09R.12`) | Actual Android/iOS encrypted backup/restore QA + operator PG/media DR + Windows junction test (`09R.13`, `09T.07`, `NFR-015`) | Security + DevOps + Independent QA |
| `G-RESOURCE` | Requires actual combined real HSK1 Catalog+Companion and low-end Samsung A05 / iOS runtime measurements | Approved 32 MiB local/test combined expanded cap (`QA09-02`) + 500 MiB design ceiling + Control synthetic screening verdict (`R505-07`) | Actual combined real HSK1 package bytes, low-end Android + iOS `NFR-001/002/003/008/014` measurements, production host sizing (`09T.06`, R6) | DevOps + Performance QA + PO |

## 4. Single Local Operator Session Runbook (Windows PowerShell)

Purpose: Collect ALL remaining operator-only local evidence in **one disciplined session** without repeated manual runs.
Safety rules: **Read-only** on original DB/media/worktrees; **write/restore tests ONLY on disposable isolated copies**; **NEVER** publish draft `ace1789d-a392-41fe-92c2-390f039325a9`, alter `rights_status`, or commit raw Hanzii JSON / credentials / private media to GitHub.

### Step 1 — Preflight & Redacted Environment Capture (Read-Only)
```powershell
$sessionId = Get-Date -Format 'yyyyMMdd-HHmmss'
$outDir = "D:\LaoBan-Backups\s0-operator-session-$sessionId"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

# Record exact SHAs, clean status, toolchain versions, and host specs (no secrets)
@{
  timestampUtc   = (Get-Date).ToUniversalTime().ToString('o')
  mainRepoSha    = (git -C 'D:\Lao-Ban-Learning' rev-parse HEAD)
  r5QaRepoSha    = (git -C 'D:\LaoBan-R5-QA' rev-parse HEAD)
  javaVersion    = (& 'C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot\bin\java.exe' -version 2>&1) -join "`n"
  mvnVersion     = (mvn -version 2>&1) -join "`n"
  pythonVersion  = (python --version 2>&1)
  dockerVersion  = (docker --version 2>&1)
} | ConvertTo-Json -Depth 4 | Set-Content "$outDir\01-environment.json" -Encoding UTF8

docker ps --format '{{.Names}} | {{.Image}} | {{.Status}} | {{.Ports}}' |
  Set-Content "$outDir\02-docker-ps.txt" -Encoding UTF8
```

### Step 2 — Read-Only Consolidated Local Acceptance Runner (`acceptance.ps1`)
Run once against the pinned integration worktree (`D:\LaoBan-R5-QA`) and verified private inputs (expected exit code `3` = `HOLD` until real rights/archive/independent QA exist; exit `2` = failure):
```powershell
$raw = 'D:\Lao-Ban-Learning\data-pipeline\data\raw\hanzii_hsk1.json'
$audioReport = 'D:\Lao-Ban-Learning\data-pipeline\.pipeline\hybrid-reports\verify-full-20261203-221501\coverage.json'
$charReport = 'D:\LaoBan-Backups\r5-acceptance-20261209-110216\r502-api-20261209-112816\verify-coverage.json'
$mediaRoot = 'D:\LaoBan-Backups\pre-v30-20261208-094141\media'

Set-Location 'D:\Lao-Ban-Learning'
.\scripts\acceptance\acceptance.ps1 `
  -IntegrationWorktree 'D:\LaoBan-R5-QA' `
  -Source $raw `
  -AudioReport $audioReport `
  -CharacterReport $charReport `
  -MediaRoot $mediaRoot `
  -ResearchTests `
  -Output "$outDir\03-acceptance-runner.json"
"EXIT_CODE=$LASTEXITCODE" | Set-Content "$outDir\03-acceptance-exit.txt"
```

### Step 3 — Disposable Isolated PG + Media Restore & Windows Junction Negative Test (`QA09-11` / `R5.01`)
1. Restore `D:\LaoBan-Backups\pre-v30-20261208-094141\laoban-v20.dump` into a **brand-new disposable** PG 17 container/volume (e.g., `laoban-pg-restore-test`, port `15439`, never reusing live volume), measure restore wall-clock seconds, and compare all 32 table fingerprints against `original-v20-fingerprint.txt`.
2. Copy `pre-v30-20261208-094141\media` to a disposable temp dir, verify SHA-256 of every media file, and run two negative checks: (a) 1-byte corrupted copy rejected, (b) missing file rejected.
3. Run the Windows NTFS junction negative test (`New-Item -ItemType Junction` inside a disposable media staging directory) to prove symlink/junction traversal is rejected by the verifier (`scripts/acceptance/test_batch_runner.py` + `scripts/offline/verify_package.py`).
4. Destroy the disposable container and temp directory after recording `04-restore-and-junction.json`.

### Step 4 — Capture the Three Missing R5.05 Resource Diagnostics + Per-Request Max SQL (`QA09-09` / `R505-06`)
Run one bounded paired **Control** disposable synthetic cell (5 clients, 1 round, `MODE=full`, `scenario=healthy` and `scenario=recovery`) with explicit capture of the three missing metrics:
- **PG CPU**: read PG container `/sys/fs/cgroup/cpu.stat` (`usage_usec`, `nr_throttled`, `throttled_usec`) before/after workload and during recovery.
- **Isolated JVM Peak RSS**: record `VmHWM` from `/proc/<jvm_pid>/status` (or `docker stats` / `ps -o rss` polling on the forked Surefire/Spring JVM PID, distinct from parent Maven process).
- **PG Post-Load Recovery Peak**: read PG `/sys/fs/cgroup/memory.peak` and `memory.events` *after* ES rebuild + recovery probe completes, comparing against pre-recovery peak.
- **Per-Request Max SQL**: record maximum SQL execution count per HTTP request (not only mean) alongside cold/mixed/outage latencies.

### Step 5 — Rights, Linguistic & Independent QA Handover Packet (`QA09-10` / `R5.02` / `R5.06`)
1. Archive raw GitHub Actions artifacts from runs `48247783427`, `48248997812`, and the `task09-r5-consolidated-acceptance` run into restricted evidence storage with SHA-256 manifest before their 14-day retention expires.
2. Hand `r503-rights-inventory.txt` + private source audit (`21 VI non-NFC`, `14 attached Erhua`, `407 syllable inventory`, collision groups) to the independent Content/Linguistic Reviewer and Data/Legal Owner for written clearance.
3. Hand the complete redacted session folder (`01`–`04` + archived CI digests) to Independent QA and Tech Lead for formal gate review and PO decision.
