# Task 08.08-R05 — Transaction & Concurrency Test Suite (QA08-003)

Baseline: R04 HEAD 6e857d3, GitHub Actions run 47385243618: 4/4 jobs success, 162 JUnit tests, 161 passed, one Windows-only skipped. This remediation adds synthetic PostgreSQL 17 integration tests. No production code or migrations were changed.

## Deterministic harness

ReleaseConcurrencyIntegrationTest owns its PostgreSQL Testcontainer and temporary storage root. Its race harness calls the actual HTTP endpoint inside a test-only outer TransactionTemplate, holds the successful winner's transaction uncommitted, starts the contender, and polls pg_stat_activity / pg_blocking_pids until a real backend PID is blocked by the winner. It fails if the contender finishes early, no wait is observed, or the expected outcome differs. Then it releases the winner and verifies persisted state. Bounded waits, finally blocks, and executor cleanup prevent hanging indefinitely in normal failure cases. No production hooks or mocks for release, import, media, or persistence operations.

Worker execute/claim are REQUIRES_NEW. A job-ID scoped PostgreSQL trigger pauses them at COMPLETED/PROCESSING using a transaction-level advisory lock in a separate test connection. For execute, the trigger is reached after real vocabulary writes and before commit; the test requires a chain publish PID -> worker PID -> gate PID. An observer sees the old membership before commit and the new vocabulary after commit. For claim, publish must reject the committed QUEUED state while the claim is still paused. The temporary triggers/functions are removed in finally blocks. Claim-only test cleans its job with fail; execute test requires COMPLETED and committedItems=1, not fail.

## Coverage matrix

| ID | Scenario | Evidence in source |
|---|---|---|
| CC-01 | Two admins publish same draft | Actual DB wait, 200/409, one active and one publication audit |
| CC-02 | Edit vocabulary vs publish | Both controlled outcomes, stale publish 409 / closed draft edit 404, correct revision |
| CC-03 | Apply vs publish | Both controlled outcomes, queued/validated job, zero committed rows |
| CC-04 | Claim vs publish | Advisory gate pauses claim; publish rejects while claim is in flight |
| CC-05 | Execute vs publish | Real worker executes, observed wait chain, committed vocabulary and stale publish rejection |
| CC-06 | Media rights revoke vs publish | Revocation wins, actual asset lock wait, stale publish 409, no exposure |
| CC-07 | Text rights revoke vs publish | Revocation wins, actual level lock wait, stale publish 409 |
| CC-08 | Rollback vs publish | Rollback wins, stale publish rejected, target draft intact |
| CC-09 | Two admins rollback | 200/409, actual lock wait, one rollback audit |
| CC-10 | Failure after seal | Existing ManagedReleasePublicationApiTest activation fault plus new audit failure |
| CC-11 | Failure after retire | Existing activation fault verifies prior retired within transaction |
| CC-12 | Failure before activate | Existing activation fault and absence of projection/keys/snapshots/audit after rollback |
| CC-13 | Audit log failure | Real BEFORE INSERT trigger asserts active switch reached, throws, verifies whole rollback and retry |
| CC-14 | Timeout | Actual PostgreSQL statement_timeout via SET LOCAL and scoped pg_sleep in audit trigger, verifies full rollback and retry |
| CC-15 | Different levels | Same curriculum and disjoint assets commit independently; shared asset wait then both commit |

The new class contains 14 test methods. CC-10–12 retain the previous activation fault regression rather than duplicating it. The audit/timeout tests verify the old active release stays visible and target draft, seal, snapshot, index and audit remain unchanged. The timeout test is a DB statement timeout simulation; it does not wait for or certify the production 120-second transaction timeout or disk-I/O latency. CC-06/07/08 test one forced ordering, not every possible schedule. Lock evidence is emitted by the tests, not a claim that all possible deadlocks are eliminated. No performance/latency claim; R07 remains open.

## Verification

From backend, run `mvn -B "-Dtest=ReleaseConcurrencyIntegrationTest,ManagedReleasePublicationApiTest" test`, then `mvn -B clean verify`. From repository root run `bash scripts/check-java-format.sh`. Use isolated synthetic test databases only. CI must pass on final HEAD, and QA must independently re-audit the matrix before QA08-003 can close. R06, R07, R08 remain open. PR #14 stays Draft.
