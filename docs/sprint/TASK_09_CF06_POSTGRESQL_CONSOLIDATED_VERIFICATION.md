# CF-06.01–08 — PostgreSQL contract, transaction & concurrency consolidated verification
2026-12-07 | RESEARCH CANDIDATE — HOLD
Exact integration 5f6b862aa961df7717cbb3747ba3cda89970f56f; design parent b24cdb5c0eeba643fec89b89ed3fc409725d66df. No production DB access, migration reservation, runtime change or merge.
| Task | Deliverable | Acceptance remaining |
|---|---|---|
| .01 | Flyway fresh V1–30 and live pg_catalog constraint/index/trigger/column/view inventory in disposable PG17; existing upgrade tests in separate job | Actual CI results, deployed schema separately read-only with permission |
| .02 | Exact revision FK, seal PK, negative wrong-membership/digest, immutable sealed rows, real media column check | CF03 tuple correction and full Learning schema approval |
| .03 | READ COMMITTED final locked revalidation, RR snapshot comparison, atomic seal/audit/outbox sample | Runtime boundary design, all paths including session expiry and active catalog |
| .04 | Candidate lock hierarchy, actual blocking relationship, timeout 55P03, independent levels | Global existing writer/FK lock graph and multi-asset/cross-level tests; not proof of no deadlocks |
| .05 | Candidate edit/publication races and existing real Catalog API concurrency regression | Actual Learning runtime absent |
| .06 | Real actor/session/text/media row races against candidate write, rights digest exactness | Actual issuer/entitlement grant, rights and expiry all writers under fence |
| .07 | SQL exception rollback and retry, payload-bound idempotent receipt, audit/outbox atomicity | Process kill, DB crash recovery, actual native restore and outbox delivery |
| .08 | Two isolated GitHub Actions jobs, artifact evidence | Exact-head execution, independent QA, CF01/CF02/CF05 gates |
## Findings from source review
F-CF06-01: no declared triple unique on release_words or pair unique on catalog_release_seals. Existing FK must be used with explicit pinned membership/digest checks; live test verifies. F-CF06-02: CF03 CatalogAudioTuple position currently requires integer, whereas V17 audio mandates NULL (alt_text also NULL). Reading varchar(300) not 128, locale varchar(35) not 40 and both non-null for audio. Correct candidate, not deployed Catalog v1; this remains a freeze blocker until revalidation. F-CF06-03: current Catalog publish may hold locks during media integrity and SQL projection; existing OfflinePackageServiceImpl stages expensive I/O outside final tx and rechecks policy but does not establish common fence over all writers. No production guarantee or new confirmed runtime defect inferred solely from static code.
## Test isolation and limits
See [research README](../spikes/09S.01/cf06/README.md). Candidate tests seed sealed DRAFT for FK/rights and use separate cf06_research tables; do not pretend a Learning publish is integrated or grant issued. Actual existing Catalog publish/revoke/rollback/timeout/projection regression runs unchanged on pinned baseline. Existing V7 and V19 upgrade fixtures and V20 migration fixture are reused. Fresh schema evidence is live disposable DB introspection, not deployed DB. No V31 allocated, no new feature flags. Test results pending initial CI. G-INTEGRATION and D0/D1 HOLD.
