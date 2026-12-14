# Batch 02 — experimental authoring candidate

PO approved the feature batch on 2026-12-13. Parent `84aacd3531969dbcc7ed7a78e883114a03620100`. This commit is a partial implementation, not Sprint 2 acceptance or a change to any official gate. All release gates HOLD; no publication, deploy or merge. Sprint 1 independent review/CI remains open.

## Implemented
- V33 additive schema for reserved release identity, one open draft per level, exact catalog seal, existing immutable target/card/template pins, bounded idempotency receipt and audit.
- Internal Java input/output ports, service and JDBC adapter. Only enabled in test profile AND explicit learning.authoring.candidate.enabled=true. No controller, no security allowlist change, no production activation.
- Initial draft creation against a managed published catalog dependency. Existing-definition selection, not the full D1 author commands: ADD/REPLACE/REMOVE one exact word/card selection plus zero to four typed quiz template refs. Full atomic transaction, row version CAS, replay after current admin/session and catalog checks, changed payload conflict, paged read pinned to version.
- Lock prefix: current admin user SHARE, live session SHARE, curriculum SHARE, level UPDATE, exact catalog release UPDATE, draft UPDATE. No external I/O, no existing catalog/media writer calls.
- Structural diagnostic: catalog words, bound words, four-quiz count. Never issues an approval digest or publication eligibility. Internal length-prefixed request digest is domain separated and is NOT the D1 canonical wire/content/rights digest.
- Unit test sources, V32-to-V33 PostgreSQL 17 integration test for rollback of an invalid second command, concurrent same-version edits, historical replay, authorization recheck, closure guard, and current-version assertions. These are authored tests, NOT_RUN. The SQL seed intentionally uses synthetic, structurally valid existing definitions, not reviewed learning content.

## Not implemented / blocked
- Full 09S.03 D1 create/read/list/apply HTTP API and typed author-command materialization (including readings, policies and compatibility bindings), base-release editing, precise HTTP problem/JSON parser, full audit content pins and per-item review projection.
- 09S.04 full closure: reading/occurrence/asset integrity, canonical cross-language digest, exact reviewer and validation approval ledger, rights binding and bounded diagnostics. Structural counts alone cannot satisfy this AC.
- 09S.05 rights/approval/publication/rollback: blocked pending reviewed common canonical report/approval/rights formulas, full writer graph and duty separation. No publish endpoint, no active pointer, no synthetic or real release activation. V33 does not allow a draft to be closed by update.
- Exact-head CI, execution of the new PG17 transaction/race tests and independent SQL negatives, full Maven verify, formatting. Connector can write Git objects; this chat runtime cannot clone remote, and Maven/Docker are unavailable. Do not relabel old CI as current.
- No edits to V1-V32, protected registers, real corpus, other modules' production source, or workflow triggers.

## Read the code
Start with AuthoringDraft.java (pure commands, explicit expected pins, domain-separated idempotency digest). Then LearningAuthoringDraftServiceImpl.java (transaction, lock order, replay before CAS, all-or-nothing writes). Finally JdbcLearningAuthoringDraftRepository.java and V33 (SQL joins and composite FKs reject mixed target/catalog revisions). A diagnostic result is never authorization. The batch intentionally stops short of final publication; do not extend this internal contract as a public API without D1 reconciliation.
