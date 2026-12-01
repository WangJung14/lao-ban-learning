# Backend First — Lao Ban Learning
2026-12-01 | Baseline develop ed27690 | Scope: backend, API contracts, tests, docs only.

## Sequence and gates
| Stage | Scope | Requirement trace | Gate |
|---|---|---|---|
| BE-01/02 | Foundation + guest catalog | FR-001/002/009–012/116 | Existing migrations, 5 GET APIs, synthetic fixture, Postman + CI, local acceptance |
| BE-03/04 | Identity & authorization | FR-113–122, NFR-023–026 | Local/test implementation and UAT; OPEN-01 production policy approval; no shared admin password |
| BE-05/06 | Admin draft CRUD, import, audit | FR-087/088/112/123/124/128/129 | Auth gate, revision immutability, concurrent edit, validation and traceable import |
| BE-07/08 | Media & versioned packages | FR-089–094/099–111/125–127/130 | License gate, storage credentials, checksums, validation/publish/rollback, immutable version |
| BE-09 | Learning content support | FR-018–069 as applicable | Content contract only; learning state and FSRS remain on device |
| BE-10/11 | Security, performance, release | NFR-008/016–026 | Threat model, API regression, operational checks, approved deployment |

No changes in mobile/ or admin-web/. Existing CI jobs remain enabled. Dates/estimates and final acceptance not implied.
Offline learning, quiz history, FSRS, writing practice and account-isolated progress remain Mobile responsibilities; no new progress synchronization API in MVP.

## Catalog audit
Reviewed CatalogController, CatalogReadRepository, SearchNormalizer, V2 migration, demo seed, security config, integration tests, catalog OpenAPI. Existing JDBC parameters prevent SQL concatenation of input; read-only published views exclude draft revisions. No rewrite of working catalog or applied migrations.
- Fix topic lookup consistency: level validation and topic query in one repeatable-read transaction.
- Reject nonblank input that normalizes to blank; otherwise strpos('', ...) behavior can unintentionally match every word.
- Add boundary/unknown filter/literal search and normalization tests.
- Postman collection covers all 5 read routes, health, status, draft isolation and deny-by-default, valid only for local demo fixtures.
- Remaining risks: normalized fields are manually populated for fixtures; admin writers must use consistent normalization; published revisions and taxonomy immutability must be enforced before write APIs; substring scan benchmark before 10k words; no complete audit of dependency vulnerabilities; cross-level revision policy unresolved.

## Next gate
Identity local/test opt-in implementation: see docs/api/IDENTITY_IMPLEMENTATION.md and IDENTITY_TEST_GUIDE.md. Local/test ADMIN draft writes use SQL operator promotion; production auth and admin writes remain blocked until remaining production policies are approved. No real Hanzii data or secrets in this public repository.

## BE-05/06 implementation
See docs/database/CONTENT_MANAGEMENT.md, docs/api/CONTENT_MANAGEMENT.md and docs/sprint/CONTENT_MANAGEMENT_TEST_GUIDE.md. Local/test managed draft CRUD, revisions, CREATE_ONLY import and audit. Publishing, production gate and remaining limitations are documented; CI/UAT required before merge.
