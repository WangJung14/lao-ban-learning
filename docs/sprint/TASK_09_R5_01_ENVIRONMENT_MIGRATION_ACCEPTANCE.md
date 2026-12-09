# R5.01 — Real HSK1 Environment, Integration Baseline & Migration Acceptance

Date: 2026-12-09. Status: preparation implemented; synthetic CI pending; real local acceptance NOT_RUN. PO approval received in chat on 2026-12-09: DEC-R4C-01, DEC-R4C-02, DEC-R4C-03, DEC-R4C-04 all approved; instruction to continue R5.01. Approved limited HSK1 MVP evaluation, 5 sustained / 10 burst clients, existing references and two profiles, technical debt ledger. Cold successful/all-attempt latency budget must be agreed before R5.05. Not approval to publish, enable runtime flags, waive 50K, or merge. Independent QA still required.

## Integration baseline

PR23 pre-task head `121283c801bc5eaab6896f08dfecea863859cf12`, draft, base PR22 `7c78e108d2b875c422e72eb66c882e8c0dd56ace`, develop `9aa59488d723a5b4ea44092354fe588de4fd8b43` (previous R4 lineage; recheck at final integration). Project run 48216509464 success; fairness run 48216509461 all six pairs and evaluator success. Evaluator job 148010211284: exact SHA `121283c801bc5eaab6896f08dfecea863859cf12`, evidenceValid true, screeningCandidate null, worst aggregate/segment OFF 8.75%/31.67%, ON 8.65%/29.58%. Both fail per-segment gate. Fair OFF remains HSK1 candidate, not a performance winner of every repetition. 50K HOLD. No new tuning.

Repository review: Java 21, Spring Boot 3.5.16, PostgreSQL 17, ES image 8.19.26 in existing CI. Migrations V1–V30: 29 SQL files and Java V27 with explicit checksum 27002. Local/test profiles include both classpath:db/migration and classpath:db/demo; demo data is independently authored and is NOT the HSK1 corpus. Never count whole DB words/characters as actual HSK1 or remove demo history to obtain coverage. Existing Docker Compose only runs PG/mailpit/backend and forwards limited env; does not start Elasticsearch or pass R4 search flags automatically. Do not assume changing deploy/.env enables them.

## Automated baseline (synthetic only)

Extend DatabaseMigrationCompatibilityTest: empty disposable PG17, versioned migrations only, exact successful versions 1–30, V27 checksum, offline tables/views, no demo releases/words, Flyway validate, restart-equivalent migrate no-op. Separate synthetic legacy fixture through V7 then V29; snapshot version history plus word/release/link/user rows, V29->V30 exactly one migration, compare unchanged snapshots, validate/no-op, offline schema empty. Existing V7/V19/V20 and other regressions retained. No modification to migration scripts or runtime code. These tests do not validate a backup of real HSK1.

Enable existing FULL Search and 08B offline workflows on PR23 branch; original tests and thresholds unchanged. Existing Project CI executes new migration tests and pipeline/admin/mobile checks. Fairness workflow may retrigger automatically; not a new optimization. Remaining exact-head mixed/resource/window/flight/diverse workflow coverage must be arranged for integrated acceptance, not declared PASS. Parent FULL 48210190213 was still active at inspection. No previous SHA evidence relabeled.

## Local runbook — phase A read-only inventory (operator on Windows)

Use PowerShell. The existing workspace and containers belong to the operator. Do not reset/switch it, stop services, start candidate, restore or write DB until inventory and source/target separation reviewed. Example read-only commands, output sanitized before sharing:

```powershell
Set-Location 'D:\LaoBan-integration-QA'
git rev-parse HEAD
git status --short
git worktree list
docker ps --format '{{.Names}} | {{.Image}} | {{.Ports}}'
docker volume ls --format '{{.Name}}'
java -version
mvn -version
```

If path not present, stop and report actual path; do not create or replace it. Do not share .env, docker inspect Env, passwords, JWT/OTP keys, private raw source, user records, local archive or unredacted dump. If no live database container, report BLOCKED. Identify actual source database, server version, mount names and backup owner privately. Record SHA of approved source manifest, existing Task06 coverage and Task07 report, original media root/checkpoint paths and hashes; no assumption previous coverage is current. Verify free disk space for two isolated DB copies and media backup.

## Local runbook — phase B restore isolation (after inventory review)

Preserve original HSK1 database, private media and checkpoints. Quiesce source writers for consistent DB/media backup; use pg_dump custom format from compatible PG17 tools, copy exact media bytes into new private root, calculate hashes and verify backup. Restore to a newly named, disposable PG17 instance/volume and separate directory; no reuse of original bind mount or production credentials. Verify restored database identity, version, exact source digest, schema history and scoped row/ID/revision/right hashes against source. Keep one untouched restore as control. Backup/restore commands depend on actual container/database and media layout; derive after inventory rather than invent passwords, ports or names. Never run Flyway clean/repair, docker compose down -v, git reset --hard or deletion as migration remediation.

New exact-candidate detached worktree in a new path only after confirming unused destination and SHA from PR23; original untouched. For fresh-schema control use versioned-only migration location; for restored local DB with recorded repeatables keep compatible original location history and distinguish demo via release/level IDs. Never suppress a missing/changed migration to pass validation. Check Flyway schema history (version, type, script, checksum, success), current schema/search_path, PostgreSQL version and expected migration set; V27 Java checksum 27002. Record before/after snapshots and compare stable IDs/revisions/link mappings/rights/default media. If already V30, validation and no-op are required; that is not evidence of an actual V29->V30 real-data upgrade. Restore a genuinely approved earlier backup if available; otherwise report upgrade NOT_RUN/BLOCKED and retain synthetic proof separately.

Boot candidate against restored copy only (local/test, loopback, explicit test DB/media paths, feature flags default off at first); prove actual connection target and storage path before starting. Run existing health endpoint /actuator/health, catalogue read smoke and denied offline route while disabled; never accidentally expose demo or restricted content. Record effective flags (nonsecret), startup and Flyway logs, health/HTTP outcomes and before/after counts. ES and optional offline enabled only in later isolated tests with approved rights and profiles. No publication/approval on the original. Do not add demo data to the real HSK1 denominator.

## R5.01 gate checklist

| Case | Expected | Current |
|---|---|---|
| R501-01 PO approval + candidate lineage | recorded exact decision and review base | PO APPROVED; final lineage recheck pending |
| R501-02 fresh PG17 versioned schema | V1–30, V27 checksum, validate/no-op, no demo | implemented synthetic test, CI pending |
| R501-03 upgrade V29->V30 fixture | exactly one migration, preserved history and pinned rows | implemented synthetic test, CI pending |
| R501-04 exact-head Project/FULL/offline | existing gate results on candidate SHA | pending |
| R501-05 actual source inventory + backup provenance | private hashes and separate control/target | BLOCKED awaiting operator |
| R501-06 actual restore/migration | scope-preserving upgrade or validated no-op; no data loss | NOT_RUN |
| R501-07 candidate startup/readiness and security smoke | healthy, expected read/deny behavior, verified isolated DB/media | NOT_RUN |
| R501-08 independent acceptance | QA verifies raw evidence and explicit scope | HOLD |

Do not proceed to data writes or R5.02 final acceptance until real environment is safely established and R5.01 blockers recorded. Existing consolidated 50K checker remains unchanged; no automatic PASS. Technical debt and all production/merge gates remain HOLD. No secrets or actual HSK1 data in GitHub.
