# Task 09 final independent local QA checklist
Use Windows PowerShell; read-only checks on the original, write tests only on disposable isolated copy. Do not send credentials, private content, archive or media to public CI. Record exact design HEAD and integration SHA, OS/Java/Node/Python/DB versions, timestamp, operator, independent reviewer. Do not change feature flags, merge or publish.
## A. Source verification (design branch, repository root)
```powershell
$raw = "D:\Lao-Ban-Learning\data-pipeline\data\raw\hanzii_hsk1.json"
Get-FileHash -Algorithm SHA256 $raw
python docs/spikes/09R.01/cf07/source_audit.py $raw
node docs/spikes/09S.02/final/audit-private.mjs $raw
```
Expected SHA f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2. 504/300/828; 504 syntax parses, 14 suffix, 814 syllables. If hash differs do not force or replace source, document changed dataset.
## B. Actual media & DB (isolated copy of PR15 integration)
Use existing HYBRID_AUDIO_ACCEPTANCE_GUIDE.md, CHARACTER_PHASE_1_GUIDE.md, exact prepared/mapping/manifest/checkpoint and same level/draft. First preserve original full audio report; use fresh private output dirs for verification. Ensure quiescent scope; no upload/approval/association write just to fill missing evidence. Run full hybrid verify and character verify-coverage using existing validated arguments. Require fullAcceptance true, matching pins and before/after draft row version, exact 504/300/828, 504 default audio and 300 strokes. Read actual bytes and review rights on exact revisions; PENDING is not distribution permission. Use actual paths in next command:
```powershell
python docs/spikes/09R.01/cf07/evidence.py $raw --audio-report $audioReport --character-report $characterReport
```
If no legitimately released eligible package, record BLOCKED. Otherwise pass actual independently trusted archive SHA/release/content digest (not derived solely from suspect file):
```powershell
python docs/spikes/09R.01/cf07/evidence.py $raw --archive $zip --archive-sha256 $archiveSha --release-id $releaseId --content-digest $contentDigest
```
Exit 0 is per-check only, never GO. Rights, actual audio decoding/listening, glyph quality and edition separately reviewed.
## C. Backup & recovery
Hash backup manifest, DB dump, checkpoint and media files; preserve original, restore disposable PostgreSQL instance and separate paths, verify same counts/ids/revisions/rights/byte hashes, negative corrupted-byte and missing-file checks. Run Windows junction test on supported Windows environment. Never restore keys/grants/tokens to another device; actual learner backup remains unimplemented. Report restore provenance and actual duration, no raw secrets.
## D. Performance & security
Repeat actual cold/mixed and media authorization latency, per-request max SQL, outage sustained load and resource budget; pin workload/runner/config and exact head. No warm threshold changes. Run CF05 native matrix on real Android/iOS when signed build exists; no emulator or SDK compile counted as hardware proof. CF04 native runtime, SQLite durability, logout/account switch, reboot/time and key lifecycle. Security reviewer validates trust, rights and revocation.
## E. Independent review record
For each gate: ID, exact head, environment, expected, actual, PASS/FAIL/BLOCKED/NOT_RUN, evidence reference, reviewer, date and residual risks. D0 decision approvals recorded per DEC; D1 contract/schema/API and transaction sign-off. No forced PASS or waiver. Actual approved data differs from initial baseline: stop and explicitly rebaseline denominator. Affected gates HOLD until accepted.

## F. Final freeze review handoff (2026-12-08)
See [freeze review](TASK_09_FINAL_CONSOLIDATED_ACCEPTANCE_DESIGN_FREEZE.md). R1–R3 historical CI is not actual local evidence. Use separate design and integration checkout; the example design pin before this handoff is 197aa3846c10761e1372e8df0af9cd9bf038ace8; use the actual new handoff HEAD after checking it against PR16. Integration pin 5f6b862aa961df7717cbb3747ba3cda89970f56f. Check both tracked-clean; do not change existing worktree or environment. Example for a fresh isolated path, from an existing clone:
```powershell
git fetch origin
git worktree add --detach D:\LaoBan-integration-QA 5f6b862aa961df7717cbb3747ba3cda89970f56f
# from design checkout, set paths from actual private evidence (not examples)
$integrationPath = 'D:\LaoBan-integration-QA'
.\scripts\acceptance\acceptance.ps1 -IntegrationWorktree $integrationPath -Source $raw -AudioReport $audioReport -CharacterReport $characterReport -MediaRoot $mediaRoot -ResearchTests -Output "$env:TEMP\laoban-acceptance-freeze-01.json"
$LASTEXITCODE
```
Exit 3 HOLD is expected even if available checks pass; 2 failure. Missing files are BLOCKED, not invented. Use unique output filename. Do not run with placeholder variables until actual inputs known. Archive flags as README. Independent reviewer signs only observed evidence. Native build evidence remains NOT_RUN, gate policy amendment proposed not approved.

## G. Authorized reconciliation — 2026-12-08
Merge commit `9033adf154836ede78778138292219154ed150ee` includes exact PR15 pin; use current verified PR16 HEAD for the design worktree. Topology PASS is ancestry only. All original gates and independent acceptance remain HOLD. Do not reset or switch the existing local working copy; use a second detached design worktree if needed. Local runner remains read-only, exit 3 HOLD. Never use production data for restore or destructive tests.
