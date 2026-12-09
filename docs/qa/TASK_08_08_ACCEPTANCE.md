# Task 08.08 — QA acceptance and traceability

Date: 2026-12-04. PR #14, base develop `9aa59488`. Code candidate `74398e1`. This is implementer QA, not independent approval. Test fixtures only; no operator database migration, real HSK publication, rights approval or production deployment.

## New regression coverage

- T0801: separate authenticated admins submit the same valid publish request from two executor threads behind a start barrier. Expect exactly one HTTP 200, one 409, one published release and one publication audit. Bounded waits; executor cleaned up in finally.
- T0803: test-local PostgreSQL trigger rejects only the selected target activation, and verifies the previous release is already RETIRED inside the failing transaction. Verify old release stays PUBLISHED and guest-visible; target stays DRAFT, no seal/level snapshot or success audit, managed draft remains open. Drop trigger/function in finally; retry normal publication.
- T0810: actual import submit, validate, apply and claim; queued and processing states change validation evidence, invalidate the earlier digest (409), and block publication with current invalid evidence (422). Terminate synthetic claim explicitly without executing vocabulary writes. Verify the original validation digest is recovered. Race a validated import's apply request against publish using two authenticated actors. Allow only mutually exclusive outcomes (apply 202/publish 409, or publish 200/apply 404); confirm committedItems=0 and retain/cancel job history. Does not yet execute an overlapping worker's successful vocabulary write transaction.
- T0817: reject empty keyword, invalid type, oversized page size, negative page, malformed release UUID; valid nonexistent level yields empty results.
- T0822: move only the temporary fixture audio object aside; both ordinary and conditional GET must return 503, word detail must remain readable; restore bytes in finally and verify playback. Unknown asset conditional GET returns 404.
- T0825: direct DELETE attempts on six sealed membership/snapshot/history tables must fail in PostgreSQL and retain rows.
- T0824: assert no publication audit after forced failure and exactly one success audit after competing publish.

All new scenarios live in `MediaUploadApiTest.managedPublishDictionaryMediaRollbackAndRevocation` and its helpers. This extends an existing JUnit test method; do not infer new coverage from total method count alone. No production Java classes or migrations changed in this QA follow-up.

## Execution evidence

| Code | Evidence | Result |
|---|---|---|
| a176713 | [CI](https://github.com/WangJung14/lao-ban-learning/actions/runs/47357752906) | Historical 4/4 successful; before new tests |
| 2d37339 | [CI](https://github.com/WangJung14/lao-ban-learning/actions/runs/47359161918) | Backend formatter download HTTP 429; no Maven execution |
| 98bc4fd, c817849, 3b0d232 | CI formatter output | Formatting differences surfaced; Maven not executed |
| 7b24806 | [CI](https://github.com/WangJung14/lao-ban-learning/actions/runs/47360340063) | Formatting and non-backend jobs successful when inspected; Maven still running then |
| 74398e1 | Candidate with extra negative tests and formatter fixes | Exact-head CI evidence required, not claimed |

Formatter version remains 1.25.2, AOSP. Primary Maven download has a pinned upstream GitHub release fallback and diagnostic diff, no source rewrite in CI. Final review must verify exact candidate/head rather than treat historical successes as acceptance.

## Traceability matrix

Legend: **Covered** = matching assertions exist in source; still requires exact-head successful execution. **Partial** = some scenario assertions exist, listed gaps remain. **Open** = no adequate acceptance evidence. No row means final PASS until run evidence is attached.

| ID | Coverage | Evidence and remaining gap |
|---|---|---|
| T0801 | Covered | MediaUploadApiTest concurrent publish, status and audit assertions |
| T0802 | Partial | Synthetic level name freeze; expand independent word/topic/character draft-edit matrix |
| T0803 | Covered | Forced PostgreSQL activation failure and rollback state assertions |
| T0804 | Partial | Stale validation, rights and draft version assertions; full concurrent asset decision matrix open |
| T0805 | Covered | ReleaseValidationTest invalid positions/conflicting revisions and repeated Han; synthetic E2E |
| T0806 | Partial | ReleaseValidationTest pending rights/hash and E2E rights revocation; enumerate all missing default audio/stroke cases |
| T0807 | Partial | Digest-binding unit tests and stale validation; explicit content-edit + old attestation reuse E2E still needed |
| T0808 | Covered | Synthetic publish two releases, rollback restores original public level |
| T0809 | Partial | Revoked asset rejects rollback; foreign-level and missing-byte rollback matrix open |
| T0810 | Partial | Actual queued/claimed import gates and apply-vs-publish race; overlapping successful worker execute transaction still open |
| T0811 | Covered | CatalogReleaseFoundationMigrationTest V20 history upgrade, draft uniqueness; synthetic draft inheritance |
| T0812 | Partial | Migration compatibility and legacy contract assertions; repeated seed/legacy adoption policy open |
| T0813 | Partial | Draft-hidden and rights-revocation E2E; unknown legacy comprehensive fixture open |
| T0814 | Partial | Exact release scope and retired scope rejection; cross-level different revision identity test open |
| T0815 | Partial | Repeated Han positions/readings; polyphone, erhua and optional field matrix open |
| T0816 | Partial | DictionaryRankingTest umlaut, numbered/marked pinyin, traditional and Vietnamese; broader ranked fixture open |
| T0817 | Partial | Invalid search request assertions; literal wildcard/injection/control characters matrix open |
| T0818 | Open | Three-page equal-score ordering and cross-release dedup count evidence |
| T0819 | Partial | Reverse repeated occurrences and topic/release filter; cross-revision dedup matrix open |
| T0820 | Covered | Real synthetic bytes, MIME and ETag/304 assertions |
| T0821 | Partial | Draft, revoked, unknown conditional 404; archived/rejected/pending/retired-only matrix open |
| T0822 | Covered | Missing temporary object, conditional 503 and word detail availability; full storage outage separate |
| T0823 | Partial | Admin versus USER, guest visibility; inactive token and production profile route matrix open |
| T0824 | Partial | Exact success publication audit/no audit on failure; actor/reason/correlation/secret exposure matrix open |
| T0825 | Partial | Six direct DELETE guards; explicit UPDATE/INSERT/membership relocation and append-only decision matrix open |
| T0826 | Open | Benchmark harness only; measured 504/10k/50k, SQL counts and p95/p99 required |
| T0827 | Open | Optimized verifier unit regression exists; measured before/after with drift/hash injection required |
| T0828 | Partial | Offline manifest schema and design document; golden/invalid package cases and runtime deferred 08B |
| T0829 | Partial | ContentApiContractTest public route parity, OpenAPI/Postman JSON; full runtime payload schema/old-client regression open |
| T0830 | Open | Operator-local migration/integrity acceptance; prior 504 audio, 300 characters, 828 links baseline must be compared to actual current local data |

## Reproduction and handoff

From clean checkout of this feature branch, Java 21 and running Docker (PostgreSQL 17 Testcontainers):

```powershell
cd backend
mvn -B "-Dtest=MediaUploadApiTest" test
mvn -B verify
cd ..
```

Inspect `backend/target/surefire-reports` and GitHub Actions JUnit artifacts. Verify managed lifecycle test actually executed (not skipped), failures/errors zero, any pre-existing skipped test individually explained. Check four workflow jobs and real pipeline API smoke on exact head. Review test duration/timeouts and assertion diagnostics. Do not change test expectations merely to pass CI.

For performance, use the existing TASK_08_PERFORMANCE_RUNBOOK with a separate synthetic authorized fixture. For local UAT: back up DB and storage first; use a disposable restored copy or a dedicated QA database; apply migrations V21–V24 only after code review. Preserve Task06/07 original coverage reports and compare IDs/bytes/revisions/links. Never publish real content solely for acceptance, and do not automatically clear rights. If rights are not independently evidenced, validate private draft only and test publication on synthetic fixture. Report exact SHA, environment, test command, actual counts, status and error logs.

## Verdict

**HOLD MERGE**. QA implementation is advanced, not certified complete. Exact-head CI, independent review, remaining matrix gaps, measured performance and operator-local UAT still require evidence. Do not merge to develop, apply migrations to the operator database or claim all T0801–T0830 pass.
