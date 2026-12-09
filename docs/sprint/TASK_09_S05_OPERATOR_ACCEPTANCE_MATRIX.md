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
| `OP-06` | R5.05 Missing Resource Diagnostics (`PG CPU`, `isolated JVM peak RSS`, `PG recovery peak`) — *`maxSqlExecutions`/`maxSqlSelects` already in raw `cell.json`* | **Tech Lead approval + Harness instrumentation first, then Operator** | `BLOCKED_ENVIRONMENT / NOT_READY` | `d233918` / `43354ed` | Source CI run `48247783427`, resource run `48248997812`, consolidated run `48258505250` | Measure PG `/sys/fs/cgroup/cpu.stat`, isolated forked JVM `VmHWM`/RSS, and PG `memory.peak` post-ES-rebuild/recovery (`maxSqlExecutions` and `maxSqlSelects` are already stored in raw `cell.json` and reconciled by `evaluate_consolidated.py`) | Three diagnostics are missing from source artifacts: `PG CPU` (`cpu.stat`), isolated forked-JVM `VmHWM`, and post-recovery PG `memory.peak` (`CatalogPerformanceBenchmark.java` owns an internal Testcontainers PG container; modifying `backend/` or `scripts/r505/` is outside Sprint 0.5/0.5R scope). Per-request `maxSqlExecutions` & `maxSqlSelects` are already present in archived raw `cell.json` (`MvpBenchmarkPlan.metrics` + `Sample`) and extracted directly by `evaluate_consolidated.py` without re-running benchmarks | Tech Lead + Backend + Performance QA | **Step B is `BLOCKED / NOT_READY`** for the 3 missing items; run `workflow_dispatch` on `task09-r5-consolidated-acceptance.yml` to extract `maxSqlExecutions`/`maxSqlSelects` from archived run `48247783427` |
| `OP-07` | Disposable PG + Media Restore & Windows NTFS Junction Negative Test | **Operator ONLY** for local V20 dump + backup media copy (synthetic Windows NTFS junction verifier rejection & ID/label cleanup + BOM/32-table guards unit-tested locally; isolated PowerShell TCP probe verified on Windows) | `BLOCKED_ENVIRONMENT` (pending Tech Lead review of Round 3 safety guards + Operator execution) | `6fe66c0` (backup) / Sprint 0.5R Round 3 HEAD | `D:\LaoBan-Backups\pre-v30-20261208-094141\laoban-v20.dump`, `media\`, `scripts\r505_consolidated\operator_session_guard.py`, `scripts\r505_consolidated\verify_disposable_media_negatives.py`, `scripts\acceptance\batch_runner.py` | Standalone Git provenance preflight (exact resolved repo root + branch + SHA + clean `--untracked-files=all`); Docker context/port precheck; exact 64-hex container ID + `laoban.s05.owner` label for all Docker ops & cleanup; timed PG17 restore; BOM-safe 32-table set & row-count parity (`contentHashParityVerified: false`); actual `batch_runner.py` verifier rejection of tamper/missing/NTFS junction | V20 fingerprint equality previously recorded (`e6e25a71...`); `operator_session_guard.py` (`23/23` unit tests + real 32-table V20 fingerprint parse PASS), `verify_disposable_media_negatives.py` (`2/2` Windows tests PASS), and isolated Windows PowerShell TCP closed-port probe (`AVAILABLE_CONNECTION_REFUSED`, `2247ms`) verified locally; live Operator execution pending Tech Lead sign-off | DevOps + Independent QA | Execute Step C on clean Operator checkout only after Tech Lead approves Round 3 safety guards |
| `OP-08` | Consolidated Local Acceptance Runner (`acceptance.ps1`) & CI Artifact Archive | **Operator / QA ONLY** (needs private source/reports + authenticated `gh`) | `BLOCKED_ENVIRONMENT` | `e421a2a` (S0.5) | `scripts\acceptance\acceptance.ps1`; CI runs `48247783427`, `48248997812`, `48258505250` | Fresh JSON output from `acceptance.ps1` (exit `3` HOLD expected until rights/QA) + archived CI artifacts with SHA-256 before 14-day expiry | Not executed on Sprint 0.5 HEAD; local workstation lacks `gh` CLI auth | Operator + Independent QA | Run Step A & Step D of §3 Operator Session Runbook |

## 3. Proposed Consolidated Operator Session Runbook (Safety Precheck + Cleanup + Expected Outputs)

> [!CAUTION]
> **Hard Safety Rules**: Never run destructive commands against the original database, original media root, or `develop`/`main`. Never publish draft `ace1789d-a392-41fe-92c2-390f039325a9` or change `rights_status` from `PENDING` to `CLEARED`. Every command below includes explicit prechecks and guaranteed `try { ... } finally { cleanup }`.

### Step A — Safety Precheck, Strict Git Provenance Guard & Read-Only `acceptance.ps1`
```powershell
$ErrorActionPreference = 'Stop'
$sessionId = Get-Date -Format 'yyyyMMdd-HHmmss'
$outDir = "D:\LaoBan-Backups\s05-operator-session-$sessionId"
if (Test-Path $outDir) { throw "Output directory already exists: $outDir" }
New-Item -ItemType Directory -Path $outDir | Out-Null

# Configurable approved provenance pins (Operator supplies Tech Lead-approved Main SHA; never hardcoded)
$ExpectedMainBranch = 'agent/sprint-0-5-design-acceptance'
$ExpectedMainSha = $env:LAOBAN_EXPECTED_MAIN_SHA
if ([string]::IsNullOrWhiteSpace($ExpectedMainSha)) {
  throw 'PRECHECK FAIL: set $env:LAOBAN_EXPECTED_MAIN_SHA to the Tech Lead-approved 40-hex commit SHA before running Step A'
}
$ExpectedQaSha = '6fe66c0ec04123bcaac7150333556d2370b56348'

# Safety precheck: JDK 21 + strict Git provenance on BOTH Main and R5-QA repositories
# Verifies repo identity, branch, exact approved SHA, non-empty SHA, zero-exit git calls, and clean `git status --porcelain`
$jdk21 = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot\bin'
if (-not (Test-Path "$jdk21\java.exe")) { throw "JDK 21 not found at $jdk21" }
$env:PATH = "$jdk21;$env:PATH"

Set-Location 'D:\Lao-Ban-Learning'
python scripts\r505_consolidated\operator_session_guard.py preflight-git `
  --main-repo 'D:\Lao-Ban-Learning' `
  --expected-main-branch $ExpectedMainBranch `
  --expected-main-sha $ExpectedMainSha `
  --qa-repo 'D:\LaoBan-R5-QA' `
  --expected-qa-sha $ExpectedQaSha `
  --output "$outDir\01-git-provenance.json"
if ($LASTEXITCODE -ne 0) {
  throw "PRECHECK FAIL: Git provenance verification failed (exit=$LASTEXITCODE); see $outDir\01-git-provenance.json"
}

@{
  timestampUtc       = (Get-Date).ToUniversalTime().ToString('o')
  expectedMainBranch = $ExpectedMainBranch
  expectedMainSha    = $ExpectedMainSha
  expectedQaSha      = $ExpectedQaSha
  javaVersion        = (& java -version 2>&1) -join "`n"
  dockerVer          = (docker --version 2>&1)
} | ConvertTo-Json -Depth 4 | Set-Content "$outDir\01-preflight.json" -Encoding UTF8

# Read-only consolidated acceptance runner (expected exit code: 3 = HOLD, 2 = FAIL)
.\scripts\acceptance\acceptance.ps1 `
  -IntegrationWorktree 'D:\LaoBan-R5-QA' `
  -Source 'D:\Lao-Ban-Learning\data-pipeline\data\raw\hanzii_hsk1.json' `
  -AudioReport 'D:\Lao-Ban-Learning\data-pipeline\.pipeline\hybrid-reports\verify-full-20261203-221501\coverage.json' `
  -CharacterReport 'D:\LaoBan-Backups\r5-acceptance-20261209-110216\r502-api-20261209-112816\verify-coverage.json' `
  -MediaRoot 'D:\LaoBan-Backups\pre-v30-20261208-094141\media' `
  -ResearchTests `
  -Output "$outDir\02-acceptance-runner.json"
$acceptanceExit = $LASTEXITCODE
"ACCEPTANCE_EXIT=$acceptanceExit" | Set-Content "$outDir\02-acceptance-exit.txt" -Encoding UTF8
if ($acceptanceExit -ne 3) {
  throw "Unexpected acceptance.ps1 exit code: $acceptanceExit (expected 3 = HOLD; 2 = FAIL)"
}
```
- **Expected output**: `01-git-provenance.json` (`passed: true`, both main and QA repos clean on exact approved SHAs/branch); `01-preflight.json`; `02-acceptance-runner.json` with `acceptance: "HOLD"`, `raw-source: PASS`, `media-bytes: PASS (5658261 B)`, `offline-archive: BLOCKED`, `ACCEPTANCE_EXIT=3` (script halts before `acceptance.ps1` on any branch/SHA/dirty-tree/git-error mismatch).

### Step B — Capture Missing R5.05 Resource Diagnostics (`BLOCKED / NOT_READY`)

> [!WARNING]
> **STATUS: `BLOCKED / NOT_READY` — NOT EXECUTABLE TODAY (3 MISSING DIAGNOSTICS ONLY).**
> - **Already captured in existing raw evidence (NO harness change or 72,000-request rerun needed)**: `MvpBenchmarkPlan.metrics` and `CatalogPerformanceBenchmark.java` already write per-sample `sqlExecutions`/`sqlSelects` and per-group `maxSqlExecutions`/`maxSqlSelects` into every raw `cell.json`. `scripts/r505_consolidated/evaluate_consolidated.py` now extracts and reconciles `maxSqlExecutions` and `maxSqlSelects` directly from archived raw cells during `workflow_dispatch`.
> - **Genuinely missing from source artifacts (3 items)**: Direct code inspection of `CatalogPerformanceBenchmark.java` and `scripts/r505/run_paired.sh` confirms the following 3 diagnostics are not emitted in `r5.mvp` mode, and modifying `backend/` or `scripts/r505/` is strictly forbidden in Sprint 0.5 / Sprint 0.5R:

**Verified harness gaps blocking Step B execution (3 items):**
1. **PG container lifecycle & `cpu.stat`**: `CatalogPerformanceBenchmark.java` starts and owns its own Testcontainers `PostgreSQLContainer` internally inside the JUnit JVM. An external shell script cannot `docker exec` a pre-named PG container, and the `r5.mvp` reporting block (`cell.json`) does not emit `/sys/fs/cgroup/cpu.stat` (`usage_usec`, `nr_throttled`, `throttled_usec`).
2. **Post-load PG recovery `memory.peak`**: In `r5.mvp` mode (`CatalogPerformanceBenchmark.java` ~line 1698), `dbMemoryPeakBytes` and `dbMemoryEvents` are read at the end of the timed workload before post-load ES rebuild/recovery transitions; there is no second cgroup read after recovery completes.
3. **Isolated forked JVM peak RSS (`VmHWM`)**: `scripts/r505/run_paired.sh` wraps `mvn` in `/usr/bin/time -v`, which records the maximum RSS of the timed Maven invocation rather than reading `/proc/self/status` (`VmHWM`) inside the forked Surefire/Spring JVM process.

**Required prerequisite to unblock Step B:**
- Tech Lead must approve a bounded diagnostic-only change to `CatalogPerformanceBenchmark.java` (and, if needed, `scripts/r505/run_paired.sh`) to emit `dbCpuStatAfterWorkload`, `dbMemoryPeakPostRecoveryBytes`, `dbMemoryEventsPostRecovery`, and `jvmVmHwmKiB` (from `/proc/self/status` inside the benchmark JVM) in `cell.json` **without changing any workload schedule, pool size, container cap, or pass/fail threshold**. Until that harness change is approved and merged, `OP-06` remains **`BLOCKED / NOT_READY`**.

### Step C — Executable Safety-Checked Disposable PG Restore, Media Tamper/Missing & Windows NTFS Junction Negative Test

> [!IMPORTANT]
> **Do not execute Step C on an Operator machine until Tech Lead reviews and approves these Round 3 safety guards.**
> This standalone procedure does **not** assume Step A ran earlier:
> 1. Verifies exact resolved repository root (`--show-toplevel`), branch, approved 40-hex SHA, and clean `git status --porcelain=v1 --untracked-files=all` on both Main and R5-QA repos (`operator_session_guard.py preflight-git`). *Operator must run on a clean checkout; never delete or auto-stage developer untracked files.*
> 2. Verifies Docker context/daemon health and name non-collision (checking `$LASTEXITCODE -eq 0`), and probes `127.0.0.1:15439` with PowerShell 5.1–tested `ConnectionRefused` handling (`.Wait(5000)` — verified on Windows at `2247ms`).
> 3. Launches disposable PG17 with unique `--label "laoban.s05.owner=$ownerLabel"`, captures the exact 64-hex `$containerId`, verifies `docker port $containerId 5432/tcp`, and uses **`$containerId` only** (never name) for `pg_isready`, `docker cp`, `pg_restore`, `psql`, and `verify-container-cleanup`.
> 4. Emits `$actualCountsFile` as BOM-free UTF-8 (while `operator_session_guard.py` reads `utf-8-sig` for PowerShell 5.1 BOM compatibility), proves **table-set and row-count parity only** (`contentHashParityVerified: false`), runs the actual `batch_runner.py` negative verifier via `verify_disposable_media_negatives.py`, and refuses to delete any container unless pre-delete `docker inspect` proves exact 64-hex ID + `laoban.s05.owner` label ownership.

```powershell
$ErrorActionPreference = 'Stop'
if (-not $sessionId) { $sessionId = Get-Date -Format 'yyyyMMdd-HHmmss' }
if (-not $outDir) {
  $outDir = "D:\LaoBan-Backups\s05-operator-session-$sessionId"
  if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir | Out-Null }
}

# Standalone Git provenance precheck (never assume Step A ran previously)
$ExpectedMainBranch = 'agent/sprint-0-5-design-acceptance'
$ExpectedMainSha = $env:LAOBAN_EXPECTED_MAIN_SHA
if ([string]::IsNullOrWhiteSpace($ExpectedMainSha)) {
  throw 'PRECHECK FAIL: set $env:LAOBAN_EXPECTED_MAIN_SHA to the Tech Lead-approved 40-hex commit SHA before running Step C'
}
$ExpectedQaSha = '6fe66c0ec04123bcaac7150333556d2370b56348'

$pgName = "laoban-s05-restore-$sessionId"
$ownerLabel = "laoban-s05-restore-$sessionId"
$pgPort = 15439
$dump = 'D:\LaoBan-Backups\pre-v30-20261208-094141\laoban-v20.dump'
$origFingerprint = 'D:\LaoBan-Backups\pre-v30-20261208-094141\original-v20-fingerprint.txt'
$srcMedia = 'D:\LaoBan-Backups\pre-v30-20261208-094141\media'
$stepCGitReport = "$outDir\03-stepc-git-provenance.json"
$actualCountsFile = "$outDir\03-actual-table-counts.txt"
$fingerprintReport = "$outDir\03-pg-fingerprint-check.json"
$restoreReport = "$outDir\03-pg-restore-report.json"
$mediaNegReport = "$outDir\04-media-negatives.json"
$cleanupReport = "$outDir\05-container-cleanup.json"

# Safety prechecks: refuse missing inputs, pre-existing outputs, unhealthy Docker context, name collision, or occupied/ambiguous port
foreach ($req in @($dump, $origFingerprint, $srcMedia)) {
  if (-not (Test-Path $req)) { throw "PRECHECK FAIL: missing required path $req" }
}
foreach ($outFile in @($stepCGitReport, $actualCountsFile, $fingerprintReport, $restoreReport, $mediaNegReport, $cleanupReport)) {
  if (Test-Path $outFile) { throw "PRECHECK FAIL: output already exists $outFile" }
}

$dockerCtx = (docker context show).Trim()
if ($LASTEXITCODE -ne 0 -or -not $dockerCtx) { throw "PRECHECK FAIL: docker context show failed (exit=$LASTEXITCODE)" }
$dockerVer = (docker info --format '{{.ServerVersion}}').Trim()
if ($LASTEXITCODE -ne 0 -or -not $dockerVer) { throw "PRECHECK FAIL: docker info failed (exit=$LASTEXITCODE)" }
$existingNames = @(docker ps -a --format '{{.Names}}')
if ($LASTEXITCODE -ne 0) { throw "PRECHECK FAIL: docker ps -a failed (exit=$LASTEXITCODE)" }
if ($existingNames -contains $pgName) {
  throw "PRECHECK FAIL: disposable container name collision: $pgName already exists"
}

$tcpCheck = New-Object System.Net.Sockets.TcpClient
try {
  $connectTask = $tcpCheck.ConnectAsync('127.0.0.1', $pgPort)
  try {
    $completed = $connectTask.Wait(5000)
    if ($completed -and $tcpCheck.Connected) {
      throw "PRECHECK FAIL: 127.0.0.1:$pgPort is already in use"
    }
    if (-not $completed) {
      throw "PRECHECK FAIL: ambiguous timeout probing 127.0.0.1:$pgPort"
    }
  } catch [System.AggregateException] {
    $sockEx = $_.Exception.InnerExceptions | Where-Object { $_ -is [System.Net.Sockets.SocketException] } | Select-Object -First 1
    if ($null -ne $sockEx -and $sockEx.SocketErrorCode -eq [System.Net.Sockets.SocketError]::ConnectionRefused) {
      # ConnectionRefused confirms port is closed/available on Windows PowerShell 5.1.
    } else {
      throw "PRECHECK FAIL: ambiguous socket error probing 127.0.0.1:${pgPort}: $($_.Exception.Message)"
    }
  }
} finally {
  $tcpCheck.Dispose()
}

Set-Location 'D:\Lao-Ban-Learning'
python scripts\r505_consolidated\operator_session_guard.py preflight-git `
  --main-repo 'D:\Lao-Ban-Learning' `
  --expected-main-branch $ExpectedMainBranch `
  --expected-main-sha $ExpectedMainSha `
  --qa-repo 'D:\LaoBan-R5-QA' `
  --expected-qa-sha $ExpectedQaSha `
  --output $stepCGitReport
if ($LASTEXITCODE -ne 0) {
  throw "PRECHECK FAIL: Step C Git provenance guard failed (exit=$LASTEXITCODE); see $stepCGitReport"
}

$containerId = $null
try {
  # 1) Start disposable PG 17 with unique ownership label, capture exact 64-hex ID, verify bind, wait pg_isready, copy dump, pg_restore INSIDE stopwatch
  $sw = [System.Diagnostics.Stopwatch]::StartNew()
  $cidRaw = (docker run -d --name $pgName `
    --label "laoban.s05.owner=$ownerLabel" `
    -e POSTGRES_DB=laoban_restore `
    -e POSTGRES_USER=laoban `
    -e POSTGRES_PASSWORD=restore_only_local `
    -p "127.0.0.1:${pgPort}:5432" `
    postgres:17).Trim()
  if ($LASTEXITCODE -ne 0 -or $cidRaw -notmatch '^[0-9a-f]{64}$') {
    throw "docker run failed or did not return a 64-hex container ID (exit=$LASTEXITCODE, out='$cidRaw')"
  }
  $containerId = $cidRaw

  $boundPort = (docker port $containerId 5432/tcp).Trim()
  if ($LASTEXITCODE -ne 0 -or $boundPort -notmatch "127\.0\.0\.1:${pgPort}") {
    throw "docker port verification failed for $containerId (exit=$LASTEXITCODE, bound='$boundPort')"
  }

  $ready = $false
  for ($i = 0; $i -lt 60; $i++) {
    docker exec $containerId pg_isready -U laoban -d laoban_restore | Out-Null
    if ($LASTEXITCODE -eq 0) { $ready = $true; break }
    Start-Sleep -Seconds 1
  }
  if (-not $ready) { throw "PG container $containerId failed pg_isready within 60s" }

  docker cp $dump "${containerId}:/tmp/laoban-v20.dump"
  if ($LASTEXITCODE -ne 0) { throw "docker cp failed with exit code $LASTEXITCODE" }

  docker exec $containerId pg_restore --no-owner --role=laoban -U laoban -d laoban_restore /tmp/laoban-v20.dump
  if ($LASTEXITCODE -ne 0) { throw "pg_restore failed with exit code $LASTEXITCODE" }
  $sw.Stop()
  $restoreSeconds = [Math]::Round($sw.Elapsed.TotalSeconds, 3)

  # 2) Dump actual restored public table names & row counts (explicit BOM-free UTF-8) and validate via operator_session_guard.py
  $tablesSql = "SELECT schemaname || '.' || tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY 1;"
  $actualTables = @(docker exec $containerId psql -U laoban -d laoban_restore -At -c $tablesSql)
  if ($LASTEXITCODE -ne 0) { throw "psql table listing failed with exit code $LASTEXITCODE" }

  $countLines = New-Object System.Collections.Generic.List[string]
  foreach ($tbl in $actualTables) {
    if (-not $tbl) { continue }
    $countOut = (docker exec $containerId psql -U laoban -d laoban_restore -At -c "SELECT count(*) FROM $tbl;").Trim()
    if ($LASTEXITCODE -ne 0) { throw "psql count failed for $tbl" }
    $countLines.Add("${tbl}|${countOut}")
  }
  $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
  [System.IO.File]::WriteAllLines($actualCountsFile, $countLines, $utf8NoBom)

  python scripts\r505_consolidated\operator_session_guard.py verify-restore-fingerprint `
    --fingerprint $origFingerprint `
    --actual-counts $actualCountsFile `
    --output $fingerprintReport
  if ($LASTEXITCODE -ne 0) {
    throw "Restored DB 32-table fingerprint verification failed (exit=$LASTEXITCODE); see $fingerprintReport"
  }

  $restorePayload = @{
    schemaVersion             = 3
    timestampUtc              = (Get-Date).ToUniversalTime().ToString('o')
    dockerContext             = $dockerCtx
    dockerServerVersion       = $dockerVer
    disposableContainerId     = $containerId
    disposableContainerName   = $pgName
    ownerLabel                = $ownerLabel
    boundPort                 = $boundPort
    restoreElapsedSeconds     = $restoreSeconds
    timingIncludes            = @('docker_run', 'docker_port', 'pg_isready', 'docker_cp', 'pg_restore')
    verificationScope         = 'TABLE_SET_AND_ROW_COUNT_PARITY_ONLY'
    contentHashParityVerified = $false
    fingerprintCheckArtifact  = $fingerprintReport
    note                      = 'Proves exact 32-table schema set and row-count parity plus structural 3-field validation of original-v20-fingerprint.txt; does NOT claim byte-exact non-empty content-hash parity.'
  } | ConvertTo-Json -Depth 4
  [System.IO.File]::WriteAllText($restoreReport, $restorePayload + "`n", $utf8NoBom)

  # 3) Disposable media 1-byte tamper, missing-file & Windows NTFS junction negative verification
  #    Invokes the ACTUAL verifier scripts/acceptance/batch_runner.py (verify_object + plain_path)
  #    inside a newly created disposable temp workspace; never mutates $srcMedia.
  python scripts\r505_consolidated\verify_disposable_media_negatives.py `
    --source-media-root $srcMedia `
    --output $mediaNegReport
  if ($LASTEXITCODE -ne 0) {
    throw "verify_disposable_media_negatives.py failed with exit code $LASTEXITCODE"
  }
} finally {
  if ($null -ne $containerId) {
    python scripts\r505_consolidated\operator_session_guard.py verify-container-cleanup `
      --container-id $containerId `
      --expected-owner-label $ownerLabel `
      --expected-container-name $pgName `
      --output $cleanupReport
    if ($LASTEXITCODE -ne 0) {
      throw "CLEANUP FAIL: owned disposable container $containerId removal could not be verified (exit=$LASTEXITCODE); see $cleanupReport"
    }
  }
}
```
- **Expected output**:
  - `03-stepc-git-provenance.json`: `passed: true`, both Main and R5-QA repos clean on exact resolved roots, branch, and approved SHAs.
  - `03-pg-fingerprint-check.json` & `03-pg-restore-report.json`: `passed: true`, `expectedTableCount: 32`, `actualTableCount: 32`, `verifiedTableCount: 32`, `verificationScope: "TABLE_SET_AND_ROW_COUNT_PARITY_ONLY"`, `contentHashParityVerified: false`, `restoreElapsedSeconds` covering `docker run` + `docker port` + `pg_isready` + `docker cp` + `pg_restore`.
  - `04-media-negatives.json`: `allPassed: true`, `disposableWorkspaceRemoved: true`, `validCopyAccepted.passed: true`, `oneByteTamperRejected.actualError: "MEDIA_HASH"`, `missingFileRejected.errorType: "FileNotFoundError"`, `reparseOrLinkRejectedByVerifier.mechanism: "WINDOWS_NTFS_JUNCTION"`, `windowsNtfsJunctionVerified: true`, `verifyObjectError: "REPARSE_POINT"`, `plainPathError: "REPARSE_POINT"`.
  - `05-container-cleanup.json`: `ownershipVerified: true`, `rmAttempted: true`, `rmExitCode: 0`, `postInspectExitCode` non-zero, `containerRemoved: true`, `cleanupVerified: true` (refuses deletion on any ID/label/name mismatch and fails the acceptance session if cleanup fails or the container remains).

### Step D — Authenticated GitHub Actions Artifact Archival (Before 14-Day Expiry)
Execute the exact `gh run download` + SHA-256 manifest script in `TASK_09_S05_EVIDENCE_PROVENANCE.md` §4 for runs `48258505250`, `48248997812`, and `48247783427`, plus trigger `workflow_dispatch` on `task09-r5-consolidated-acceptance.yml` for branch `agent/sprint-0-5-design-acceptance` to archive the hardened `v2` evaluator artifact.

## 4. Consolidated Operator Evidence Checklist (Single Session Handover)
1. `01-git-provenance.json` + `01-preflight.json` (both Main & R5-QA repos clean on exact approved branch/SHAs, OS/JDK/Docker versions, zero secrets)
2. `02-acceptance-runner.json` + `02-acceptance-exit.txt` (expected exit `3` HOLD)
3. Step B (`OP-06` missing R5.05 diagnostics): **`BLOCKED / NOT_READY`** pending Tech Lead approval of bounded diagnostic instrumentation in `CatalogPerformanceBenchmark.java` / `scripts/r505/run_paired.sh`
4. `03-stepc-git-provenance.json` + `03-pg-restore-report.json` + `03-pg-fingerprint-check.json` (timed disposable PG17 readiness + transfer + `pg_restore` + exact 32-table set & row-count parity, `contentHashParityVerified: false`) + `04-media-negatives.json` (actual `batch_runner.py` verifier rejection of 1-byte tamper, missing file, and Windows NTFS junction) + `05-container-cleanup.json` (`cleanupVerified: true`)
5. `r505-ci-archive-*/archive-sha256-manifest.json` (archived CI runs `48247783427`, `48248997812`, `48258505250`, and new Sprint 0.5R exact-head `workflow_dispatch` run)
6. Signed written clearance from Data/Legal Owner & Content/Linguistic Reviewer for `OP-03` (separate from technical operator session)
