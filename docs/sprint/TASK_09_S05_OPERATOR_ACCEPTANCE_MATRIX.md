# Task 09 Sprint 0.5 (WP2) — R5.06 Operator Acceptance Matrix & Consolidated Local Session Runbook

Date: 2026-12-09 | **Branch:** `agent/sprint-0-5-design-acceptance` | **Status:** `READY_FOR_TECH_LEAD_REVIEW` (Real HSK1 & Production Sizing remain **`HOLD / BLOCKED`**)

## 1. Strict Domain & Environment Separation

| Boundary | Verified Today | Blocked / NOT Claimed |
|---|---|---|
| **Synthetic vs Real HSK1** | R5.05 synthetic 504-word benchmark (`d233918`, 60/60 cells, Control PASS); R5.03 ES synthetic integration (3/3); R5.04 synthetic ZIP (`312bb5f8...`, 1 word) | Real HSK1 eligible publication, real HSK1 PG-vs-ES search parity, real HSK1 offline ZIP build/download, real HSK1 live load/outage performance |
| **Inventory vs Rights** | DB & API inventory verified (`504` words, `300` Han, `828` links, `504` default audio = `461` native / `43` TTS, `300` strokes; `791` unique HSK1 media = `5.396 MiB`; `794/794` physical files PASS) | Zero redistribution rights cleared (`AUDIO_RIGHTS_PENDING=504`, `STROKE_RIGHTS_PENDING=300`, `hanzii-hsk1` text license placeholder, `18` Lingua Libre + `5` Wikimedia Commons missing license metadata, `438` Audio CMN CC BY-SA version unverified) |
| **Draft vs Eligible/Published** | Draft `ace1789d-a392-41fe-92c2-390f039325a9` (v1513) strictly rejected by validator (`valid=false`, `3,422` issues) and strictly isolated from public API (`1623/1623` HTTP 404, `1021/1021` search isolation) | Real HSK1 remains `DRAFT`; never published; no `PENDING -> CLEARED` mutation performed |
| **Local/Test vs Production** | Local/test 32 MiB artifact cap (`5.396 MiB` real media = `16.86%`); CI benchmark screening caps (`2 GiB PG`, `2 GiB ES`, `768 MiB JVM heap`, `pool 5`) | Production 500 MiB ceiling is design-only; production host sizing, private object storage streaming (`NFR-022`), signing key custody/rotation, and production SLA remain `HOLD` |

## 2. R5.01–R5.06 Evidence & Operator Execution Matrix

| ID | Scope | Agent vs Operator | Status | SHA | Artifact / Local Path | Expected | Actual | Owner | Next Action |
|---|---|---|---|---|---|---|---|---|---|
| `OP-01` | R5.01 Migration & Startup | Agent read-only verified; Operator re-run on final HEAD | `PARTIAL_LOCAL_PASS_QA_HOLD` | `6fe66c0` | `D:\LaoBan-Backups\r5-acceptance-20261209-110216\{before-migration.txt,after-migration.txt,r501-backend-startup.log}`; `pre-v30-20261208-094141\{original,restored}-v20-fingerprint.txt` | 32 Flyway rows valid, 10/10 table hashes identical V20→V30, clean startup on exact final HEAD | 10/10 content table hashes identical (`9e70ba12...`), V20 backup==restore (`e6e25a71...`), 32 Flyway rows validated (`00:00.102s`), startup `11.136s` on `6fe66c0` | Backend + Independent QA | Re-verify on reconciled final HEAD + Independent QA sign-off |
| `OP-02` | R5.02 Technical Coverage & Physical Media | Agent read-only verified | `TECHNICAL_PASS_RIGHTS_BLOCKED` | `6fe66c0` | `r502-db-coverage.txt`, `r502-media-integrity.csv`, `r502-semantic-integrity.txt`, `r502-api-20261209-112816\verify-coverage.json` | 504/300/828, 504 default audio, 300 strokes, 0 semantic/Hanzi-Pinyin NFC errors, 100% physical bytes | All technical checks PASS (`8,667` API req, `fullAcceptance=true`, `draftVersion=1513` unchanged, `794/794` physical files = `5,659,223 B` incl. 3 demo objects) | Data Owner + Content Reviewer | Technical evidence complete on `6fe66c0`; see `OP-03` for rights & linguistic clearance |
| `OP-03` | R5.02/R5.03 Rights & Linguistic Clearance | **Operator / Content / Legal ONLY** | `BLOCKED_RIGHTS` + `BLOCKED_REVIEW` | `6fe66c0` | `r503-rights-inventory.txt`, `pre-v30-20261208-094141\media-verification.json` | Cleared redistribution licenses for text + 504 audio + 300 strokes; independent review of 21 VI non-NFC, 14 Erhua, 407 syllable inventory, collisions | 504 audio + 300 strokes `PENDING`; placeholder text license; 0 linguistic sign-offs | Data Owner + Legal + Content Reviewer + PO | Complete legal/rights provenance & linguistic review before clearing any asset |
| `OP-04` | R5.03 Draft Isolation & Search (Demo/Synthetic) | Agent read-only verified | `SYNTHETIC_AND_ISOLATION_PASS_REAL_BLOCKED` | `6fe66c0` | `r503-release-validation.json`, `r503-public-isolation-v2.json`, `r503-public-isolation-unscoped.json`, `r503-search-consolidated.json`, `r503-elasticsearch-integration.log` | Draft denied; 0 draft leak; real HSK1 PG-vs-ES parity | Validation denied (`3,422` issues); isolation `1623/1623` (HTTP 404); search `1021/1021`; ES synthetic `3/3`; **real HSK1 publish & parity BLOCKED** | Backend + Independent QA | Execute real HSK1 seal/publish + PG-vs-ES parity only after `OP-03` clears |
| `OP-05` | R5.04 Offline ZIP & Size Inventory | Agent read-only verified; real ZIP **Operator** | `BLOCKED_RIGHTS` (real ZIP) | `6fe66c0` | `r504-offline-integration.log`, `r504-zip-verification.json`, `r504-synthetic-package.zip`, `r504-real-media-size.txt` | Actual eligible HSK1 ZIP verified `<=32 MiB`, authorized download, corrupt/interrupted rejection | Backend offline tests `12/12`, Python verifier `4/4`, synthetic ZIP verified (`3,182 B`), real media inventory `791` objects / `5.396 MiB` (`16.86%` of 32 MiB); **actual HSK1 ZIP BLOCKED** | Backend + Independent QA | Build & verify real HSK1 ZIP only after `OP-03` & `OP-04` clear |
| `OP-06` | R5.05 Missing Resource Diagnostics (`PG CPU`, `isolated JVM peak RSS`, `PG recovery peak`, `per-request max SQL`) | **Operator ONLY** (needs live Docker/cgroup/Linux container runtime) | `BLOCKED_ENVIRONMENT` | `d233918` / `43354ed` | Source CI run `48247783427`, resource run `48248997812`, consolidated run `48258505250` | Measure PG `/sys/fs/cgroup/cpu.stat`, isolated forked JVM `VmHWM`/RSS, PG `memory.peak` post-ES-rebuild/recovery, and max SQL/request | Not captured in source artifacts; PG `7.82%` / ES `72.15%` (Control) measured for workload window only | DevOps + Backend + Performance QA | Run Step B of §3 Operator Session Runbook |
| `OP-07` | Disposable PG + Media Restore & Windows NTFS Junction Negative Test | **Operator ONLY** (needs isolated disposable Docker PG17 + Windows NTFS) | `BLOCKED_ENVIRONMENT` | `6fe66c0` | `D:\LaoBan-Backups\pre-v30-20261208-094141\laoban-v20.dump`, `media\`, `scripts\acceptance\test_batch_runner.py` | Timed restore into brand-new disposable PG17 (`32/32` table hash match), corrupt/missing media rejected, NTFS junction traversal rejected | V20 fingerprint equality verified; timed restore report & live Windows NTFS junction test not yet recorded | DevOps + Independent QA | Run Step C of §3 Operator Session Runbook |
| `OP-08` | Consolidated Local Acceptance Runner (`acceptance.ps1`) & CI Artifact Archive | **Operator / QA ONLY** (needs private source/reports + authenticated `gh`) | `BLOCKED_ENVIRONMENT` | `e421a2a` (S0.5) | `scripts\acceptance\acceptance.ps1`; CI runs `48247783427`, `48248997812`, `48258505250` | Fresh JSON output from `acceptance.ps1` (exit `3` HOLD expected until rights/QA) + archived CI artifacts with SHA-256 before 14-day expiry | Not executed on Sprint 0.5 HEAD; local workstation lacks `gh` CLI auth | Operator + Independent QA | Run Step A & Step D of §3 Operator Session Runbook |

## 3. Proposed Consolidated Operator Session Runbook (Safety Precheck + Cleanup + Expected Outputs)

> [!CAUTION]
> **Hard Safety Rules**: Never run destructive commands against the original database, original media root, or `develop`/`main`. Never publish draft `ace1789d-a392-41fe-92c2-390f039325a9` or change `rights_status` from `PENDING` to `CLEARED`. Every command below includes explicit prechecks and guaranteed `try { ... } finally { cleanup }`.

### Step A — Safety Precheck, Environment Capture & Read-Only `acceptance.ps1`
```powershell
$ErrorActionPreference = 'Stop'
$sessionId = Get-Date -Format 'yyyyMMdd-HHmmss'
$outDir = "D:\LaoBan-Backups\s05-operator-session-$sessionId"
if (Test-Path $outDir) { throw "Output directory already exists: $outDir" }
New-Item -ItemType Directory -Path $outDir | Out-Null

# Safety precheck: verify clean read-only repositories & JDK 21
$jdk21 = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot\bin'
if (-not (Test-Path "$jdk21\java.exe")) { throw "JDK 21 not found at $jdk21" }
$env:PATH = "$jdk21;$env:PATH"

$mainSha = git -C 'D:\Lao-Ban-Learning' rev-parse HEAD
$qaSha = git -C 'D:\LaoBan-R5-QA' rev-parse HEAD
if ($qaSha -ne '6fe66c0ec04123bcaac7150333556d2370b56348') { throw "Unexpected R5-QA SHA: $qaSha" }

@{
  timestampUtc = (Get-Date).ToUniversalTime().ToString('o')
  branch       = (git -C 'D:\Lao-Ban-Learning' branch --show-current)
  mainRepoSha  = $mainSha
  r5QaRepoSha  = $qaSha
  javaVersion  = (& java -version 2>&1) -join "`n"
  dockerVer    = (docker --version 2>&1)
} | ConvertTo-Json -Depth 4 | Set-Content "$outDir\01-preflight.json" -Encoding UTF8

# Read-only consolidated acceptance runner (expected exit code: 3 = HOLD, 2 = FAIL)
Set-Location 'D:\Lao-Ban-Learning'
.\scripts\acceptance\acceptance.ps1 `
  -IntegrationWorktree 'D:\LaoBan-R5-QA' `
  -Source 'D:\Lao-Ban-Learning\data-pipeline\data\raw\hanzii_hsk1.json' `
  -AudioReport 'D:\Lao-Ban-Learning\data-pipeline\.pipeline\hybrid-reports\verify-full-20261203-221501\coverage.json' `
  -CharacterReport 'D:\LaoBan-Backups\r5-acceptance-20261209-110216\r502-api-20261209-112816\verify-coverage.json' `
  -MediaRoot 'D:\LaoBan-Backups\pre-v30-20261208-094141\media' `
  -ResearchTests `
  -Output "$outDir\02-acceptance-runner.json"
"ACCEPTANCE_EXIT=$LASTEXITCODE" | Set-Content "$outDir\02-acceptance-exit.txt" -Encoding UTF8
```
- **Expected output**: `01-preflight.json` with exact SHAs; `02-acceptance-runner.json` with `acceptance: "HOLD"`, `raw-source: PASS`, `media-bytes: PASS (5658261 B)`, `offline-archive: BLOCKED`, `ACCEPTANCE_EXIT=3` (non-zero `2` indicates a real regression).

### Step B — Capture Missing R5.05 Resource Diagnostics (`PG CPU`, `Isolated JVM Peak RSS`, `PG Recovery Peak`, `Max SQL/Request`)
Run on a **disposable** synthetic Control container pair (Linux/WSL2/GitHub-hosted runner recommended for exact cgroup v2 `memory.peak` + `cpu.stat` + `/proc/<pid>/status`):
```bash
set -euo pipefail
OUT_DIR="./s05-resource-diag-$(date -u +%Y%m%d-%H%M%S)"
mkdir -p "$OUT_DIR"

# Precheck: refuse if disposable container names already exist
for name in laoban-s05-pg laoban-s05-es; do
  if docker ps -a --format '{{.Names}}' | grep -qx "$name"; then
    echo "PRECHECK FAIL: container $name already exists"; exit 2
  fi
done

cleanup() {
  docker rm -f laoban-s05-pg laoban-s05-es >/dev/null 2>&1 || true
}
trap cleanup EXIT

# 1) Start disposable PG 17 (2 GiB / 2 CPU) and ES 8.19.26 (2 GiB / 2 CPU)
# 2) Run ONE Control synthetic recovery cell (5 clients, round 1, MODE=full)
# 3) Record PG cgroup cpu.stat + memory.peak BEFORE rebuild/recovery AND AFTER recovery:
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/cpu.stat     > "$OUT_DIR/pg-cpu-post-load.stat"
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/memory.peak  > "$OUT_DIR/pg-mem-peak-pre-recovery.txt"
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/memory.events > "$OUT_DIR/pg-mem-events-pre-recovery.txt"
# 4) Poll forked Surefire/Spring JVM PID (distinct from Maven parent PID) for VmHWM:
#    awk '/^VmHWM:/ {print}' /proc/$JVM_PID/status             > "$OUT_DIR/jvm-isolated-vmhwm.txt"
# 5) After ES index rebuild + recovery probe completes, re-read PG cgroup:
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/cpu.stat     > "$OUT_DIR/pg-cpu-post-recovery.stat"
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/memory.peak  > "$OUT_DIR/pg-mem-peak-post-recovery.txt"
#    docker exec laoban-s05-pg cat /sys/fs/cgroup/memory.events > "$OUT_DIR/pg-mem-events-post-recovery.txt"
# 6) Extract per-request max SQL execution count from cell.json SQL probe counters.
```
- **Expected output**: `pg-cpu-post-load.stat` & `pg-cpu-post-recovery.stat` (`usage_usec`, `nr_throttled`, `throttled_usec`); `jvm-isolated-vmhwm.txt` (isolated JVM peak RSS in KiB, separate from Maven); `pg-mem-peak-post-recovery.txt` (`<= 80%` of `2 GiB` = `1,717,986,918` B, `0` OOM events); per-request max SQL report.

### Step C — Disposable PG + Media Restore & Windows NTFS Junction Negative Test
```powershell
$ErrorActionPreference = 'Stop'
$pgName = "laoban-s05-restore-$sessionId"
$tmpMedia = Join-Path $env:TEMP "laoban-s05-media-$sessionId"
$dump = 'D:\LaoBan-Backups\pre-v30-20261208-094141\laoban-v20.dump'
$srcMedia = 'D:\LaoBan-Backups\pre-v30-20261208-094141\media'

# Safety precheck
if (-not (Test-Path $dump)) { throw "Missing V20 dump: $dump" }
if (docker ps -a --format '{{.Names}}' | Where-Object { $_ -eq $pgName }) { throw "Container exists: $pgName" }

try {
  # 1) Disposable PG 17 restore with wall-clock timing
  $sw = [System.Diagnostics.Stopwatch]::StartNew()
  docker run -d --name $pgName -e POSTGRES_DB=laoban_restore -e POSTGRES_USER=laoban -e POSTGRES_PASSWORD=restore_only_local -p 127.0.0.1:15439:5432 postgres:17 | Out-Null
  # Wait for pg_isready, docker cp $dump, run pg_restore --no-owner --role=laoban -d laoban_restore
  $sw.Stop()

  # 2) Copy media to disposable dir + verify 1-byte tamper & missing-file negative detection
  Copy-Item -Recurse -Path $srcMedia -Destination $tmpMedia

  # 3) Windows NTFS junction negative test (must be rejected fail-closed)
  $outside = Join-Path $env:TEMP "laoban-s05-outside-$sessionId"
  New-Item -ItemType Directory -Path $outside | Out-Null
  Set-Content "$outside\secret.txt" 'do-not-read'
  $junc = Join-Path $tmpMedia 'evil-junction'
  New-Item -ItemType Junction -Path $junc -Target $outside | Out-Null
  # Verify Python verifier rejects junction/symlink path cleanly (expected: non-zero / error)
  python -c "from pathlib import Path; p=Path(r'$junc'); print('IS_JUNCTION_OR_LINK:', p.is_junction() or p.is_symlink())" |
    Set-Content "$outDir\03-junction-check.txt" -Encoding UTF8
} finally {
  docker rm -f $pgName 2>$null | Out-Null
  if (Test-Path $tmpMedia) { Remove-Item -Recurse -Force $tmpMedia }
  if ($outside -and (Test-Path $outside)) { Remove-Item -Recurse -Force $outside }
}
```
- **Expected output**: Restored DB matches `32/32` hashes in `original-v20-fingerprint.txt`; restore elapsed seconds recorded; 1-byte corrupt media & missing media fail hash verification; Windows NTFS junction detected (`IS_JUNCTION_OR_LINK: True`) and rejected by verifier; disposable container and temp dirs cleanly removed.

### Step D — Authenticated GitHub Actions Artifact Archival (Before 14-Day Expiry)
Execute the exact `gh run download` + SHA-256 manifest script in `TASK_09_S05_EVIDENCE_PROVENANCE.md` §4 for runs `48258505250`, `48248997812`, and `48247783427`, plus trigger `workflow_dispatch` on `task09-r5-consolidated-acceptance.yml` for branch `agent/sprint-0-5-design-acceptance` to archive the hardened `v2` evaluator artifact.

## 4. Consolidated Operator Evidence Checklist (Single Session Handover)
1. `01-preflight.json` (exact SHAs, OS/JDK/Docker versions, zero secrets)
2. `02-acceptance-runner.json` + `02-acceptance-exit.txt` (expected exit `3` HOLD)
3. `s05-resource-diag-*/` (`PG CPU`, `isolated JVM VmHWM`, `PG pre/post-recovery peak`, `per-request max SQL`)
4. `03-junction-check.txt` + disposable PG restore timing & 32-table fingerprint diff (`0` diffs) + negative corrupt/missing media proof
5. `r505-ci-archive-*/archive-sha256-manifest.json` (archived CI runs `48247783427`, `48248997812`, `48258505250`, and new S0.5 exact-head `workflow_dispatch` run)
6. Signed written clearance from Data/Legal Owner & Content/Linguistic Reviewer for `OP-03` (separate from technical operator session)
