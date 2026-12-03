# Task 06 — QA follow-up

Audit baseline: `6cd0f3bfa3c4bbd4ee096e2d79821c517ff0bf81`.
Independent QA report provided by the operator on 2026-12-03:
131 backend tests passed on Windows; 112 Python tests passed; 20 independent
checks passed, 1 informational probe, 5 benchmarks. No Critical/High blockers.
The original Linux CI run 47127709156 passed all four jobs (backend: 131
tests counted, 1 skipped; real backend and hybrid smokes passed).
The operator reported actual HSK1 full acceptance: 504 default recordings
(461 native / 43 TTS). This is technical acceptance, not individual
linguistic or legal certification.

## Remediation scope

| Finding | Resolution / follow-up |
|---|---|
| HYBRID-QA-001 | Field-specific validation, checkpoint diagnostics, HTTP method/path without query/body/tokens, source ID in upload failure log. |
| HYBRID-QA-002 | Per-invocation partial review/association results; durable checkpoint remains authoritative for replay. |
| HYBRID-QA-003 | Align workflow/association/migration documentation with implementation. |
| HYBRID-QA-004 | Deferred optimization; see below. |

Do not treat remediation as independently verified until targeted tests and
CI on the final commit are recorded. Existing real data and checkpoint must
not be modified by QA. Hard process termination cannot guarantee report
emission, and reports do not replace the durable checkpoint.

## Technical debt — Dictionary-scale validation (HYBRID-QA-004)

QA measured 25 unique synthetic clips at 7.11 s, approximately 284.6 ms/clip
for actual FFprobe/FFmpeg validation on Windows 11. Extrapolation is about
47.4 minutes for 10,000 clips per command, not a measured full-scale decode.
The 10,000-item benchmark (mock decoder, real SHA-256/path checks) was
56.57 s, and SQLite bind was 0.50 s. No performance SLA has been approved.
Current manifest limit is 10,000 items; larger Dictionary imports must partition.

Before Dictionary expansion, design a bounded validation cache keyed by
verified content digest, size, decoder version and validation policy version.
Retain ordinary-path checks and fresh byte hashing, revalidate on any mismatch,
never trust unverified cached paths, and invalidate on tool/policy changes.
Benchmark cold/warm runs and corruption, cache tampering, concurrent file
mutation and interrupted run scenarios. Keep technical validation separate
from pronunciation approval. No caching implementation in Task 06.

## CI-discovered concurrency regression gate

Run 47154273053 at `4c77bc0` failed in MediaConcurrencyAuditTest during
completion of distinct uploads containing identical PNG bytes. PostgreSQL
reported a conflict on the generated storage_key unique index, which was
not covered by the targeted ON CONFLICT(format,sha256) clause. The fix
handles all unique-index conflicts without modifying immutable object rows;
completion still resolves and validates the exact canonical object and fails
closed if absent. Regression coverage repeats the real concurrent completion
scenario over eight fresh digests and checks that unrelated primary-key
collisions cannot resolve to an unrelated object. No migration or real data
changes. Merge remains gated on fresh CI results.
