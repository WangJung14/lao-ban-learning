# Task 08.08-R04 — Architecture & Clean Code Refactoring

Findings QA08-006 / QA08-011. Implementation pushed; final CI and independent review required before closing. R03 baseline 6330097: all 4 CI jobs passed, backend 155 tests / 154 passed / 1 Windows-only skip.

## Module boundaries

- Catalog owns its PublicRelease/ReleaseCounts response DTOs and CatalogException; CatalogExceptionHandler deliberately preserves the existing RELEASE_* problem codes and HTTP statuses. Catalog no longer depends on release.domain or release outbound ports.
- Release calls Catalog through SearchProjectionService (input port); Catalog owns SearchProjectionRepository (output port) and its application transaction boundary (MANDATORY). CatalogReleaseSearchProjection bridges the release-owned outbound port. Flyway keeps its existing direct transaction-bound buildProjection entry point. No new transaction, schema or digest version.
- MediaObjectIntegrityService is a narrow read-only input port. It verifies the existing format/hash/size through MediaStorage inside the media module. LocalReleaseMediaIntegrity maps MATCH/MISMATCH/UNAVAILABLE into the previous release outcomes; no media outbound port or domain type crosses this boundary. Byte verification does not authorize distribution.
- ModuleArchitectureTest adds catalog-to-release prohibition, release-to-catalog/media input-contract boundaries, release internals privacy and cycle detection for com.laoban feature slices. Existing layer and constructor injection rules remain.

## Responsibility splits

- JdbcCatalogRepository implements only CatalogRepository; JdbcDictionaryRepository implements only DictionaryRepository. CatalogReadSupport shares visibility, filter, row mapping and revision-pinned media reads. JdbcRankedSearch owns R02 SQL ranking; no changes to scores, pagination or SQL eligibility.
- JdbcReleaseValidationRepository implements only ReleaseValidationRepository; JdbcReleaseCommandRepository implements only ReleaseCommandRepository. ReleaseMembershipSql shares the existing revision-pinned membership CTE. R03 query budget and live rights/counters retained.
- ReleaseAssetChecks shares request-local byte deduplication between command and validation use cases using a typed object key and tracks invalid asset IDs individually. Command service uses explicit imports, split declarations and braced control flow; avoids duplicate prior-release lookup.
- No new interface for internal query or verification helpers. Legacy formatting outside touched responsibilities is not a repo-wide cleanup.

## Regression and test organization

- MediaUploadApiTest: upload, idempotency, invalid format and retry.
- MediaAssociationApiTest: rights, media association and revision inheritance.
- ManagedReleasePublicationApiTest: public catalog/media visibility; independently seeded replacement/rollback/revocation scenario. Shared fixture utilities in MediaApiTestSupport; each suite owns its PostgreSQL 17 container and temporary storage root, each publication scenario uses separate vocabulary and release IDs. Existing activation-failure, import-race and immutable-snapshot assertions are preserved. R05 still owns more granular deterministic overlapping-transaction tests.
- MediaObjectIntegrityServiceTest checks missing storage, missing object, wrong bytes/size and IO failure.
- ReleaseAssetChecksTest checks one verification per object while reporting all affected assets.
- DictionarySearchProjectionIntegrationTest exercises the separate catalog and dictionary adapters.

Run on exact HEAD: `mvn -B clean verify` from backend; repository root `bash scripts/check-java-format.sh`. Targeted tests: `mvn -B "-Dtest=ModuleArchitectureTest,MediaObjectIntegrityServiceTest,ReleaseAssetChecksTest,MediaUploadApiTest,MediaAssociationApiTest,ManagedReleasePublicationApiTest,DictionarySearchProjectionIntegrationTest" test`. Windows-specific storage test still requires Windows evidence. Original independent QA report is historical and not overwritten. No actual HSK1 database, media rights, V1–V27 migrations, mobile/admin application source or API schema changed.

Status: do not merge before latest CI and independent QA. R05, R06 and performance/UAT gates remain.
