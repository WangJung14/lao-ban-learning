# Batch 02B — Candidate evidence and publication preflight (2026-12-13)

Baseline c92adf9, PR #26. PO authorized experimental Batch 02B. No gate or rights amendment, no production runtime, no real HSK1 change.

## Scope
V34 stores immutable candidate reports, separate editorial/rights review evidence, explicit duties (no seeded grants), request receipts and publication/rollback PRE-FLIGHT records. The test-profile-only service requires explicit learning.authoring.candidate.enabled=true. No REST route registered. PUBLISH_CHECK and ROLLBACK_CHECK are the same conservative current-draft evidence check with distinct audit labels; neither changes active release, seals/closes a draft, rolls back history or grants distribution. They are not 09S.05 acceptance. The database constraint prohibits distribution_authorized=true on rehearsal rows.

## How to read the main code
1. CandidateEvidence.java: bounded commands, deterministic length-prefixed SHA-256 pins, exact report comparison, distinct positive editorial and rights evidence. These are internal candidate pins (not D1 cross-language canonical wire digests). Null is framed separately in command digest. IDs, revisions, hashes and fixed enum values in typed SQL pins avoid arbitrary delimiter injection.
2. LearningCandidateEvidenceServiceImpl.java: active actor/session, explicit duty, editor separation, draft version, command receipt, latest decision CAS, fresh capture, audit and historical idempotent result. Rehearsal rechecks current roles/duties and latest exact decisions. No file I/O.
3. JdbcLearningCandidateEvidenceRepository.java: candidate closure counts, exact lexical audio plus rubric pin, character occurrences, current catalog and offline asset policy; selected assets locked in DB UUID order. Reads actual persisted decisions, not caller booleans. Content pins reread; no claim of global writer-fence correctness or physical byte integrity.
4. V34: immutable records and FKs. Direct SQL duty provisioning is only a fixture/admin-maintenance boundary; production provisioning/duty separation remains open.

## Remaining implementation and acceptance
- 02B.01 partial: static V33 inspection and migration assertion updates; Maven/PG17 execution unavailable.
- 02B.02 partial: V33 internal selection only. D1 AuthorCommand materialization, explicit-null/absent CAS, base release, typed HTTP endpoints, raw request constraints and route authorization still not implemented.
- 02B.03 partial: database-only pins and closure/rights diagnostics; no actual file re-verification, no common D1 content/context/review-set/validation report/approval digest or cross-language parity. Cannot return formal publishable validation digest.
- 02B.04 partial: persisted exact candidate report-level evidence, not per-item/nested-bundle review or formal validation approval.
- 02B.05 partial: separate evidence of observed catalog/media policy. No real rights decision writer or grant. No production duty policy.
- 02B.06/07 incomplete: preflight checks only, no release seal, activation sequence, active pointer, real rollback, audit/outbox transaction or public delivery. Do not interpret rehearsal as actual publication.
- 02B.08 partial: authored unit tests and migration version updates; Maven, PostgreSQL, ArchUnit, formatter and exact-head CI NOT_RUN. No claimed AC PASS.

D1 approval still requires reviewed common digest formulas, duty policy and complete writer graph. Keep release gates HOLD, Search Candidate OFF, Learning Runtime false. Do not merge/deploy.
