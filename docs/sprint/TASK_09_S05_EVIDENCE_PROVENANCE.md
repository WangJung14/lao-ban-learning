# Task 09 Sprint 0.5 (WP0) — Evidence Provenance & Artifact Archive Ledger

Date: 2026-12-09 | **Branch:** `agent/sprint-0-5-design-acceptance` | **Baseline:** `f965c1f2139c9298eb11455a009d955a4b49897d` | **Handover HEAD at WP0 start:** `e421a2ad141c1a958405d62b5aafd699b89f560a`

- Machine-readable manifest: [TASK_09_S05_ARTIFACT_MANIFEST.json](TASK_09_S05_ARTIFACT_MANIFEST.json)

## 1. Git Preflight & Lineage Verification

| Check | Expected | Observed | Status |
|---|---|---|---|
| Active branch | `agent/sprint-0-5-design-acceptance` | `agent/sprint-0-5-design-acceptance` tracking `origin/agent/sprint-0-5-design-acceptance` | **PASS** |
| Baseline ancestry | `f965c1f2139c9298eb11455a009d955a4b49897d` ancestor of HEAD | `git merge-base --is-ancestor f965c1f... HEAD` exited `0` (`True`) | **PASS** |
| Benchmark source ancestry | `d23391839ed0618ef42db33aac54b65cdcacec60` and `43354ed5261d50e4fc177149889213efe303617c` ancestors of HEAD | Verified via git ancestry | **PASS** |
| Pre-edit diff (`f965c1f..e421a2a`) | DEC-WF-04 Sprint 0.5 planning docs only | 4 files changed (`AGENT_DELIVERY_STATUS.md`, `AGENT_EXECUTION.md`, `AGENT_MASTER_SPRINT_PLAN.md`, `TASK_09_SPRINT_0_5_DESIGN_ACCEPTANCE_PLAN.md`), 0 runtime/schema/API changes | **PASS** |
| Tracked working tree | Clean before edits | Clean tracked tree (2 pre-existing untracked files from 2026-12-04 `data-pipeline/review_strokes*.py` left untouched) | **PASS** |
| Local QA checkout (`D:\LaoBan-R5-QA`) | PR #23 runtime parent `6fe66c0ec04123bcaac7150333556d2370b56348` | Verified clean at `6fe66c0ec04123bcaac7150333556d2370b56348` | **PASS** |

## 2. GitHub Actions CI Evidence Provenance (R505 Benchmark Chain)

| Run ID | Workflow | Head SHA | Attempt | Status / Conclusion | Verified Artifacts | Local Download Status |
|---|---|---|---:|---|---|---|
| [48247783427](https://github.com/WangJung14/lao-ban-learning/actions/runs/48247783427) | `Task 09 R5 MVP benchmark harness` | `d23391839ed0618ef42db33aac54b65cdcacec60` | `1` | `completed / success` | `r505-healthy-verdict` (`16258765228`), `r505-fault-verdict` (`16259375418`), + 30 paired full-cell directories (`r505-healthy-full-{5,10}-round-{1,2,3}` + `r505-fault-{missing,transport,slow,recovery}-{5,10}-round-{1,2,3}`, verified non-expired and exact 30 pairs inside CI runs `48257228352` and `48258505250`) | **`NOT_VERIFIED_LOCAL_AUTH_REQUIRED`** (local workstation has no `gh` CLI / `GITHUB_TOKEN`; unauthenticated GitHub REST API also rate-limited until `16:06:34+07:00`, so per-artifact raw ZIP SHA-256 and `expires_at` timestamps could not be pulled locally — verified inside authenticated CI runs `48257228352` & `48258505250`) |
| [48248997812](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812) | `Task 09 R5 resource consumption evidence` | `43354ed5261d50e4fc177149889213efe303617c` | `1` | `completed / success` (job [148114498263](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812/job/148114498263)) | `r505-resource-verdict` (verified non-expired and exact `sourceSha=d233918` / `sourceRunId=48247783427` inside CI runs `48257228352` and `48258505250`) | **`NOT_VERIFIED_LOCAL_AUTH_REQUIRED`** |
| [48257228352](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352) | `Task 09 R5 consolidated synthetic MVP verdict` | `71f062ea4cf8ccca28a7dea316ba62cb71e4cbb4` | `1` | `completed / success` (jobs `148141845954`, `148141914605`) | `r505-consolidated-verdict` (`16261243380`, `18,292` B, `expired=false`) | **`NOT_VERIFIED_LOCAL_AUTH_REQUIRED`** |
| [48258505250](https://github.com/WangJung14/lao-ban-learning/actions/runs/48258505250) | `Task 09 R5 consolidated synthetic MVP verdict` | `f965c1f2139c9298eb11455a009d955a4b49897d` | `1` | `completed / success` (jobs `148146105901`, `148146199179`) | `r505-consolidated-verdict` (`16262665740`, `18,292` B, `expired=false`) | **`NOT_VERIFIED_LOCAL_AUTH_REQUIRED`** |

> [!WARNING]
> **Retention & Local Archival Gap (`BLOCKED_ENVIRONMENT` — requires authenticated `gh` / GitHub user)**: All GitHub Actions artifacts carry a **14-day retention window** (`retention-days: 14`). Because this workstation has neither `gh` CLI nor `GITHUB_TOKEN`, downloading the raw `.zip` archives and recording their local archive SHA-256 checksums into restricted storage could not be executed locally. No raw metrics or archive SHA-256 hashes have been invented or copied from memory. Operator / QA must execute the archival command in §4 before `2026-12-23`.

## 3. Local Backup & R5.01–R5.04 Evidence Provenance (Directly Hashed Read-Only on Disk)

All 22 local files below were directly accessed read-only on `D:\LaoBan-Backups\` and hashed with SHA-256 (zero private raw corpus, media bytes, or credentials uploaded to Git). Full structured entries are stored in [TASK_09_S05_ARTIFACT_MANIFEST.json](TASK_09_S05_ARTIFACT_MANIFEST.json):

- `pre-v30-20261208-094141`: `original-v20-fingerprint.txt` == `restored-v20-fingerprint.txt` (`3,017` B, `e6e25a71a7aa7bc12b7b681bd4ae9f0bb80d29c1ca58f423156c996f94ccbc68`), `media-verification.json` (`5,486` B, `b334a300594fa19a84d6c4c451c21c58728c90c5efebbf2f2851a41171281ca6`).
- `r5-acceptance-20261209-110216`: `before-migration.txt` == `after-migration.txt` (`941` B, `9e70ba1287c213ed134b26ab65a2e5ef4dc08f8bb21a850d69ff68bb4e947288`), `r501-backend-startup.log` (`5,653` B, `f1e96f88...`), `r502-db-coverage.txt` (`497` B, `86de1e92...`), `r502-input-inventory.csv` (`600` B, `52850201...`), `r502-media-integrity.csv` (`85,610` B, `c5fcabe6...`), `r502-semantic-integrity.txt` (`167` B, `a9bc598a...`), `r502-api-20261209-112816/verify-coverage.json` (`315,566` B, `4ee47a68...`), `r503-release-validation.json` (`22,610` B, `de139e20...`), `r503-rights-inventory.txt` (`2,055` B, `ae5aa96d...`), `r503-public-isolation.json` (`439,939` B, `f2dbca97...`), `r503-public-isolation-v2.json` (`439,927` B, `50a9d058...`), `r503-public-isolation-unscoped.json` (`387,666` B, `4f1b25e5...`), `r503-search-consolidated.json` (`165,507` B, `a88af199...`), `r503-elasticsearch-integration.log` (`27,344` B, `9abe868b...`), `r504-offline-integration.log` (`63,748` B, `93f806b2...`), `r504-synthetic-package.zip` (`3,182` B, `312bb5f8...`), `r504-zip-verification.json` (`452` B, `c2f19cc1...`), `r504-real-media-size.txt` (`474` B, `7723e8a2...`).

## 4. Authenticated Operator / QA Archival Command (Before 14-Day Expiry)

```powershell
$archiveDir = "D:\LaoBan-Backups\r505-ci-archive-$(Get-Date -Format 'yyyyMMdd-HHmmss')"
New-Item -ItemType Directory -Path $archiveDir -Force | Out-Null

gh run download 48258505250 --repo WangJung14/lao-ban-learning --name r505-consolidated-verdict --dir "$archiveDir\48258505250-consolidated"
gh run download 48248997812 --repo WangJung14/lao-ban-learning --name r505-resource-verdict --dir "$archiveDir\48248997812-resource"
gh run download 48247783427 --repo WangJung14/lao-ban-learning --dir "$archiveDir\48247783427-source"

Get-ChildItem -Recurse -File $archiveDir | ForEach-Object {
  $h = Get-FileHash -Algorithm SHA256 $_.FullName
  [pscustomobject]@{ RelativePath = $_.FullName.Substring($archiveDir.Length + 1); Bytes = $_.Length; Sha256 = $h.Hash.ToLowerInvariant() }
} | ConvertTo-Json -Depth 3 | Set-Content "$archiveDir\archive-sha256-manifest.json" -Encoding UTF8
```
