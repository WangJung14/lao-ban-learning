# 09A.03 — Learning Domain Model
Date: 2026-12-06 | Status: DESIGN CANDIDATE — PO / educational / technical review pending
Parent research: 09A.01 (953f5e2), 09A.02 (3d8e914). Backend integration baseline a2c22b2. Documentation only. Names, boundaries and invariants below are design proposals, not database tables or implemented APIs.

## 1. Scope and sources
Read TASK_09A_01_PEDAGOGICAL_FOUNDATION.md (PED-01–12), TASK_09A_02_COMPETITOR_RESEARCH.md (CR-01–14), BACKEND_FIRST.md, CONTENT_MANAGEMENT.md, CATALOG_RELEASE_DESIGN.md, contracts/schemas/content-package-manifest.schema.json and docs/README.md. Existing Catalog owns curriculum/level/topic stable IDs, words and append-only revisions, character revisions, release-pinned memberships, media and exact-digest rights. Reuse those identifiers, not a second dictionary or competing taxonomy. Existing manifest v1 has additionalProperties=false, five required JSON files plus media and exact level/release identity; adding learning files requires a new explicitly negotiated format, not silent v1 mutation. Full original SRS FR-018–069 is not in the inspected repository; no fabricated FR mapping. Reconcile at 09A.04/05. Design target is adult Vietnamese beginners and simplified Mandarin, not verified official HSK coverage.

## 2. Ubiquitous language and ownership
| Context | Concepts | Responsibility / owner |
|---|---|---|
| Catalog (existing) | Curriculum, Level, Topic, Word, WordRevision, CharacterRevision, MediaAsset, CatalogRelease | Backend source of truth, pinned revisions and distribution rights |
| Curriculum & Competency | SyllabusEdition, CurriculumEdition, LearningUnit, Lesson, LearningObjective, Prerequisite, CoverageMapping | Backend curated content and validation; syllabus alignment independent of catalog |
| Language Knowledge | LexicalSense, ReadingVariant, PhoneticContrast, CharacterComponent, GrammarPattern, ConfusableSet | Backend educational extensions to catalog, never overwrite catalog records |
| Contextual Content | Passage, Dialogue, Utterance, TokenSpan, AudioRef, Translation | Backend revisioned educational material |
| Activities & Assessment | ActivityTemplate, QuestionVariant, AnswerRubric, ErrorTag, AssessmentBlueprint | Backend definitions; Mobile instantiation, scoring, sessions |
| Memory Contract | CardDefinition, SemanticVersion, ReviewPolicy, CompatibilityDecision | Backend definitions/policies; Mobile FSRS state and events |
| Publication | LearningRelease, DependencyPin, ValidationReport, ContentSeal, DistributionDecision, PackageBinding | Backend immutable snapshots and live rights; reuse existing audit/publishing conventions |
| Learner Runtime | LocalEnrollment, LearnerPlan, DailyPlan, LearningSession, QuestionInstance, Attempt, HintEvent, LessonProgress | Mobile/SQLite, owner-scoped, no sync MVP |
| Personal Memory | NotebookMembership, CardEnrollment, CardState, ReviewEvent, ReviewReceipt | Mobile/SQLite, per-account and semantic card identity |
| Mastery & Motivation | SkillEvidence, MasteryProjection, AssessmentResult, ErrorProjection, DailyGoal, ReminderPreference, LocalAnalytics | Mobile projections of factual events; XP never controls recall or access |

Context means ownership of rules, not one service or DB schema per context. For backend-first, candidate learning module with application/domain/API/infrastructure boundaries and existing catalog/media/publication ports. Mobile contexts are conceptual local runtime packages. No microservice, external broker, server scheduler, learner event ingestion, or new search index needed.

## 3. Conceptual aggregate model
Aggregate roots protect one consistency boundary, children referenced by IDs outside it. All authoring changes are revisioned with optimistic expected version; publishing pins exact revisions. UUID stable IDs are proposed for curated entities; revisionNo positive monotonically increasing per ID. No implicit meaning in UUID/code or lesson position.
| Aggregate root | Owned parts / references | Core invariants |
|---|---|---|
| CurriculumEdition | Existing curriculumId, SyllabusEdition ref, ordered unit refs and level mappings, prerequisite graph, coverage claims | Stable curriculum identity reused; edition immutable when sealed; DAG; all edges within explicitly available dependency closure; deterministic order; no unverified HSK coverage claim |
| LearningUnit | Existing levelId, ordered lesson refs, title, objectives summary | Nonempty valid sequence for publish; ordering independent of catalog topics; same lesson may be reused only with explicit placement/occurrence identity |
| Lesson | Objective links, ordered activity placements, context refs, readiness metadata | At least one observable objective; activity placement IDs distinct; guided practice and independent check; each required objective covered by an independent eligible check |
| LearningObjective | Target knowledge refs, skill, observable can-do statement, prerequisite refs, expected evidence | Exactly defined assessed capability and prompt direction; multiple knowledge refs allowed for context/grammar; same knowledge can support multiple objectives; evidence not transferred automatically |
| LexicalSense | Existing wordId + pinned source revision, reviewed sense description/gloss/usage, reading refs, examples | Stable senseId not array index or gloss string; multiple senses allowed; existing meaningVi may be composite, no automatic splitting into canonical senses; curator verifies mapping |
| LanguageKnowledgeItem | Typed extension (phonetic contrast, character component, reading, grammar, confusable group) | Stable item and revision; source/evidence/provenance, contextual constraints; component graph acyclic when representing decomposition; no invented etymology |
| ContextualContent | Utterances or passage segments, speaker roles, codepoint token spans, translations, audio alignment | Exact NFC text, ordered nonoverlapping lexical spans, punctuation/unlinked gaps allowed, pinned sense/revision, explicit audio eligibility; not inferred by fuzzy dictionary search |
| ActivityTemplate | Objective/skill, modality, stimulus specification, generation/scoring/feedback contract, required assets, eligible session modes | Deterministic under pinned inputs/version/seed; answer not exposed in assessment presentation; required media cannot be replaced with another skill silently |
| QuestionVariant | Template revision, stimulus refs, answer rubric ref, tags, allowed roles, distractors | At least one unambiguous accepted answer; distractors distinct and not accepted after normalization; approved variant only; teaching and held-out assessment sets separate |
| AssessmentBlueprint | Objective coverage, question variant pool, selection constraints, rubric policy | No duplicate or teaching-exposed held-out variants in a checkpoint; incomplete coverage blocks assessment, no fabricated score; deterministic selected instances |
| CardDefinition | Objective ref, stable semantic card identity, direction, prompt/answer semantic version, optional approved variant set, review policy | Not one card per question or all directions per word; no implicit semantic merge; incompatible version creates new state namespace; card state never held by backend |
| LearningRelease | Exact content refs, dependency pins, seal, version, distribution policy | No dangling refs, no mixed latest revisions; immutable once sealed; authorization checked against current policy at delivery |
| LearnerPlan (local) | Enrollment, target scope, preferences, daily plan items, prerequisite state projection | Per-owner, daily plan is derived/rebuildable; due review first subject to time budget; replan never deletes history; 14-day plan is exposure target, not mastery |
| LearningSession (local) | Session mode, pinned content and policies, question instances, attempts/hints, checkpoint state | One owner; stable session identity; resume same seed, question order and version; no silent mixing across versions; abort/complete distinct |
| CardState (local) | Per-owner card semantic version and scheduler state, last applied event | Apply review event once atomically, state version monotonic; no mutation from free practice, assessment, XP or presentation; one writer transaction |
| NotebookMembership (local) | Owner, stable sense/knowledge ref, collection and save timestamp | Repeat save idempotent by owner+collection+knowledge identity; save does not enroll or alter due date; retired/unavailable refs visibly unresolved |
| MasteryProjection (local) | Per owner + objective semantic identity + skill evidence summaries | Rebuild from accepted evidence; unknown != zero; no direct admin/XP mutation; model/policy version and denominators explicit |

No final number of SQL tables or canonical DTOs fixed in this task. Some roots can be composed in one implementation module; reference uniqueness and publication closure require cross-aggregate validation.

## 4. Relationships and cardinality (logical, not physical ERD)
- Existing Curriculum 1:N CurriculumEdition; SyllabusEdition 1:N CurriculumEdition (optional until alignment verified); CurriculumEdition N:M existing Level via explicit placement; edition 1:N unit placements; Unit 1:N lesson placements; reusable Lesson N:M Unit via placements; Lesson N:M LearningObjective via ordered links; Objective N:M KnowledgeItem or LexicalSense/CharacterReading references. Prerequisite is directed Objective→Objective (or explicit lesson availability policy derived from objectives); reject self edges/cycles across imported graph.
- Existing Word 1:N WordRevision; Word 1:N curated stable LexicalSense; Sense 1:N SenseRevision references exact WordRevision. Character stable ID + exact revision remains authoritative; contextual reading ref includes lexical/context role. No second word/character master. Existing release pins word and character revisions, not globally latest.
- ContextualContent 1:N ordered Utterance/Segment; Segment 1:N TokenSpan; span 0..1 pinned sense reference (unmapped beginner annotation allowed only under explicit editorial rule, not a scored lexical target); spans may reference same sense repeatedly. Media refs identify existing asset/object, hash and eligibility, not a copied URL.
- Lesson N:M ActivityTemplate through ordered placements; Template 1:N QuestionVariant; Variant exactly one AnswerRubric revision; rubric can be shared if objective and normalization compatible. AssessmentBlueprint N:M eligible objectives/variants. A QuestionInstance is local materialization of a pinned variant or template + deterministic seed, not canonical reusable knowledge.
- LearningObjective 0:N CardDefinition; CardDefinition 1:N semantic versions (semantic version is distinct from editorial revision); each scheduled card targets exactly one objective/direction for MVP. Local account 0:N CardEnrollment; each enrollment has at most one current CardState per semantic version and 0:N immutable ReviewEvents. Lesson completion N:M objectives is not same relation as card enrollment.
- LearningRelease N:M CatalogRelease via exact dependency pins (one level for initial vertical slice; future cross-level closure explicit); pins 1:N curated revisions. PackageBinding pins exact learning seal and catalog seal(s), policy/schema/version/hash. Device session pins one installed package generation and relevant scoring policy; active package may change separately.
- Local account 1:N enrollment/plan/session/notebook collections; session 1:N QuestionInstance; instance 0:N Attempt; attempt 0:N HintEvent (or ordered prompt-scoped assistance events linked at submit), 0..1 accepted ReviewEvent, 0:N SkillEvidence (distinct assessed objective/skill and provenance). A failed recall can still emit review and negative evidence. MasteryProjection derived from evidence, not the other way around.

Mermaid overview (conceptual dependencies; arrows are not database foreign keys):
```mermaid
flowchart TD
    C[Existing Catalog: Word / Character / Media revisions] --> K[Sense / Reading / Grammar / Phonetic knowledge]
    E[CurriculumEdition] --> U[Unit placement]
    U --> L[Lesson placement]
    L --> O[LearningObjective]
    K --> O
    L --> A[ActivityTemplate]
    O --> A
    A --> Q[QuestionVariant + AnswerRubric]
    O --> D[CardDefinition + semantic version]
    C --> R[LearningRelease + pinned Catalog dependencies]
    Q --> R
    D --> R
    E --> R
    R --> P[Verified offline package]
    P --> S[Local LearningSession]
    S --> T[QuestionInstance / Attempt]
    T --> V[Eligible ReviewEvent]
    V --> F[Local CardState / FSRS]
    T --> M[SkillEvidence]
    M --> J[MasteryProjection]
    F --> N[DailyPlan]
    J --> N
```

## 5. Identity, versioning and compatibility
| Identifier | Meaning | Change policy |
|---|---|---|
| wordId/characterId + revisionNo | existing catalog identity and exact content | reuse; revisions immutable |
| senseId + senseRevision | curated meaning in context | editorial correction new revision; split/merge meanings explicit new identities and mapping, never inferred |
| objectiveId + objectiveSemanticVersion + revisionNo | what capability is assessed vs presentation changes | evidence only compatible when target capability and criterion remain equivalent |
| cardId + cardSemanticVersion | scheduled memory target and direction | new meaning, cue direction, required answer or material scoring semantics => new semantic version/state; old history retained |
| activity/variant/rubric revision + generatorVersion + seed | reproducible question instance | session pins exact revisions and generated options; no answer drift on resume |
| learningReleaseId + digest | immutable educational snapshot | any pinned content change produces new release; no mutate in place |
| catalogReleaseId + contentDigest | exact existing catalog snapshot | revalidate dependency eligibility; not simply same HSK level |
| packageId + schemaVersion + archiveSha256 | artifact identity and transport compatibility | integrity and format validation; package identity changes need not reset learning |
| reviewEventId / attemptId | local immutable event identities | retry same ID and payload returns prior receipt; same ID different payload conflicts |

CompatibilityDecision is editorially approved and pinned to exact old/new versions with reason and test evidence. Editorial-only typo correction with unchanged assessed semantics may retain state; changed gloss/sense, answer normalization, stimulus direction or material rubric requires explicit incompatible decision (default fail closed; new card state). Compatible lesson reorder does not reset memory. Rights revocation makes material unavailable, not erased; don't review a replacement against an old card without compatibility. No automatic state copy across split/merge, no silent re-enrollment or duplicate scheduling. Removed objectives archived locally and excluded from new plans; history remains per privacy/retention policy. Rebuild projections only from compatible evidence. Version the objective and card semantic contracts separately so a card change does not invalidate unrelated skill evidence.

## 6. Publication and package lifecycle
Proposal: independently version learning releases (per curriculum edition/level scope), referencing existing sealed catalog releases, rather than attaching mutable educational content to the catalog seal. A lesson typo should not require reindexing dictionary. Do not alter existing V1–V30 or choose V31 now. Draft → In Review → Approved → Validated → Published → Retired. Review/approval/validation are logical stages; exact state enums and authorization to decide in 09A.07. A change after validation invalidates validation digest. In Review may return to draft; published release cannot be edited. Publish transaction rechecks actor, expected draft/active version, exact content closure, curriculum graph, required objectives/media, language review, text/media rights, canonical digest; switch active release atomically with audit. Existing catalog rights are separate from learning rights; a catalog grant does not license new dialogue, translation or audio. All-or-nothing for all included assets, including optional linked ones. Retire/rollback only with fresh rights, exact dependency and integrity checks. Catalog retirement/revocation blocks new download of dependent learning release; don't silently rebind to latest word revision. Operator must build/publish a new compatible learning snapshot or approved rollback. Offline previously downloaded content cannot be recalled reliably; authorization lifetime policy unresolved.

Package: existing catalog-only manifest v1 must remain unchanged. Candidate explicit learning format v2 or independently versioned companion package; choose in 09R/09A.07 after dependency/size tests. Logical package installation is atomic across required dependencies even if separate files. Download→stage→bounded verify→validate schema/refs/rights as applicable→transactional activate; retain previously installed eligible version on failure. Pin in-flight sessions; if no longer authorized, block/abort visibly instead of serving changed content. GC waits for session references and preservation needs; account learning history never deleted by content update. Current local/test 32 MiB compressed and expanded including manifest remains; 500 MiB future production design ceiling requires streaming/signatures/storage/retention gates. No production enablement.

## 7. Session and attempt semantics
| Mode | Purpose | Hints/feedback | FSRS mutation | Evidence |
|---|---|---|---|---|
| INTRODUCTION | present new knowledge | show explanation/audio | no | exposure only |
| GUIDED_PRACTICE | scaffold and corrective feedback | allowed and logged | no | assisted practice |
| FREE_PRACTICE | user-selected targeted drill | configurable | no by default | first independent attempt tagged practice, not assessment |
| SCHEDULED_REVIEW | eligible due/new scheduled recall | reveal only after initial recall/rating; assistance changes eligibility | exactly one accepted rating per review opportunity | review result, independent or failed recall |
| ASSESSMENT | independently measure objective | no answer/hints until end | no | held-out first attempt under pinned rubric |

Session state candidate: CREATED → ACTIVE ↔ PAUSED → COMPLETED / ABORTED; terminal never reopened; resume via persisted cursor and version. Question instance state: PRESENTED → ANSWERED or SKIPPED; retries are new attempts on same instance with incremented attemptIndex and exposure/assistance flags. Persist answer reveal/hint events before scoring; after reveal, retry cannot masquerade as independent first recall. Capture attemptId, owner/session/instance IDs, ordinal, mode, content/score versions, timestamp, response category (minimize raw sensitive/freeform data), outcome CORRECT/PARTIAL/INCORRECT/UNSCORED, assistance, error tags, duration if meaningful. Timeout/skip/abandon not silently treated as incorrect unless approved policy defines it, no invented rating. Presentation variants may vary but objective and rubric pinned. No raw audio capture requirement; speech self-practice UNSCORED; no AI pronunciation mastery in MVP.

Answer normalization is objective-specific: NFC + explicitly defined punctuation/space/case rules; distinguish lexical Pinyin vs contextual tone; preserve meaningful tone marks/number notation and ü where required. Avoid dictionary accent-stripping normalizer for scoring. Translation variants reviewed, no automatic synonym acceptance via fuzzy string matching. MCQ distractors unique after normalization and not correct for context; if pool insufficient use approved different template or unavailable, never generate ambiguous choices. Seeded generation stores actual options and order. For dialogue token spans define half-open [start,end) Unicode code point offsets on canonical NFC text, not UTF-16 code unit offsets; validate segment substring and reference; convert safely in mobile UI; supplementary Han test required.

## 8. Memory scheduling and evidence
Local FSRS state key ownerId + cardId + cardSemanticVersion; fields conceptually dueAt, stability, difficulty, lastReviewAt, scheduler state, elapsed/review counts, lapses and scheduler version/parameter-set ID. Exact library/version/fields and rating policy decided in 09M, do not reimplement FSRS equations. Retrievability is derived at evaluation time, not a permanent mastery field. One eligible accepted review event binds card semantic version, attempt, review opportunity ID, rating, reviewedAt and algorithm/policy versions. One required recall direction per word objective plus optional justified second as research proposal, no four-card default; listening/writing may be independent practice only. Sibling suppression and workload simulation pending. Again for unsuccessful recall according to approved mapping; Hard not substitute for wrong; Good/Easy distinguish successful recall under approved rubric/self-rating. Hinted success cannot be labeled independent. No double grading for retries or lesson completion.

Transaction contract (SQLite, single logical writer): verify owner, installed version, session mode, persisted opportunity, eligible card and expected state version; look up event idempotency key and payload hash; validate monotonic accepted review time and rating; compute from pinned scheduler implementation and state; insert review event and update card state and receipt atomically, append associated evidence or outbox-free local projection invalidation marker in same transaction. On crash rollback or return exact existing receipt on retry; concurrent review attempts for same opportunity produce one accepted mutation; different opportunity with stale state conflicts/replans, no blind overwrite. Event order explicit sequence per owner/card; use UTC instants, local calendar/timezone for daily plan only; clock rollback/large jumps flag and require policy-defined safe handling, never silently manufacture elapsed time; clock/scheduler upgrade policy pending. No sync conflict resolution in MVP. Review history immutable under normal learning operations; user deletion/export policy separate.

SkillEvidence: owner, objective semantic version, skill, source attempt/event, prompt variant, timestamp, result, mode, assistance, rubric version, independence/held-out classification. Unique source/objective/skill/type prevents duplicate counting. Exposure, recognition, recall, delayed retention and contextual transfer are separate evidence categories, not necessarily a linear FSM. MasteryProjection can show NOT_ASSESSED, evidence counts, last independent success, recent failures, delayed retention interval and uncertainty; exact thresholds/decay and progression policy in 09N/L. No unsupported percentages or HSK certificate. Distinguish Pinyin recognition/production, lexical meaning, listening, written recall, grammar/context, independent stroke-order performance; tracing and speaking self-report cannot prove writing/speaking ability. Error projections support focused practice; no clinical/ability inference. Completion, streak, XP and recall schedule independent.

## 9. Daily plan, notebook and account isolation
DailyPlan derives from enrollment + time budget + due reviews + unlocked objectives + prerequisite evidence + available content. Select due reviews first subject to budget; estimate workload and defer new introductions when overloaded; explain recommendation and allow explicit replan without history deletion. New word quota counts distinct newly exposed word identities, not cards, attempts or lessons; distinguish 14-day exposure target from mastery; 10/20/36 research candidates, not replacement of existing default without PO. A missed day preserves backlog. LearnerPlan stores user preference and target, DailyPlan uses deterministic tie breakers (policy order then stable IDs), recalculation on completion/availability/time change; exact budget/priority in 09C/O. Notebook saves exact sense selection with stable ID + last seen revision; save twice same collection idempotent; explicit enroll action; later revision/unavailable entry labeled, no unauthorized download or reset. Cross-level/out-of-curriculum custom imports deferred; no network dependency for eligible installed package.

Account-local boundary: authenticated account ID is namespace for every personal record and query, no device-global default owner; enforce owner keys/foreign keys or isolated DB design in SDD. Switch/logout closes current session access and clears memory/cache presentation; other account cannot see previous plan, attempts, notebooks, cards or exports. Same account re-login behavior, offline identity lifetime, device loss, export/delete encryption/retention remain policy gates; no automatic backup/sync. Content can be shared only if authorization policy permits, learner state always isolated. Keep derived views rebuildable, preserve compatible history during package updates and migration.

## 10. Worked illustrative slice: greetings and thanks
Not production content, no claim that words/audio already exist or are licensed in dataset. CurriculumEdition A/level existing HSK1 scope → Unit Introduction → Lesson GreetingAndThanks.
O1 recognize written 谢谢 as thanks; O2 choose appropriate response 不客气 in a novel dialogue; O3 distinguish lexical and spoken tone for 你好 using approved audio; O4 independently write 好 with stroke-order rubric. Each has own observable criterion and pinned knowledge references. Curated sense for 谢谢 vs any context-specific alternatives; dialogue and token spans are original reviewed content. Introduce form and context, guided practice with gloss, independent recognition/response, delayed review of O1 card if enrolled. O2 assessment held-out dialogue; O3 listening exercise only if audio eligible; O4 tracing practice separate from unaided writing. Initial card C1: written 谢谢→meaning for O1. Optional C2: meaning/context→written form if distinct productive objective defined and justified; not automatically generated from O1. Lesson completion doesn't set either card due date. If attempt A1 in scheduled review receives eligible rating Good, commit exactly one ReviewEvent and state change; duplicate retry of same event returns receipt, unrelated quiz response produces no state change. Updating explanation typo may keep card semantic version with approved compatibility; changing expected sense creates new version and preserves old historical evidence. If audio revoked, new package unavailable under all-or-nothing distribution, never claim listening assessed.

## 11. Domain invariants / acceptance examples
| ID | Given / when / then | Trace |
|---|---|---|
| INV-01 | Same word in multiple lessons → stable catalog/sense refs, no duplicate canonical word | PED12 CR03/07 |
| INV-02 | Objective A requires B and B requires A → validation rejects cycle | PED01 CR01 |
| INV-03 | Lesson missing independent check for required objective → publication blocked | PED01/10 CR01/10 |
| INV-04 | Content references latest instead of pinned revision or retired dependency → reject package/publication | PED12 CR11/12 |
| INV-05 | Same word different senses or lexical/surface reading → explicit reviewed target; no automatic equivalence | PED03/04 CR03/05 |
| INV-06 | Supplementary Han plus punctuation in span → exact codepoint mapping; mismatch rejected | PED12 CR08 |
| INV-07 | Distractor equals accepted answer after normalization → reject; no silent fuzzy match | PED08/10 CR09 |
| INV-08 | User traces correct strokes → assisted evidence only; independent writing not passed | PED05 CR06/10 |
| INV-09 | User reveals answer then retries → no independent first-attempt credit | PED02/10 CR04/10 |
| INV-10 | User completes assessment or free practice → zero scheduled card mutations | PED06/10 CR04 |
| INV-11 | Repeated event same ID/payload or crash/retry → one event and one state update | PED06 CR03/14 |
| INV-12 | Same ID altered payload or concurrent stale state → conflict; no double review | PED06 CR03 |
| INV-13 | Review clock rollback → safe explicit handling, no fabricated elapsed time | PED06 CR03 |
| INV-14 | Backlog exceeds time budget or missed day → new content deferred, history retained | PED07 CR02 |
| INV-15 | Save sense twice / then save without enroll → one membership, no scheduler mutation | PED12 CR07 |
| INV-16 | No independent evidence for skill → unknown, not zero or mastered | PED09 CR10 |
| INV-17 | Missing/revoked required or optional included media → no eligible new download, no substitute scored modality | PED04/12 CR05/11/12 |
| INV-18 | Failed install or schema unknown → prior eligible generation stays active, no learning-state changes | PED12 CR11/14 |
| INV-19 | Compatible editorial update → state/history preserved; incompatible answer contract → separate card semantic version | PED12 CR03/14 |
| INV-20 | Account B logs in after A → zero A personal records visible or writable | PED12 CR07/14 |
| INV-21 | Same seed + pinned template → identical question/options; session resume unchanged | PED10/12 CR09/11 |
| INV-22 | Teaching exposure overlaps held-out assessment variant → select disjoint pool or block assessment | PED10 CR10 |
| INV-23 | Streak reset or reminders disabled → no FSRS rating/access/mastery impact | PED07/09 CR13 |
| INV-24 | No audio available or speech score unvalidated → unavailable listening assessment or unscored self-practice, no fake evidence | PED04/11 CR05/10 |
| INV-25 | Syllabus version unverified → no official HSK coverage claim | PED12 CR12 |
| INV-26 | Different account exports or corrupt backup → authorization and integrity failure, no overwrite | PED12 CR14 |

These are design acceptance scenarios; not implemented tests or verified results. Requirement links are PED/CR only; full RTM after SRS recovery. Educational reviewer validates sample content, rubrics and coverage. Technical QA validates identities, graph, publication, rights, data integrity, event replay, concurrency, update and privacy.

## 12. Open decisions and risks
| ID | Decision / risk | Proposed owner / task |
|---|---|---|
| D09-01 | Syllabus edition & crosswalk; 504 project words not guaranteed full official HSK1 | PO + content reviewer 09A.04/09B |
| D09-02 | Stable sense curation and meaningVi decomposition; contextual Pinyin/tone rules | 09E/G, editorial reviewer |
| D09-03 | One level initial learning release; cross-level dependency closure and companion vs v2 package | 09A.07/09R |
| D09-04 | Default pace/time budget; 14-day exposure target vs slower default; workload constraints | PO 09C, no default change now |
| D09-05 | FSRS library/version, parameters/retention, first learning steps, exact ratings, opportunity/sibling policy | 09M, simulated workload and reference vectors |
| D09-06 | Mastery thresholds, delayed interval, prerequisite/progression rules, assessment blueprint | 09L/N, educational pilot |
| D09-07 | Offline auth expiry, revocation, logout, per-account storage, export/delete | PO/security 09A.06/07 |
| D09-08 | Distinct learning release rights, media/translation licensing, editorial review governance and rollback | 09D/R/T, rights operator |
| D09-09 | Full physical model, transaction boundaries, state retention and package size/streaming | 09A.07/09R |
| D09-10 | Low-end Android constraints, time/clock recovery and accessibility | 09A.07/09M/T, device QA |

Risks: cardinality explosion in per-word directions; data curation cost; mistaken normalization; semantic drift; rights and cross-release coupling; accidental review from practice; local account leakage; content update corrupts progress; unverifiable mastery. Mitigate with minimal card set, typed targets, explicit approval, pinned dependency closure, event idempotency, account partition and atomic activation. No new paid infrastructure. No backend personal progress API in MVP.

## 13. Developer/system-design self-review and DoD
- Preserved existing catalog IDs, append-only revisions and seals; independent learning releases are proposal not new tables. Explicit v1 manifest compatibility rather than adding unknown fields.
- Separated educational knowledge, objective, activity, instance, attempt, card definition and local state; semantic version lifecycle independent of artifact versions. Explicit ownership and cardinalities.
- Addressed session leakage, review idempotency, stale state, time anomalies, Unicode offsets, rights, rollback, account isolation, evidence independence and workload.
- All CR-01–14 and PED-01–12 have domain/invariant coverage (PED11 accessibility needs detailed UX acceptance later). 26 candidate scenarios, 10 open decisions; no invented FR assignments or performance/efficacy results.
- Worked example is authored illustration, not approved educational content. No source code, migration, schema/API contract changes, CI rerun, merge or production activation. Full SRS not inspected because not present in repo docs; recover before scope freeze.
- Next 09A.04: recover original SRS, trace each FR-018–069 and relevant NFR to these contexts, identify contradictions/gaps with PED/CR, classify MVP vs deferred and record PO decisions. 09A.05 SRS, 09A.06 scope/ownership, 09A.07 physical SDD, 09A.08 backlog/AC/DoD. Independent review before implementation; no claim of final acceptance.
