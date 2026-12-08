# R4 — Final performance remediation and consolidated gate resolution

2026-12-08 | Candidate implementation; **HOLD**. This is author evidence, not independent acceptance.

## Exact baseline and observations

- Design baseline b6cb7ac3ec88049b0984ca310bb6d62e2254c78e; runtime 5f6b862aa961df7717cbb3747ba3cda89970f56f. [FULL run](https://github.com/WangJung14/lao-ban-learning/actions/runs/47968381953), actual artifact 16132415593 inspected. 101 rows, pool 5, 17/17 workflows success, evaluator HOLD with two failures.
- 20-worker unscoped PG globalSearch P95/P99 (ms): 504 = 89.755165/121.294464, 10k = 895.525959/1208.66077, 50k = 2641.074912/3731.442529. ES P95 53.618302/63.200909/59.798546. Both failed rows P95; no threshold change. Synthetic production-profile benchmark fixture has exactly one visible managed release, not a multi-release performance claim.
- Operator live HSK1 on isolated restored V30: 32/32 table fingerprints after restore, 10/10 protected content tables after upgrade, V21–30 success, 794 copied files, report-pinned 791 objects/5,658,261 bytes, public API smoke 4/4. Full authenticated verifier: 504 words, 300 character metadata/strokes, 828 links; 461 native and 43 TTS default audio; completed/scopePassed/fullAcceptance/backendCoverageAgrees true; failures empty, 8,667 requests in 102.806s. No raw evidence uploaded; operator log, not independent reproduction. Database origin remains V20. Eligible archive zero; rights PENDING. No password reset performed.

## Runtime changes and tests

- Narrow unscoped SQL only when the current read-only repeatable-read snapshot has exactly one visible release and no topic filter. Existing projection preflight runs first for the original scope; live singleton proof reads all visible releases, not just those with a healthy index. Existing bounded managed cache and exact rank/count query reused; legacy cannot reuse managed pages. Multi-release/topic/non-RR paths preserve original algorithm. Rights/retirement changes checked on every request, no cached visibility; no migration, no Redis or new dependency.
- Configurable nonblocking expensive SQL/cache-miss admission: SEARCH_SQL_MAX_COLD_IN_FLIGHT (0 default disabled, 1–64 valid). Candidate test limit 2, pool 5. Excess returns existing 503 RELEASE_UNAVAILABLE; no fake empty results. Permit released even on exception. Cache hits do not acquire permits. Admission occurs after transaction/visibility metadata acquisition, so it does not bound all connection acquisition or all SQL; no queue, distributed bulkhead or approved overload budget claimed. Do not enable in production until reviewed.
- Unit concurrency/release/error/config tests; real PostgreSQL regression proves global/scoped parity, cache reuse, multiple visible releases, revocation and empty scope. Original full benchmark evaluator untouched (101 rows, original targets); run full exact-head project, offline and paired performance workflows.
- Separate R4 mixed HTTP experiment uses production-shaped synthetic 10k/50k singleton fixtures, actual ES generation deletion and rebuild, 5 synchronized waves of 20 requests: 16 unique cold global pages, 2 warmed global, 2 detail. Verifies exact stable IDs, totals, pinned revision and release, explicit 503 only on cold requests, recovery, per-class all-attempt p95 and counts, aggregate SQL, pool and CPU/memory. No warm-up for unique cold pages. This is bounded fault injection, not a sustained multi-release or production device SLO; no per-request maximum SQL measured. Rejection is recorded, never counted as a success in original acceptance. Artifacts and exact-head results required before disposition changes.

## Findings reconciliation (author review; original audit severity unchanged)

| Finding | Disposition | Remaining acceptance evidence |
|---|---|---|
| QA09-01 | RESEARCH_PASS | actual issuer/native boundary/security review |
| QA09-02 | RESEARCH_PASS | eligible real package, registry and device resources |
| QA09-03 | RESEARCH_PASS | actual registered HTTP response/independent review |
| QA09-04 | RESEARCH_PASS | persisted response producer/independent review |
| QA09-05 | RESEARCH_PASS | actual producer/independent review |
| QA09-06 | PARTIAL | actual Catalog and Learning ledger integrated, canonical pins, transactional approval |
| QA09-07 | PARTIAL | complete writer graph, approved scoped duties, least privilege |
| QA09-08 | PARTIAL, operator evidence improved | prior combined CI, actual HSK1 and migration now supported; R4 exact-head regression, independent review |
| QA09-09 | PARTIAL, candidate runtime fix | exact-head original full benchmark, cold mixed results, sustained multi-release/outage, max per-request SQL, resource and SLO decisions |
| QA09-10 | PARTIAL, technical dataset verified | independent language/sense/pinyin/NFC/collision and rights review, no manufactured clearances |
| QA09-11 | PARTIAL, logical DB and referenced media restore supported | full native learner/FSRS history, KDF review, recovery negatives, NFR015 |
| QA09-12 | PARTIAL | real native trust/issuer/keys/atomic anchor, independent review |

## Consolidated gate decision proposal (not approved)

D0, D1, G-INTEGRATION, G-CORE, G-QUIZ, G-MEM, G-SECURITY, G-RECOVERY, G-RESOURCE remain HOLD. Original G-MEDIA/G-STROKE/G-ASSESS/G-SCOPE and applicable prerequisites remain binding. No accepted gate transition.

- Resolve baseline now: exact R4 regression and performance, per-request SQL, least privilege, content/rights and real eligible archive when lawful, independent review of local evidence. Distinguish an unavailable archive from a passing archive.
- D0/D1 review decisions now: approve scoped duties and writer lock graph, canonical digest and approval contracts, scheduler compatibility/learned predicate, hardware trust and issuer lifecycle, backup KDF and history framing, explicit resource budgets.
- Proposed phase split for new implementation only: PO/TL/QA may approve a written task-specific amendment mapping contract/design entry evidence to later native/runtime release evidence. No silent waiver, no retroactive downgrade of Task08/08B baseline, no weakening production release criteria. Keep 09E.02 blocked under existing G-INTEGRATION/G-CORE/G-MEM plus original D0/D1; 09K.02/09M.02/09F.01/09H.01 blocked per original dependency graph.
- Independent reviewer must record exact SHA and evidence, outcomes PASS/FAIL/BLOCKED/NOT_RUN, identity/date and residual risk. Author cannot sign for QA. Gamification remains deferred.

No develop merge, original DB modification, production activation or final freeze. The new branch changes runtime compared with previously pinned 5f6b862; the earlier exact runtime parity and local report are historical evidence, not proof of a new integration pin. Reconcile only after new CI and approved scope.
