# Task 08.01 — Business requirements: Public Catalog & Dictionary

Status: design candidate for review; baseline develop 9aa59488 (V1–V20). No runtime change.
Product owner approved high-level direction: public dictionary, versioned published content, PostgreSQL first, backend first. Detailed policy below is a proposed implementation baseline, not evidence of production rights or formal SRS sign-off.

## Sources and boundary
- [Backend-first roadmap](BACKEND_FIRST.md), [existing catalog contract](../api/SPRINT_1_CATALOG_CONTRACT.md), [content design](../database/CONTENT_MANAGEMENT.md), [character design](../database/CHARACTER_MANAGEMENT_DESIGN.md), [media API design](../database/MEDIA_API_DESIGN.md), [Task 07 runbook](CHARACTER_INGESTION_RUNBOOK.md).
- Existing repository docs/README.md explicitly says the full original 130-FR specification is not in this folder. Trace to available repo requirements only; original SRS/UI spec reconciliation remains an open product gate.
- Operator-reported local Task 07 acceptance: 504 vocabulary, 300 distinct characters, 828 position links, 504 default audio (461 native/43 TTS), 300 stroke assets, zero verifier failures. This is an integrity baseline, not proof of distribution rights, linguistic completeness or public availability.
- No real datasets, hashes of private evidence, credentials or local reports committed. No Mobile/Admin Web implementation, FSRS, learner state, R2 deployment, speech assessment, handwriting recognition or automatic HSK expansion.

## Personas and jobs
| Actor | Job / permission |
|---|---|
| Guest / authenticated USER | Browse published levels/topics, search words and characters, read meanings, contextual pronunciation and eligible media without login |
| Active ADMIN | Validate managed draft, publish/rollback, inspect releases and attach distribution evidence; private preview remains existing admin API |
| Mobile client | Follow release context from result to detail, render stroke JSON, cache safely, handle missing media; learning/login remains separate |
| Pipeline | Import through existing admin APIs; never publish implicitly or change rights automatically |
| QA/operator | Check release and media boundaries, rollback, data integrity and compatibility |

## Business rules and acceptance
| ID | Rule | Acceptance |
|---|---|---|
| BR-08-001 | One active published release per level | Concurrent publish yields at most one active release |
| BR-08-002 | Immutable published membership, taxonomy and pinned word/character revisions | Editing draft cannot change public response |
| BR-08-003 | Guest scope = active published release only | Draft-only IDs and retired-only IDs return 404; no latest-revision fallback |
| BR-08-004 | Repeatable release context | Result includes releaseId, revisionNo; scoped detail uses same active release or 404 if no longer active |
| BR-08-005 | Publication checks exact draft row version, validation digest and active release expectation | Stale state 409; atomic switch; no partial writes |
| BR-08-006 | Every managed release has one pinned character revision per Han identity within that release | Conflicting revisions block publication; cross-level conflict resolved by explicit release context |
| BR-08-007 | Preserve positions, repetition and lexical readings | 妈妈 has two links; 儿 suffix r remains a suffix; no automatic sandhi rewrite |
| BR-08-008 | Missing optional values are honest | Examples, POS, images, character audio may be empty; no invented translations, POS or audio |
| BR-08-009 | Source distribution authorization separate from quality | Managed publish blocked unless text rights decision and required media rights are CLEARED; no bypass in guest endpoints |
| BR-08-010 | Media access rechecks current eligibility | Only READY + APPROVED + CLEARED and reachable from active release; denied/missing IDs indistinguishable 404; eligible storage failure 503 |
| BR-08-011 | Rollback reactivates an exact eligible prior snapshot, not new revisions | Current eligibility revalidated; audit; no reopening retired snapshot for edit |
| BR-08-012 | Search supports simplified, recorded traditional, tone-marked/unmarked/numbered Pinyin, Vietnamese accents | Deterministic ranking, literal parameter binding; no guessed variants |
| BR-08-013 | Bounded pagination | zero-based page <=10000, size 1..100, query <=100 Unicode code points plus existing Java UTF-16 bound; unknown well-formed filter returns empty list |
| BR-08-014 | Existing five GET routes remain compatible | Preserve existing field names/types, no-keyword UUID order for /words; additive response fields; ranking on nonblank search |
| BR-08-015 | Release operations ADMIN-only | 401 absent/invalid token, 403 authenticated non-admin; active ADMIN checked inside mutation; no public rights write |
| BR-08-016 | Traceable changes | Audit same transaction with actor, reason, old/new release IDs and digest; no raw secrets/paths |
| BR-08-017 | Offline-ready snapshot | Versioned manifest pins all IDs/revisions, hashes and eligible file refs; contract only in 08.07; no package runtime in 08A |
| BR-08-018 | Performance with integrity | Bounded query count, measured p95, no weakened verifier, no external search/cache before benchmark |

## Use cases
- UC-01 Browse: Guest GET levels, select level, GET topics and words filtered by level/topic. Empty list is 200, unknown detail 404. Topic belongs to selected release, not mutable draft.
- UC-02 Search: enter 学习, 學習 (only if recorded variant), xuexi, xue2xi2 or hoc tap; select a WORD or CHARACTER result. Result includes releaseId/revisionNo to preserve context. A release switch between calls means refresh search (404); no stale draft fallback.
- UC-03 Word detail: return current scoped word, levels/topics, examples, notes, POS, ordered character links, public media metadata. Each occurrence carries reading; character meaning for matching reading where available. Missing optional values use [] or null per contract.
- UC-04 Character detail: return exact pinned revision, readings and meanings, radical/stroke count, eligible stroke/audio; list published words with positions/reading. No synthetic standalone character audio.
- UC-05 Publish: ADMIN obtains current draft version, records source-distribution evidence separately from quality, requests validation with target version and expected active release ID (nullable first release), resolves blockers, confirms publish with returned digest. No mutation during validation. Recheck under locks on publish; stale 409; blockers 422; atomic success 200.
- UC-06 Rollback: ADMIN selects retired same-level managed release, supplies expected active release ID and reason; revalidate rights, bytes and structural invariants, switch active status atomically; no current draft mutation.
- UC-07 Media: select audio/stroke from detail; GET content by asset ID, verify current eligibility before ETag/304; no direct storage path. Missing optional media leaves text usable. Required media becoming restricted after publish disables delivery immediately and signals degraded coverage to operator.
- UC-08 Offline readiness: client identifies release, schema and checksums; future package installation atomic in SQLite. Rights revocation cannot recall already downloaded copies; distribution decision must explicitly allow offline use before actual package implementation.

## Delivery slices
08.01 design + draft contract + test plan; 08.02 release lifecycle and rights evidence; 08.03 vocabulary; 08.04 characters; 08.05 search; 08.06 media; 08.07 performance and offline contract; 08.08 QA/UAT. 08.02 is prerequisite for public reads; 08.03/04 both before combined search; 08.06 before media UAT. One feature slice per commit, interface injection, JUnit, PostgreSQL Testcontainers, existing four CI jobs; draft PR until review. Do not claim a passed design or runtime gate merely because documents exist.

## Decisions / outstanding gates
- D1 Proposed: strict managed publication with required default word audio + stroke for all linked Han; missing optional images/examples/character audio is warning. Target vocabulary count, when configured, must equal actual. No hardcoded 504/300/828 for future levels; those are HSK1 acceptance target.
- D2 Proposed: source text rights attestation tied to exact snapshot digest by active ADMIN; no source-owner approval inferred. Real HSK1 public UAT blocked until lawful distribution evidence for text/media is established; synthetic fixtures for tests. Existing admin private preview remains available.
- D3 Proposed: preserve legacy demo catalog for local/test as metadata-only, immutable backfilled snapshot; do not allow demo draft adoption/publish/rollback via managed API. Production must not seed demo.
- D4 Proposed: offline package runtime explicitly deferred to Task 08B; contract only in this task. Confirm whether package runtime is required before learning milestone.
- D5 Production identity/admin and production storage remain disabled pending existing deployment/security gate. Public text routes use published projection; public media only when storage adapter available, default deny. No new production admin access.
- D6 Proposed: single release character-revision consistency and release-context detail; publish conflicts require controlled editorial correction, never auto-rebase.
