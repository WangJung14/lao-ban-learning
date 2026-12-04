# Task 08.01 — design self-review

Baseline develop 9aa59488. This is not an independent QA verdict or runtime execution report.

## Design artifacts
- [Business rules and scope](../sprint/TASK_08_BUSINESS_REQUIREMENTS.md)
- [System design](../architecture/TASK_08_SYSTEM_DESIGN.md)
- [Release and database design](../database/CATALOG_RELEASE_DESIGN.md)
- [Search design](../database/DICTIONARY_SEARCH_DESIGN.md)
- [Draft OpenAPI](../../contracts/drafts/dictionary.openapi.json)
- [QA traceability and plan](TASK_08_TEST_PLAN.md)

Static checks performed while building draft: JSON round-trip, 17 distinct operation IDs, 101 local schema references resolved, exact required path parameters, success responses, explicit guest/admin security separation, 5 legacy operations and all original response properties/required fields/query parameter schemas retained. No full OpenAPI meta-schema validator or runtime parity test executed here; draft must be validated with project tooling before promotion. Existing live contracts remain unchanged.

## High-risk findings addressed by design
1. V9 one managed draft per level conflicts with historical FK from import jobs: preserve closed draft rows, partial unique active row, refactor all readers; no deleting import history.
2. Stable topics contain placeholder names; published taxonomy must be frozen from draft snapshots, not stable table names. Copy snapshots on next draft.
3. V20 seals links, not release membership. Add guards and test demo repeatable seeding and rollback.
4. Rights PENDING linkable per V19 but not distributable. New managed public exposure fail closed, exact digest text attestation and live media rights. No real source rights claimed.
5. Cross-level revisions can diverge; return explicit active release context and avoid latest revision fallback.
6. Normalizer folds ü/u; preserve diaeresis in new derived index and leave historical rows unchanged.
7. Task07 verifier requires active managed draft; published verification needs separate release-aware check. No loss of historical evidence.

## Review gates / limitations
Full original SRS unavailable in repository, legal evidence unverified, production auth/storage disabled, offline package runtime deferred, performance numbers proposed not measured. Physical SQL, exact lock ordering/import state integration, migration/fixture compatibility, runtime tests and independent QA belong to next slices. No real-data publication. PO must review detailed policy choices D1–D6 before implementation; no automatic merge or sign-off.
