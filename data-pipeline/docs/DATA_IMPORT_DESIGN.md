# Data import pipeline — DP-01 to DP-12

Baseline develop 368d246. Python 3.11+, JSON, HTTPX, jsonschema, SQLite checkpoint.
Local/test only. No direct PostgreSQL access, role elevation, media, crawler or publish.
Task 03 extends this baseline with optional sourceId and immutable source mapping;
see docs/database/SOURCE_ID_MAPPING.md. Existing checkpoints remain readable.
Use synthetic fixtures; private source datasets and artifacts ignored by Git.

## Contracts and safety

Raw JSON array: source id, hanzi, pinyin, meaning_vi, optional meaning_en.
Preserve source row locally and send source ID on new imports. NFC, strip/collapse whitespace; replace meaning
line breaks with separators, reject other control characters; preserve tones.
Exact duplicate candidates block; same Hanzi with different readings is allowed.
Topic mapping is explicit operator-reviewed source ID to codes, not AI guesses.
Missing classification is a warning, not fabricated topic. Extract Han characters
and positions, not invented readings or stroke counts.

Prepared JSON has version, source hash, records and diagnostics. Export artifacts
remain private. Build requests from the shared content-import.schema.json.
Only CREATE_ONLY. Maximum 1000 items and 5 MiB UTF-8 per batch.
Sequential validate/apply, because each batch changes draft version.
All-or-nothing per batch only. No silent skips or merge.

## Execution

Explicit source name and license reference are required; operator is responsible
for permission. Dry run is offline and creates no remote jobs.
Authenticate via existing ADMIN login, verify /me and level/draft. Local HTTP
loopback only; credentials in environment or interactive getpass, never persisted.
Submit exact immutable bytes with a UUID Idempotency-Key. Persist bytes/key before
sending; reconcile ambiguous POST using server state. Checkpoint binds server,
actor, level/draft, payload hash. Resume never replays a completed batch.
Validate and inspect diagnostics, require explicit Apply approval for each batch.
Poll boundedly; no fabricated progress, no blind retry after unknown outcomes.
Failed jobs require operator action; retry only after checking eligibility.
SQLite single-run locking; do not share checkpoint between simultaneous clients.

## Test plan

Reader/normalizer/dedup/topic/character/schema/batch unit tests, mock HTTP client
and full workflow tests, crash/resume/idempotency tests. Real backend UAT with
disposable local database and synthetic dataset; report independently of mocks.
Ruff lint and format checks in CI, existing workspace jobs unchanged.
