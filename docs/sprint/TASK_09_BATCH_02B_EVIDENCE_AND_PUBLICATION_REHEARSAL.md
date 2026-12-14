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
- 02B.06/07 partial: V35 implements isolated candidate seal, activation event CAS and simulated rollback; no real learning release, official active pointer, production rollback, outbox or public delivery. Do not interpret rehearsal as actual publication.
- 02B.08 partial: authored unit tests and migration version updates; Maven, PostgreSQL, ArchUnit, formatter and exact-head CI NOT_RUN. No claimed AC PASS.

D1 approval still requires reviewed common digest formulas, duty policy and complete writer graph. Keep release gates HOLD, Search Candidate OFF, Learning Runtime false. Do not merge/deploy.

## V35 — isolated activation simulation
The later additive V35 adds a separate immutable candidate seal and append-only activation event ledger. Service `simulateActivation` is test-only and has no production consumers: requires latest report, exact current pins, distinct non-editor evidence actors with live duties, and exact expected active draft + monotonic sequence. Publish simulation seals and closes only the candidate draft; rollback simulation reuses an already sealed, previously activated same-level candidate and rechecks exact unchanged catalog/rights/content pins. No real learning release, no distribution flag, no real rights grant, no outbox/delivery. Database guards protect candidate history, CAS and decision references. Existing V33/V34 migrations remain unchanged. A rollback after changed rights or catalog is conservatively refused; renewal workflow and real rollback still require D1 contract.
Unit tests cover pointer CAS and lifecycle; the existing synthetic PG17 fixture checks incomplete validation, replay and self-review denial, not a successful full activation. Successful simulated publication/rollback under concurrent rights/actor/catalog writers remains NOT_RUN and requires complete synthetic closure fixtures. Do not interpret this simulation as completing 09S.05.

## Verification boundaries
Java 21 is present in the chat container; Maven, Docker and PostgreSQL executables are absent. Git CLI remote access failed DNS resolution. No repository checkout or independent runtime test has been performed. The candidate CI workflow (if accepted by GitHub) separately runs full backend verify and existing Java format checks; a workflow definition is not a successful run. Check exact HEAD and both jobs. The previously reviewed V1-V32 and protected registers must remain unchanged. Batch 02B remains partial / HOLD.
