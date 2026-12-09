# Task 08 — QA self-review and maintainability audit

Scope: PR #14, base develop 9aa59488, initial head b72ce36 (70 changed files). This is a self-review by the implementer, not independent human QA. No production DB access, no real dataset rights changes, no merge.

## Findings

| ID | Severity | Evidence / disposition |
|---|---|---|
| QA08-01 | Medium | Dense Java formatting in controller/service/repository/test files. Pinned Google Java Format 1.25.2 AOSP run on all 46 Java files in the initial PR; 45 changed, 1 already conforming. Format commits 58435b5 and 82c431e. CI now checks committed source without rewriting. |
| QA08-02 | Medium | Release lock selected by ID alone before same-level verification. Cross-level invalid requests could unnecessarily lock unrelated releases and contribute to deadlock. Fixed by level+ID predicate in d11baca; actual concurrency/forced rollback matrix remains unexecuted. |
| QA08-03 | Medium | Technical draft version could yield valid dry-run but be rejected at publish. Unified version label rule in validation and publish; VERSION_LABEL_REQUIRED in OpenAPI, unit regression and updated integration fixture in d11baca. |
| QA08-04 | Medium / open | Ranked search loads bounded candidate sets into JVM, no measured 504/10k/50k performance or indexed normalized projection. Benchmark harness exists but actual results not available. |
| QA08-05 | Medium / open | Legacy demo UUID exception remains unsealed; policy for adoption/immutability of legacy releases and provenance review not complete. Unknown legacy hidden. Do not infer real content rights. |
| QA08-06 | Medium / open | Concurrent publish/import, simultaneous publish and injected activation failure test matrix incomplete. Current synthetic integration covers sequential lifecycle and revoked rights, not all race/fault cases. |
| QA08-07 | Low / open | ADMIN history enrichment performs per-release rights query and draft candidate reconstruction; public repository also remains large after formatting. Extract query helpers/assessment policy and measure history pagination before scaling. Formatting does not establish full SOLID compliance. |
| QA08-08 | Medium / open | Real local HSK1 post-migration validation and verifier performance comparison unavailable. Preserve operator database and checkpoints. Offline package runtime remains deferred 08B. |

## Evidence verified

- CI #201 on b72ce36: four jobs success.
- CI #202 on ca4676e: four jobs success (formatter preview applied to checkout before tests).
- CI #203 on d11baca: four jobs success (formatter preview applied to checkout); Maven 151 tests recorded, 0 failures/errors, 1 skipped, real API smoke step succeeded. Pipeline job passed.
- Formatter output applied to actual branch in two style-only commits; final check must pass on the new HEAD, not inferred from earlier runs.
- Static JSON parse/reference traversal: draft dictionary, live catalog and live admin content OpenAPI all internal references resolve, no duplicate operationId; Postman collections and offline manifest schema parsed. Not a complete schema/payload conformance proof.
- Existing synthetic E2E publishes two releases, reads word/character/reverse/search, plays verified media, rolls back and rejects revoked media/text. No real HSK publication.

## Verdict

HOLD MERGE pending final HEAD 4/4 CI, independent review, outstanding concurrency/fault tests and measured workload/local acceptance. No complete T0801–T0830 pass claim. Review code before migration on operator DB. No test skips added to make CI green.

Formatting gate follow-up: #206 identified nine Java files whose first-pass text-block/string wrapping was not idempotent; #207 generated a stable second-pass result in an isolated copy. Applied the exact nine outputs and restored the simple check-only script. #203 and #204 were green before the final formatting-only changes. The final run must independently pass on committed source; no formatter mutation in the final CI.
