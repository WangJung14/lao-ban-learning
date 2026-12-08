# 09A.08 — Detailed Backlog, Acceptance Criteria & Definition of Done

> **2026-12-08 D1 review addendum:** [Final API/SDD reconciliation candidate](TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md) records approved product scope and newer contract/transaction research. Older candidate values and pending PO language are historical where superseded by the Decision Register and PO Scope Addendum. No FR/NFR priority change, gate waiver, technical sign-off or implementation authorization.

> **2026-12-07 PO update:** [Approved scope addendum](TASK_09_PO_SCOPE_APPROVAL_ADDENDUM.md) records all 14 product decisions and CR09-01 phase allocation. Older pending PO labels below are historical where superseded; original FR priorities and technical gate requirements remain. DEC09-12 encrypted local backup approved; optional M1+ matching/choice cloze, M2 contextual exercises, advanced essay deferred. No runtime authorization.
Date: 2026-12-06 | Version 0.1 | **BACKLOG CANDIDATE — DESIGN PHASE COMPLETE, PO/TECHNICAL APPROVAL PENDING**
Lao Ban Learning — pinned SDD commit 5cd35594ec6af4fd43d8fe1111e441f7ace4ce23. Docs branch docs/task09-pedagogical-foundation. No implementation authorization, migration, CI rerun, Jira mutation, deployment or develop merge.

## 1. Scope, dependencies and delivery lanes
Sources directly reopened: [Learning SRS v0.1](TASK_09A_05_LEARNING_SRS.md) blob c616a9b74926f02ad283d3f1f054f30b4618e5d3; [Scope & Responsibility](TASK_09A_06_MVP_SCOPE_RESPONSIBILITY_MATRIX.md) blob ed385ecc8929f5774591588614c9db22c2fffa5e; [Learning SDD v0.1](TASK_09A_07_LEARNING_SYSTEM_DESIGN_DOCUMENT.md) blob 4f8c546ae7d7334231548211d41c4a5750318948; [Backend First](BACKEND_FIRST.md). SRS keeps 52 FR (33 Must/14 Should/5 Could), 104 AC, 27 NFR/NAC, 16 proposed BR/BAC, 26 invariants, 14 decision records. This plan decomposes all 19 downstream Epic 09B–09T; cross-cutting 130-FR references are not a full product RTM. Task-level AC augment, never replace original acceptance. All estimates/assignees/sprint dates intentionally unset: logical roles only, no commitment to delivery time. No automated execution or verified user outcome in this document.
 
M1 baseline core includes all 33 Must plus applicable adjacent Must/NFR; seven Should optional after core, FR046 proposed promotion in conditional M2, 11 later items unchanged. M2 guided curriculum is separate approval, not automatically mandatory. Recovery is a special public-release gate (NFR015) despite FR095/096 Should; no silent exception. M1 needs reviewed card/rubric definitions delivered offline. SDD-ADR03 minimal companion M1 vs equivalent versioned alternative remains a new decision refinement, not approved. Keep catalog v1 strict and 32 MiB local/test compressed AND expanded, all-or-nothing rights, 500 MiB future production design ceiling only. Proposed closure budget needs approval. No server learner state/FSRS, no progress sync, no duplicate dictionary, no extra paid infra, no LLM scoring. Backend first: no edits mobile/ or admin-web/ until respective stage authorized, except isolated approved research spike outside production code; no library selection/default 7 days/20 words/90% presumed.
 
External gates:
- D0: PO approves scope/change record DEC09-01–14 including specific M1 companion refinement; design draft can be reviewed without sign-off. D1: TL/security/content review SDD and applicable per-feature G-CORE, G-MEDIA, G-STROKE, G-QUIZ, G-MEM, G-ASSESS, G-SCOPE. No code for unresolved behavior. Research/spikes only after scoped permission. DoR: approved applicable policies, dependencies, bounded input/fixture, owner, trace, acceptance expected results and target branch.
- G-INTEGRATION: prior 08/08B gate independently cleared on actual head and approved for dependent implementation/merge. Last documented a2c22b2 benchmark FULL 101 rows scoped MET, warm/merge HOLD, 12 failed rows; not rechecked this task. Do not start dependent code on an unaccepted baseline. Inventory/design can continue. No auto merge.
- BE10/11: applicable security/performance/ops and backend API freeze; production delivery/signing distinct from backend local/test. M1 runtime/Admin authorized only after M1 backend freeze; M2 only after its own approved contract. M1 backend does not depend on unapproved M2. Some mobile/native spikes needed to finalize policies: approved isolated pre-freeze compatibility research may be performed without shipping code, or return BLOCKED if evidence impossible; actual runtime tasks remain post-freeze. R.06 and S.06 cannot be declared ready if native/offline contract unresolved. No dependency cycle hidden by treating required proof as done.
- Release: actual eligible licensed data, iOS/Android real device, independently measured NFR, technical QA/content reviewer, production security/storage/signatures/ops/store gates, explicit PO. If selected M2/optional functionality, its AC becomes required for approved scope; no automatic waiver of NFR015. Prior baseline inventory is not rights or coverage evidence.

| Lane | Count | Purpose |
|---|---:|---|
| BE-DESIGN | 8 | Policy / bounded research / contract design |
| BE-M1 | 12 | Backend core content and distribution |
| BE-M2 | 11 | Conditional guided backend |
| QA-BE | 1 | Independent core backend evidence |
| QA-BE-M2 | 1 | Conditional guided backend evidence |
| GATE-BE | 1 | Backend core handoff |
| GATE-BE-M2 | 1 | Conditional guided handoff |
| M-SPIKE | 3 | Native technical spike |
| M-M1 | 17 | Core mobile runtime |
| M-OPT | 7 | Optional selected after core |
| M-RECOVERY | 1 | Recovery gate pending policy |
| M-M2 | 13 | Conditional guided mobile |
| ADMIN-M1 | 1 | Core admin web after freeze |
| ADMIN-M2 | 1 | Conditional guided admin web |
| PROD-GATE | 1 | Separate production/BE10–11 readiness |
| QA-M | 2 | Independent mobile QA and benchmark |
| QA-M2 | 1 | Conditional guided mobile QA |
| QA-CONTENT | 1 | Language/rights review |
| QA-PROD | 1 | Security/ops QA |
| RELEASE-GATE | 1 | Explicit release decision |
| RESEARCH | 1 | Optional exploratory study |
Total 86 proposed backlog items, not 86 tasks to implement now. Some tasks grouped by deliverable and must be further split if scope exceeds reviewable slice; no arbitrary estimate or assignment. External gates are not task IDs. Conditional dependencies (e.g. I.05 promotion, M2 or optional scope, recovery) are explicit in gate text, not hard edges that block unapproved features. All hard dependencies checked acyclic; readiness still depends on real policy and evidence, not graph alone.

## 2. Common Acceptance / Definition of Done
DoR: applicable DEC and ADR disposition; pinned SRS and interface; known scope and exclusions; dependencies accepted; defined positive/negative expected results; synthetic fixture and source/right references; explicit branch and owner; no code on missing policy. Review readiness = READY_FOR_REVIEW not READY_TO_CODE. BLOCKED_POLICY/DEPENDENCY/ENVIRONMENT/RIGHTS explicitly distinguish.
Common DoD for implementation: (1) trace task AC plus applicable original AC-xxx-01/02, NAC/BAC/INV; (2) additive versioned changes, no edit applied migrations, no breaking contract without approval, no new data leakage or unauthorized rights, no mobile/admin changes in BE09; (3) unit + integration/regression negative/edge tests, concurrency/crash/authorization/rights as relevant; (4) code format/lint, build/test and all required existing CI jobs on exact final SHA, no bypass; (5) developer self-review and concise change/evidence note, docs/schema/fixture updates; (6) independent QA after group, finding resolution and retest exact SHA before merge, no self-approval; (7) disabled feature flag/profile guards for local/test where applicable, no unauthorized prod activation; (8) known limits and residual risks recorded. Docs/spike tasks require reviewed evidence, reproducible commands/vectors and decision record, not production code or fabricated CI PASS. QA/gate tasks require actual independent report and evidence or HOLD. Optional/deferred cases explicitly retained; no status change to PASS without evidence.
Evidence record: task ID, task AC + original AC/NAC/BAC, commit SHA, package/release digest, environment, fixture/version, precondition, steps, expected, actual, log/artifact, status NOT_RUN/PASS/FAIL/BLOCKED_POLICY/BLOCKED_ENVIRONMENT/NOT_APPLICABLE (approved justification), defect ID, reviewer/date. Test files no credentials or unauthorized real content. Definition of group done: all applicable task/requirement AC satisfied or formally approved change, no open release-blocking findings, independent QA; no feature acceptance inferred from passing CI.
 
## 3. Dependency-first work order (topological order, not sprint calendar)
Hard dependency order generated mechanically, lane grouping recommended in release gates rather than executing every listed ID in this order. A task cannot start until both hard edges and external gates are cleared. BE-DESIGN first, backend M1 and core QA, BE10/11 handoff; conditional M2 backend can be planned/accepted independently of M1 device runtime but must not block core freeze unless approved release scope explicitly requires it. Native feasibility spikes as scoped design dependencies, full mobile after freeze; Admin after respective API freeze. Production task is BE10/11/release coordination, not BE09 implementation. 
09S.01 → 09E.01 → 09G.01 → 09K.01 → 09M.01 → 09R.01 → 09S.02 → 09E.02 → 09K.02 → 09M.02 → 09F.01 → 09H.01 → 09S.03 → 09S.04 → 09S.05 → 09R.02 → 09R.03 → 09R.04 → 09R.05 → 09R.06 → 09B.01 → 09B.02 → 09F.02 → 09G.02 → 09J.01 → 09H.02 → 09K.03 → 09L.01 → 09D.01 → 09S.07 → 09R.07 → 09T.01 → 09T.02 → 09S.06 → 09S.08 → 09R.08 → 09R.09 → 09R.10 → 09R.11 → 09D.02 → 09M.03 → 09M.04 → 09M.05 → 09C.01 → 09H.03 → 09D.03 → 09I.01 → 09I.02 → 09I.03 → 09K.04 → 09L.02 → 09N.01 → 09Q.01 → 09P.01 → 09D.04 → 09H.04 → 09I.04 → 09O.01 → 09C.02 → 09E.03 → 09P.02 → 09R.12 → 09R.13 → 09R.14 → 09B.03 → 09F.03 → 09G.03 → 09J.02 → 09H.05 → 09K.05 → 09L.03 → 09I.05 → 09D.05 → 09N.02 → 09C.03 → 09O.02 → 09S.09 → 09S.10 → 09R.15 → 09T.03 → 09T.04 → 09T.05 → 09T.06 → 09T.07 → 09T.08 → 09T.09
 
### Milestones
| Milestone | Exit and included tasks |
|---|---|
| P0 — approval/design | D0/D1, 09S.01/E.01/G.01/K.01/M.01/R.01/S.02/R.05; resolve policy and baseline integration. Read-only inventory can start before integration acceptance. |
| B1 — definitions | 09E.02/K.02/M.02/F.01/H.01; typed immutable content and reviewed fixtures. |
| B2 — authoring/publication | 09S.03–05, exact CAS/rights/closure/seal; no learner state. |
| B3 — core distribution | 09R.02–04/R.06, independent verifier and protected local/test delivery. |
| B4 — BE core handoff | 09T.01/S.06, applicable BE10/11, independent QA and API freeze. |
| B5 — guided backend (conditional) | 09B.01–02/F.02/G.02/J.01/H.02/K.03/L.01/D.01/S.07/R.07/T.02/S.08; approved M2 only. |
| M1 — runtime foundation | 09R.08–11, 09D.02, 09M.03–05, 09C.01, 09H.03. |
| M1 — complete core | 09D.03/I.01–03/K.04/L.02/N.01/Q.01/P.01/T.03; all 33 Must, actual device. |
| Optional and recovery | 09D.04/H.04/I.04/O.01/C.02/E.03/P.02 selected only; 09R.12–13 recovery policy before public release. |
| M2 — guided runtime (conditional) | 09R.14/B.03/F.03/G.03/J.02/H.05/K.05/L.03/D.05/N.02/C.03/O.02/T.04; 09I.05 if promotion approved. |
| Admin | 09S.09 after M1 API freeze; 09S.10 after M2 freeze if approved. |
| Public release | 09R.15/T.05/T.06/T.07/T.08, actual rights/device/production/QA and approval. 09T.09 optional pilot, not substitute for technical acceptance. |

## 4. Epic 09B — Curriculum & Competency

### 09B.01 — Syllabus crosswalk and curriculum scope
**Lane:** BE-M2 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.02. **External gates:** DEC06/10; G-SCOPE. **Trace:** BAC01/16; INV25; NAC016.

**Scope & deliverable:** Versioned syllabus source/crosswalk, pilot scope and coverage report.

**Acceptance criteria (proposed):**
- 09B.01-AC01: 504 project inventory distinguished from verified official syllabus.
- 09B.01-AC02: Each mapped item cites reviewed source, unresolved counts explicit.
- 09B.01-AC03: No unlicensed content or unverified full-HSK claim.

**Task-specific DoD:** Approve exact limited pilot lesson/objective scope before code; reviewer availability required. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09B.02 — Curriculum, unit and objective graph
**Lane:** BE-M2 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09B.01, 09E.02. **External gates:** G-INTEGRATION; DEC06; G-SCOPE. **Trace:** BAC01; SDD-T01/02.

**Scope & deliverable:** Typed revisions, objective target refs, ordered units and prerequisite validator.

**Acceptance criteria (proposed):**
- 09B.02-AC01: Reject self/cyclic/missing prerequisite and out-of-release references.
- 09B.02-AC02: Same lesson reuse explicit placement.
- 09B.02-AC03: Every required objective has an eligible independent check at closure validation.

**Task-specific DoD:** PG migration and DAG tests; no mandatory lockout rule guessed. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09B.03 — Curriculum and objective runtime
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.14, 09N.01. **External gates:** DEC06/07; G-SCOPE. **Trace:** BAC01; SDD-T11.

**Scope & deliverable:** Installed curriculum navigation, ordered placement and objective availability.

**Acceptance criteria (proposed):**
- 09B.03-AC01: Only pinned eligible units/lessons and exact refs shown.
- 09B.03-AC02: Prerequisite recommendations explainable, no unapproved hard lock.
- 09B.03-AC03: Missing content clearly unavailable.

**Task-specific DoD:** Device tests, no claim full HSK syllabus. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 5. Epic 09C — Learning Plan

### 09C.01 — Due today and review scope UI/runtime
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09M.05. **External gates:** G-MEM. **Trace:** FR063; INV14/20.

**Scope & deliverable:** Indexed due list, overdue/blocked states, local date display and home entry.

**Acceptance criteria (proposed):**
- 09C.01-AC01: Due list at exact approved boundary, zero due and blocked asset explained.
- 09C.01-AC02: Account B never sees A queue.
- 09C.01-AC03: Opening list never mutates schedule.

**Task-specific DoD:** Reference clock and owner isolation tests, no adaptive plan requirement yet. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09C.02 — Optional topic-filtered reviews
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09C.01. **External gates:** optional after core approval. **Trace:** FR068; INV01/20.

**Scope & deliverable:** Topic selector on existing pinned scope.

**Acceptance criteria (proposed):**
- 09C.02-AC01: Multi-topic word shares one card state.
- 09C.02-AC02: Stale/empty scope explained.
- 09C.02-AC03: No duplicate enrollment or cross-account lookup.

**Task-specific DoD:** Queue/filter regression. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09C.03 — Configurable daily learning plan
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09C.01, 09D.05, 09N.02. **External gates:** DEC01/07; G-SCOPE. **Trace:** BAC09; FR003-005/007/008/072/083 adjacent TBD; INV14.

**Scope & deliverable:** Plan/time budget, distinct new-word target and replan policy.

**Acceptance criteria (proposed):**
- 09C.03-AC01: Approved presets and default only.
- 09C.03-AC02: Missed day preserves backlog and history.
- 09C.03-AC03: Due-first within budget, no enforced 14-day mastery deadline.

**Task-specific DoD:** Fixed-time deterministic plan tests, PO approves override/day boundary. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 6. Epic 09D — Lesson Content

### 09D.01 — Guided lesson assembly and closure
**Lane:** BE-M2 | **Responsible:** B/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09B.02, 09K.03, 09L.01. **External gates:** DEC06/13; G-SCOPE. **Trace:** BAC01/02/08; SDD-T02.

**Scope & deliverable:** Ordered lesson placements and closure validator for intro/guided/independent activities.

**Acceptance criteria (proposed):**
- 09D.01-AC01: Reject missing objective check, dangling activity or repeated ambiguous placement.
- 09D.01-AC02: Edit new draft revision does not mutate catalog seal.
- 09D.01-AC03: Review binds exact digest and coverage.

**Task-specific DoD:** End-to-end synthetic lesson closure, language reviewer approval. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09D.02 — Local session lifecycle and persistent question cursor
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.10, 09R.11. **External gates:** G-CORE; SR03/05. **Trace:** FR018/019/020; BAC08; SDD-T07/09.

**Scope & deliverable:** Session repository, pin/seed/cursor/mode, resume/abort and prompt event primitives.

**Acceptance criteria (proposed):**
- 09D.02-AC01: Create only for valid learner and eligible scope, zero items explained.
- 09D.02-AC02: Crash/pause resumes same generation and order, terminal never reopens.
- 09D.02-AC03: Flip/reveal/navigation no schedule write, persist assistance before scoring.

**Task-specific DoD:** SQLite tests incl stale owner/session epoch, resume and rollback. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09D.03 — Flashcard runtime and rating workflow
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.02, 09M.05, 09C.01, 09H.03. **External gates:** G-CORE/G-MEM/G-MEDIA. **Trace:** FR018-023; SDD-T06/07.

**Scope & deliverable:** Flashcard start/resume, front/back, previous/next, audio, four rating controls.

**Acceptance criteria (proposed):**
- 09D.03-AC01: Recall-then-reveal self-rating classified separately from objective correctness.
- 09D.03-AC02: Rated opportunity read-only on back, rapid taps retry same event.
- 09D.03-AC03: Save failure retains card, advance only after receipt.

**Task-specific DoD:** Device workflow and persisted state tests; zero extra review from flip or navigation. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09D.04 — Optional Flashcard shuffle
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09D.03. **External gates:** optional after core approval. **Trace:** FR025; INV21.

**Scope & deliverable:** Persisted seeded shuffle respecting due ordering policy.

**Acceptance criteria (proposed):**
- 09D.04-AC01: Every intended opportunity appears once and resume retains order.
- 09D.04-AC02: Due/relearning priority not violated.
- 09D.04-AC03: Shuffle has no new rating effect.

**Task-specific DoD:** Optional test evidence only, not M1 gate. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09D.05 — Guided lesson execution and recovery
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09B.03, 09K.05, 09L.03, 09D.02. **External gates:** DEC06; G-SCOPE. **Trace:** BAC01/08; SDD-T07/09.

**Scope & deliverable:** Intro/guided/independent/context activity sequence, progress and resume.

**Acceptance criteria (proposed):**
- 09D.05-AC01: All required objective checks present.
- 09D.05-AC02: Session pins order and content, resume after crash.
- 09D.05-AC03: Completion does not auto-rate FSRS, missing modality explicit.

**Task-specific DoD:** Complete reviewed pilot lesson flow offline, no full-course claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 7. Epic 09E — Vocabulary Learning

### 09E.01 — Lexical target identity and primary-sense policy
**Lane:** BE-DESIGN | **Responsible:** B/E/PO | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09S.01. **External gates:** DEC02/10; G-MEM/G-QUIZ. **Trace:** BAC03/12; FR061; INV01/05/19.

**Scope & deliverable:** Reviewed target semantics, eligibility/coverage rules and fixtures for polysemy and contextual readings.

**Acceptance criteria (proposed):**
- 09E.01-AC01: Same stable word across topics maps to one primary target per release under approved policy.
- 09E.01-AC02: Ambiguous or missing approved sense is explicit blocked coverage, not silent drop.
- 09E.01-AC03: Editorial-only correction and changed meaning classified separately.

**Task-specific DoD:** PO granularity and reviewer evidence recorded; no bulk automatic splitting of meaningVi. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09E.02 — Target persistence and validation
**Lane:** BE-M1 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.02. **External gates:** G-INTEGRATION; G-CORE; G-MEM. **Trace:** FR061; BAC03; NAC006; SDD-T01/03.

**Scope & deliverable:** Additive target/revision schema, domain/use case/JDBC ports, synthetic fixture.

**Acceptance criteria (proposed):**
- 09E.02-AC01: Reject duplicate primary bindings, wrong word identity/revision and malformed provenance.
- 09E.02-AC02: Immutable revisions reject update/delete.
- 09E.02-AC03: Valid approved target resolves exact catalog revision, no second dictionary.

**Task-specific DoD:** Fresh/upgrade PG tests, ArchUnit, reviewed target coverage report. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09E.03 — Optional single personal notebook
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09N.01, 09R.10. **External gates:** DEC05 optional approval. **Trace:** BAC10; FR014/017 adjacent; INV15/20.

**Scope & deliverable:** Owner-local bookmark and explicit enrollment action using approved target.

**Acceptance criteria (proposed):**
- 09E.03-AC01: Repeated save dedup, saving never auto-enrolls.
- 09E.03-AC02: Uninstalled or retired target shown unresolved.
- 09E.03-AC03: Explicit enroll valid eligible target only.

**Task-specific DoD:** No custom decks/imports or notes expansion; owner test. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 8. Epic 09F — Character Learning

### 09F.01 — Character occurrence and stroke eligibility contract
**Lane:** BE-M1 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.02. **External gates:** G-STROKE; G-INTEGRATION. **Trace:** FR036/038/040/043; BAC05; NAC006/007; SDD-T05.

**Scope & deliverable:** Existing character revision/stroke references, verified ordered occurrence fixtures and coverage report.

**Acceptance criteria (proposed):**
- 09F.01-AC01: Repeated Han characters preserved by position including supplementary Unicode.
- 09F.01-AC02: Missing/corrupt stroke or inconsistent count blocks appropriate content.
- 09F.01-AC03: No inferred stroke or unapproved components.

**Task-specific DoD:** Reuse existing media/character APIs; exact revision and rights tests; no corpus rewrite. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09F.02 — Reviewed character components and confusable sets
**Lane:** BE-M2 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09F.01, 09B.02. **External gates:** DEC06/04; G-SCOPE. **Trace:** BAC05; INV05/08.

**Scope & deliverable:** Typed component/confusable knowledge records, provenance and validator.

**Acceptance criteria (proposed):**
- 09F.02-AC01: Reject unsupported radical/decomposition, cycle or unreviewed claims.
- 09F.02-AC02: Exact character revision and context references.
- 09F.02-AC03: No tracing credited as independent writing.

**Task-specific DoD:** Editorially reviewed small sample, no complete etymology corpus. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09F.03 — Character components and confusable practice runtime
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.14, 09F.02, 09I.03. **External gates:** DEC06; G-SCOPE. **Trace:** BAC05; INV05/08.

**Scope & deliverable:** Reviewed component/contrast view and practice activity.

**Acceptance criteria (proposed):**
- 09F.03-AC01: Verified component refs only.
- 09F.03-AC02: Confusable answers scored via approved rubric.
- 09F.03-AC03: Practice never auto-updates schedule.

**Task-specific DoD:** No FR045 colored-radical promotion; language and device review. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 9. Epic 09G — Pinyin & Tone

### 09G.01 — Pinyin and reading normalization contract
**Lane:** BE-DESIGN | **Responsible:** B/E | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09E.01. **External gates:** G-QUIZ; DEC02/03. **Trace:** FR051; BAC04/07; INV05/07.

**Scope & deliverable:** Typed lexical vs contextual reading contract, golden normalization examples.

**Acceptance criteria (proposed):**
- 09G.01-AC01: Preserve required tones and ü, reject wrong tone.
- 09G.01-AC02: Lexical and surface readings use explicitly approved rubric, not search accent stripping.
- 09G.01-AC03: Handle canonical NFC and allowed tone-number variants per reviewed rules.

**Task-specific DoD:** Golden fixtures approved by language reviewer; unapproved variants not accepted. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09G.02 — Pinyin and tone foundation content
**Lane:** BE-M2 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09G.01, 09B.02. **External gates:** DEC06/10; G-SCOPE. **Trace:** BAC04; INV05/24.

**Scope & deliverable:** Reviewed phonetic contrast items and objective mapping.

**Acceptance criteria (proposed):**
- 09G.02-AC01: Lexical vs spoken forms labeled.
- 09G.02-AC02: Correct/incorrect examples with approved rubric.
- 09G.02-AC03: Missing eligible audio blocks scored listening, no ASR score.

**Task-specific DoD:** Verified small curriculum sample and typed golden fixture. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09G.03 — Pinyin and tone foundation exercises
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.14, 09G.02, 09K.04. **External gates:** DEC06; G-SCOPE. **Trace:** BAC04; SDD-T04/05.

**Scope & deliverable:** Pinned phonetic contrast activities and feedback.

**Acceptance criteria (proposed):**
- 09G.03-AC01: Lexical vs surface tone correctly identified.
- 09G.03-AC02: Missing audio blocks assessed listening.
- 09G.03-AC03: No speech score without validated method.

**Task-specific DoD:** Reviewed contrast tests and native audio workflow. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 10. Epic 09H — Listening

### 09H.01 — Audio asset eligibility and reading linkage
**Lane:** BE-M1 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.02, 09G.01. **External gates:** G-MEDIA; G-INTEGRATION. **Trace:** FR021/028/030/052; BAC04; NAC007/016; SDD-T05.

**Scope & deliverable:** Pinned default audio references and reviewed reading/rights fixtures.

**Acceptance criteria (proposed):**
- 09H.01-AC01: Approved exact word/context reading maps to eligible audio.
- 09H.01-AC02: Same-hash distinct asset decisions checked separately.
- 09H.01-AC03: Missing/corrupt/revoked audio explicitly unavailable, no unrelated TTS fallback.

**Task-specific DoD:** Coverage report distinguishes verified vs missing and rights; no production data claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09H.02 — Contextual listening asset definitions
**Lane:** BE-M2 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09H.01, 09J.01, 09G.02. **External gates:** DEC06/10; G-SCOPE. **Trace:** BAC04/06; NAC007/016.

**Scope & deliverable:** Utterance audio associations, context and lexical/surface reading metadata.

**Acceptance criteria (proposed):**
- 09H.02-AC01: Exact segment/audio relationship and rights checked independently.
- 09H.02-AC02: Optional included asset revoked blocks whole proposed package.
- 09H.02-AC03: Missing audio cannot produce listening score.

**Task-specific DoD:** Reviewed approved asset fixtures and same-hash independent rights tests. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09H.03 — Offline audio playback and replay
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.10, 09R.11, 09H.01. **External gates:** G-MEDIA. **Trace:** FR021/028/029/030; NAC003/007; SDD-T05.

**Scope & deliverable:** Expo Audio wrapper for exact pinned audio, replay and lifecycle.

**Acceptance criteria (proposed):**
- 09H.03-AC01: Airplane mode plays verified local bytes, no unrelated asset.
- 09H.03-AC02: Missing/corrupt/revoked-by-local-policy media explicit.
- 09H.03-AC03: Playback/replay no review mutation and no answer leak in prompt.

**Task-specific DoD:** Actual device playback and resource/error tests; benchmark protocol T.06. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09H.04 — Optional playback speed and autoplay
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09H.03, 09D.03. **External gates:** optional after core approval. **Trace:** FR031/032; INV09/24.

**Scope & deliverable:** Supported local speed and opt-in autoplay preferences.

**Acceptance criteria (proposed):**
- 09H.04-AC01: Unsupported speed safe, setting off obeyed.
- 09H.04-AC02: Autoplay never reveals assessed answer.
- 09H.04-AC03: No scheduler update.

**Task-specific DoD:** Device controls and mode tests, no audio synthesis. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09H.05 — Contextual listening practice
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09H.03, 09R.14, 09H.02, 09J.02. **External gates:** DEC06; G-SCOPE. **Trace:** BAC04/06; SDD-T05.

**Scope & deliverable:** Utterance playback and guided comprehension prompts.

**Acceptance criteria (proposed):**
- 09H.05-AC01: Exact segment and reading with eligible audio.
- 09H.05-AC02: Missing asset no fabricated result, transcript reveal tracked.
- 09H.05-AC03: No scheduling from ordinary listening practice.

**Task-specific DoD:** Device airplane-mode test and reviewed rubric. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 11. Epic 09I — Handwriting

### 09I.01 — Hanzi Writer and safe WebView spike
**Lane:** M-SPIKE | **Responsible:** M/E/TL | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.06, 09F.01. **External gates:** G-STROKE; SPK06. **Trace:** FR036/039/040; SDD-T05; NAC011.

**Scope & deliverable:** Bundled offline JS/native bridge, matcher tolerance vectors and accessibility plan.

**Acceptance criteria (proposed):**
- 09I.01-AC01: Trusted bundle only, no remote navigation or unvalidated bridge data.
- 09I.01-AC02: Golden correct/wrong order/shape differentiated under reviewed tolerance.
- 09I.01-AC03: Missing/malformed/oversized stroke rejected.

**Task-specific DoD:** Actual Android/iOS proof and reviewer-approved matcher policy before scored trace. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09I.02 — Stroke DEMO and ordered character occurrence view
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09I.01, 09R.10, 09R.11. **External gates:** G-STROKE. **Trace:** FR036/037/038/043; SDD-T05.

**Scope & deliverable:** Animation, replay, reviewed count, character occurrence navigator.

**Acceptance criteria (proposed):**
- 09I.02-AC01: Guest eligible public demo creates zero learner records.
- 09I.02-AC02: Repeated 谢谢 positions both displayed in exact order.
- 09I.02-AC03: Invalid data no fake animation or count.

**Task-specific DoD:** Device/demo tests including public-only owner context. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09I.03 — TRACE practice, feedback and canvas recovery
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09I.02, 09D.02. **External gates:** G-STROKE. **Trace:** FR039/040/041/042; BAC05; SDD-T05/07.

**Scope & deliverable:** Interactive trace, error-specific hints, restart, assisted attempt records.

**Acceptance criteria (proposed):**
- 09I.03-AC01: Approved matcher distinguishes correct/incorrect order and shape.
- 09I.03-AC02: Hint recorded before retry, clear resets canvas not fabricated mastery.
- 09I.03-AC03: Learner-only trace and no FSRS mutation.

**Task-specific DoD:** Real touch tests, golden fixtures, WebView failure and auth switch regression. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09I.04 — Optional animation speed and writing statistics
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09I.03, 09Q.01. **External gates:** optional after core approval. **Trace:** FR044/047; INV08/16.

**Scope & deliverable:** Animation speed/reduced motion, local error counts.

**Acceptance criteria (proposed):**
- 09I.04-AC01: Speed affects demo only.
- 09I.04-AC02: Counts reconcile after restart without double count.
- 09I.04-AC03: Owner-scoped stats no independent writing claim.

**Task-specific DoD:** Device evidence and projection tests, no FR048 promotion. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09I.05 — Unaided handwriting — proposed FR046 promotion
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09I.03, 09R.14. **External gates:** DEC04 explicit promotion; G-STROKE. **Trace:** FR046; BAC05/11; SDD-T05.

**Scope & deliverable:** Blank-model writing prompt, approved tolerance and evidence classification.

**Acceptance criteria (proposed):**
- 09I.05-AC01: No visible answer/model until approved reveal.
- 09I.05-AC02: Hints mark assisted, no independent credit.
- 09I.05-AC03: Independent stroke matching not broad handwriting proficiency.

**Task-specific DoD:** PO promotion recorded; retain Should label unless signed change; device/educational review. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 12. Epic 09J — Grammar & Sentences

### 09J.01 — Grammar, dialogue and Unicode token-span content
**Lane:** BE-M2 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09B.02, 09E.02. **External gates:** DEC06/10; G-SCOPE. **Trace:** BAC06; INV06/17.

**Scope & deliverable:** Passage/segment/grammar revisions, typed token span/translation refs.

**Acceptance criteria (proposed):**
- 09J.01-AC01: NFC codepoint offsets exact with supplementary Han, overlap/mismatch rejected.
- 09J.01-AC02: Pinned sense, context and reviewed translation.
- 09J.01-AC03: No copied competitor text or unlicensed media.

**Task-specific DoD:** Reviewed original examples, Java/TS offset vectors and closure tests. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09J.02 — Contextual grammar and dialogue reader
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.14, 09J.01, 09K.04. **External gates:** DEC06; G-SCOPE. **Trace:** BAC06; INV06.

**Scope & deliverable:** Pinned passage/grammar activities, token lookup and optional Pinyin.

**Acceptance criteria (proposed):**
- 09J.02-AC01: Tap exact codepoint span resolves correct sense, return to passage position.
- 09J.02-AC02: Missing/retired target visible not fuzzy lookup.
- 09J.02-AC03: Approved translation and sentence variants only.

**Task-specific DoD:** Unicode and real device reader tests, no copied content. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 13. Epic 09K — Exercise Engine

### 09K.01 — Core quiz and rubric policy
**Lane:** BE-DESIGN | **Responsible:** B/E/TL | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09E.01, 09G.01. **External gates:** DEC03; G-QUIZ. **Trace:** FR049-054; BAC07/08; SDD-T04.

**Scope & deliverable:** Four prompt kinds, accepted-answer normalization, distractor and learned-pool rules, test corpus.

**Acceptance criteria (proposed):**
- 09K.01-AC01: Reject equivalent gloss, homophone and normalized duplicate choices unless explicit context disambiguates.
- 09K.01-AC02: Insufficient options produces approved alternate or explicit unavailable.
- 09K.01-AC03: Distinguish immediate practice feedback from optional held-out checkpoint, no auto FSRS rating.

**Task-specific DoD:** Rubric, learned-set and denominator expected results approved before implementation. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09K.02 — Rubric and quiz-template persistence
**Lane:** BE-M1 | **Responsible:** B/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09E.02. **External gates:** G-QUIZ; G-INTEGRATION. **Trace:** FR049-052; BAC07; SDD-T04.

**Scope & deliverable:** Typed rubric/template revisions, validators and golden fixtures.

**Acceptance criteria (proposed):**
- 09K.02-AC01: Reject answer normalization collisions, ambiguous variants, missing media and arbitrary executable payloads.
- 09K.02-AC02: Four core kinds validate exact target/rubric.
- 09K.02-AC03: Changed semantics produce new revision/digest.

**Task-specific DoD:** PG/domain tests with approved negative fixtures, versioned contract unchanged without review. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09K.03 — Guided activity and question variants
**Lane:** BE-M2 | **Responsible:** B/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09B.02, 09F.02, 09G.02, 09J.01, 09H.02, 09K.02. **External gates:** DEC03/06; G-SCOPE/G-QUIZ. **Trace:** BAC01/06/07/08; SDD-T04/07.

**Scope & deliverable:** Typed activity placements, variants, rubric and TRAINING/HELD_OUT marker.

**Acceptance criteria (proposed):**
- 09K.03-AC01: Reject duplicate accepted distractor, arbitrary code and objective mismatch.
- 09K.03-AC02: Fixed seed/version contract reproducible.
- 09K.03-AC03: Held-out semantic prompt duplicates excluded from practice pool.

**Task-specific DoD:** Review disjoint pool and typed variant schema; no high-stakes certification. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09K.04 — Deterministic four-direction exercise runtime
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.02, 09H.03, 09K.02. **External gates:** G-QUIZ. **Trace:** FR049/050/051/052/053; BAC07; SDD-T04.

**Scope & deliverable:** Typed generator/normalizer, approved pool selection, persisted options and seed.

**Acceptance criteria (proposed):**
- 09K.04-AC01: Four baseline kinds match pinned rubric.
- 09K.04-AC02: Homophones/polysemy/collisions rejected or approved alternative.
- 09K.04-AC03: Same pinned seed/inputs and resumed session produce same stored options, no unapproved items.

**Task-specific DoD:** Cross-language vectors and device offline generation; no LLM. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09K.05 — Guided exercise and variant runtime
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09K.04, 09R.14, 09K.03, 09F.03, 09G.03, 09J.02, 09H.05. **External gates:** DEC03/06; G-SCOPE. **Trace:** BAC07/08; SDD-T04/07.

**Scope & deliverable:** Typed activity runtime and variant selection.

**Acceptance criteria (proposed):**
- 09K.05-AC01: Deterministic pinned variants, no training/held-out leak.
- 09K.05-AC02: Assistance events persisted before attempt.
- 09K.05-AC03: Unsupported type fails closed rather than wrong score.

**Task-specific DoD:** Approved variant golden tests; no generic DSL. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 14. Epic 09L — Assessment

### 09L.01 — Checkpoint blueprint and evidence contract
**Lane:** BE-M2 | **Responsible:** B/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09K.03. **External gates:** DEC03/07; G-ASSESS. **Trace:** BAC11; INV22; SDD-T07.

**Scope & deliverable:** Reviewed assessment blueprint, coverage/selection/score policy candidate.

**Acceptance criteria (proposed):**
- 09L.01-AC01: No hints/answer reveal before held-out completion.
- 09L.01-AC02: Reject incomplete objective coverage or exposed variants.
- 09L.01-AC03: Abort/unscored distinguished, no FSRS mutation.

**Task-specific DoD:** Approved scoring and evidence semantics, not official exam readiness. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09L.02 — Practice quiz scoring, feedback and history
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09K.04. **External gates:** G-QUIZ. **Trace:** FR054/055/056; BAC08/11; SDD-T07.

**Scope & deliverable:** Quiz submit, immediate feedback, score denominator, history and wrong-answer review.

**Acceptance criteria (proposed):**
- 09L.02-AC01: Score from committed rubric and attempts, incomplete/unscored explicit.
- 09L.02-AC02: Wrong answer review matches pinned historical variant, restricted content safe.
- 09L.02-AC03: Quiz produces zero FSRS events even when answered correctly.

**Task-specific DoD:** Crash/restart and account switch tests, no independent checkpoint claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09L.03 — Independent held-out checkpoint runtime
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09K.05, 09L.01. **External gates:** DEC03/07; G-ASSESS. **Trace:** BAC11; INV22; SDD-T07.

**Scope & deliverable:** Checkpoint selection, no hints, end feedback, result and abort handling.

**Acceptance criteria (proposed):**
- 09L.03-AC01: Insufficient independent coverage blocks assessment.
- 09L.03-AC02: First unaided attempt only, held-out fingerprint disjoint.
- 09L.03-AC03: Zero FSRS updates, no official certification claim.

**Task-specific DoD:** Approved rubric and independent QA fixture. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 15. Epic 09M — FSRS

### 09M.01 — FSRS library and scheduling policy spike
**Lane:** BE-DESIGN | **Responsible:** TL/M/B | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09E.01. **External gates:** DEC11/02; approved isolated spike only. **Trace:** FR022/061-069; BAC12; SDD-T06; SPK01.

**Scope & deliverable:** Candidate TS library/license/version comparison, reference vectors, retention/workload simulation, decision record.

**Acceptance criteria (proposed):**
- 09M.01-AC01: Compare maintained candidate against reference vectors including Again/relearning, same-day and upgrades.
- 09M.01-AC02: Report 504/10k, 1 vs optional additional card workload using explicit assumptions.
- 09M.01-AC03: Record rating eligibility, time/clock and enrollment policy or mark unresolved.

**Task-specific DoD:** No production setting or mobile code committed in BE09; approved reproducible isolated spike artifact; no guessed retention/defaults. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09M.02 — Card definitions and review-policy content contract
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09E.02, 09K.02, 09M.01. **External gates:** G-MEM; G-INTEGRATION. **Trace:** FR061/069; BAC12; SDD-T03/06.

**Scope & deliverable:** Card definitions/semantic versions, policy records and compatibility decisions.

**Acceptance criteria (proposed):**
- 09M.02-AC01: One eligible primary card per approved word target, no duplicate topic card.
- 09M.02-AC02: Equivalent editorial revisions need explicit compatibility and preserve semantic identity.
- 09M.02-AC03: Changed meaning/direction/rubric creates new version with history contract intact.

**Task-specific DoD:** No FSRS execution or user card state in backend; exact FK and immutable version tests. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09M.03 — FSRS adapter and state schema
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.09, 09M.01, 09M.02. **External gates:** G-MEM; DEC11. **Trace:** FR061/062/064/069; BAC12; SDD-T06.

**Scope & deliverable:** Pinned TS dependency, typed finite scheduler serialization, card enrollment and golden vectors.

**Acceptance criteria (proposed):**
- 09M.03-AC01: Approved first enrollment unique across topic/release.
- 09M.03-AC02: Known vectors match approved algorithm/config, algorithm version recorded.
- 09M.03-AC03: Incompatible card semantic version not assigned prior state, reject invalid time/state.

**Task-specific DoD:** Lockfile/license review, reference-vector unit and SQLite tests; no invented equations. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09M.04 — Atomic Review Event, opportunity and receipt transaction
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09M.03, 09D.02. **External gates:** G-MEM; DEC11. **Trace:** FR022/023/064/066; BAC12; NAC005; SDD-T06.

**Scope & deliverable:** Review repository, idempotency/unique fence, state CAS, immutable receipt, evidence invalidation.

**Acceptance criteria (proposed):**
- 09M.04-AC01: Same event/payload returns exact old receipt, different payload conflicts.
- 09M.04-AC02: Two IDs same opportunity and stale state cannot double-update.
- 09M.04-AC03: Crash before commit rolls all back, after commit retry no duplicate.

**Task-specific DoD:** Fault injection and actual SQLite concurrent submissions, self-review and independent regression fixture. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09M.05 — Due/relearning queue and scheduler history integration
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09M.04. **External gates:** G-MEM. **Trace:** FR061-066/069; BAC12; SDD-T06.

**Scope & deliverable:** Approved due ordering, same-day/relearning opportunity generation, history query.

**Acceptance criteria (proposed):**
- 09M.05-AC01: Again follows approved steps without duplicate card, only new eligible opportunity.
- 09M.05-AC02: Clock anomalies block safely, local date boundary correct.
- 09M.05-AC03: History versions and due values reconcile with committed events.

**Task-specific DoD:** Deterministic queue tests, backlog and missing content explicit; no auto-rating. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 16. Epic 09N — Mastery

### 09N.01 — Basic learned and recall evidence definitions
**Lane:** M-M1 | **Responsible:** M/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.03, 09L.02, 09I.03. **External gates:** DEC07; G-CORE. **Trace:** FR070/071/073 adjacent; BAC11; SDD-T07/11.

**Scope & deliverable:** Local distinct exposed/learned/reviewed indicators with approved definitions and evidence provenance.

**Acceptance criteria (proposed):**
- 09N.01-AC01: Unknown not zero/mastered, self-rating not objective correctness.
- 09N.01-AC02: No mastery inference from trace, XP or raw completion.
- 09N.01-AC03: Counts deduplicate word identity across topics.

**Task-specific DoD:** Approved evidence policy, projection tests from factual events. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09N.02 — Objective-specific evidence and mastery projection
**Lane:** M-M2 | **Responsible:** M/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09N.01, 09L.03, 09D.05. **External gates:** DEC07; G-ASSESS. **Trace:** BAC11; INV16/19/22.

**Scope & deliverable:** Semantic evidence categories, delayed/transfer tags, rebuildable projection.

**Acceptance criteria (proposed):**
- 09N.02-AC01: Separate independent/assisted/self-rated and unknown.
- 09N.02-AC02: Compatible evidence only, versioned policy and no arbitrary percentages.
- 09N.02-AC03: Duplicate source evidence counted once.

**Task-specific DoD:** Rubric and threshold policy approved; independent writing unknown unless I.05 accepted. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 17. Epic 09O — Adaptive Learning

### 09O.01 — Optional weak-word targeted practice
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09N.01, 09L.02, 09C.01. **External gates:** optional after core approval. **Trace:** FR067; INV10/16.

**Scope & deliverable:** Explainable weak-word queue from eligible error evidence.

**Acceptance criteria (proposed):**
- 09O.01-AC01: Repeated wrong items suggested deterministically.
- 09O.01-AC02: Missing data yields no suggestion.
- 09O.01-AC03: No fake FSRS ratings or due-state override.

**Task-specific DoD:** Practice-mode regression and owner tests; FR048 writing recommendations remain later. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09O.02 — Rule-based adaptive workload and targeted recommendation
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09C.03, 09N.02. **External gates:** DEC01/07; G-SCOPE. **Trace:** BAC09/11; SDD-T11.

**Scope & deliverable:** Transparent workload and error-based recommendation rules.

**Acceptance criteria (proposed):**
- 09O.02-AC01: Over-budget due work pauses introductions per policy.
- 09O.02-AC02: Explain recommendation, explicit replan.
- 09O.02-AC03: No hidden rating or access penalty, no ML service.

**Task-specific DoD:** Simulation and regression tests; no exact efficacy claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 18. Epic 09P — Motivation

### 09P.01 — Core accessibility and non-punitive interaction
**Lane:** M-M1 | **Responsible:** M/Q consult | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.03, 09I.03, 09L.02, 09Q.01. **External gates:** G-CORE. **Trace:** BAC14; NAC010/013; SDD-T12.

**Scope & deliverable:** Font scaling, labels, contrast, reduced motion, one-hand flows.

**Acceptance criteria (proposed):**
- 09P.01-AC01: Core actions usable with approved accessibility settings, errors not color-only.
- 09P.01-AC02: Reminder/streak absence never restricts learning.
- 09P.01-AC03: Document prompt accommodations without misrepresenting skill.

**Task-specific DoD:** Actual device accessibility evidence and agreed usability protocol. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09P.02 — Optional local goals and reminders
**Lane:** M-OPT | **Responsible:** M | **Initial status:** OPTIONAL — not scheduled

**Dependencies:** 09P.01, 09Q.01. **External gates:** approved optional scope; DEC01 if goal changes. **Trace:** BAC14; FR083/084 adjacent.

**Scope & deliverable:** Local opt-in reminder and simple goal controls.

**Acceptance criteria (proposed):**
- 09P.02-AC01: Disable cancels local reminder, no external push.
- 09P.02-AC02: No streak punishment or schedule mutation.
- 09P.02-AC03: Goal respects approved plan/defaults.

**Task-specific DoD:** Privacy and permission checks, no server notification service. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 19. Epic 09Q — Learning Analytics

### 09Q.01 — Local session results and daily history
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09N.01, 09M.05, 09L.02. **External gates:** G-CORE. **Trace:** FR024/055/056/066; FR070/071/073 adjacent; NAC012.

**Scope & deliverable:** Flashcard results, daily history, quiz and review summaries.

**Acceptance criteria (proposed):**
- 09Q.01-AC01: Distinct word/card/review/attempt totals reconcile to stored records.
- 09Q.01-AC02: Abort/partial distinct, opening results does not mutate events.
- 09Q.01-AC03: No personal telemetry or cross-owner history.

**Task-specific DoD:** SQLite aggregation tests, network audit and device workflow. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 20. Epic 09R — Offline & Versioning

### 09R.01 — Companion contract, trust and resource design spike
**Lane:** BE-DESIGN | **Responsible:** TL/B/P/M | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09S.01, 09E.01, 09K.01, 09M.01. **External gates:** DEC09/08; G-SCOPE; SPK05 design only. **Trace:** BAC02/13; NAC018/019/021/022; SDD-T08/09.

**Scope & deliverable:** Decision on M1 definition delivery vs versioned alternative, exact dependency envelope, size/closure/staging budget and canonical vectors.

**Acceptance criteria (proposed):**
- 09R.01-AC01: Catalog v1 schema unchanged and unknown fields rejected.
- 09R.01-AC02: Demonstrate design covers exact card/rubric pins offline before M2, without silent promotion.
- 09R.01-AC03: Specify actual compressed/expanded limit, combined budget approval and detached signature/rollback trust separately.

**Task-specific DoD:** PO chooses M1 definition format, review immutable pins, signed production descriptor and bounded verifier threat model. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.02 — Core definition companion build and artifact registry
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.05, 09R.01. **External gates:** G-INTEGRATION; DEC09; G-CORE. **Trace:** BAC02/13; NAC018/021; SDD-T08.

**Scope & deliverable:** Bounded staged builder, immutable descriptor, rightsDigest, package endpoint.

**Acceptance criteria (proposed):**
- 09R.02-AC01: Recheck rights and admin before commit and cache return.
- 09R.02-AC02: Actual compressed and expanded limits enforced including manifest, same-hash rights not bypassed.
- 09R.02-AC03: Exact retry dedup verified bytes, corrupt artifact safely retired per audited recovery.

**Task-specific DoD:** No DB connection during large I/O, no 500 MiB bytea, local/test only; race/corruption/busy tests. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.03 — Independent companion verifier and fixture interoperability
**Lane:** BE-M1 | **Responsible:** P/B/Q consult | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.02. **External gates:** G-INTEGRATION; approved format. **Trace:** BAC13; NAC018/021; SDD-T08.

**Scope & deliverable:** Python verifier, golden Java/Python/TS-compatible manifest/hash fixtures, synthetic ZIP artifact.

**Acceptance criteria (proposed):**
- 09R.03-AC01: Reject wrong hash/schema/dependency, duplicate JSON keys, unsafe paths and spoofed size/bounded decompression/CRC.
- 09R.03-AC02: Reject unknown files and missing declared entries, stale refs and capability mismatch.
- 09R.03-AC03: Verify actual server artifact using independent verifier with structured failure.

**Task-specific DoD:** Artifact and verifier logs exact SHA; test actual output bounds not merely central-directory lengths. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.04 — Authorized distribution discovery and download
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.02, 09R.03. **External gates:** G-INTEGRATION; DEC08/09; G-CORE. **Trace:** BAC13; NAC017/018/021; SDD-T08.

**Scope & deliverable:** Candidate level distribution and companion download API, compatibility negotiation, local/test feature guards.

**Acceptance criteria (proposed):**
- 09R.04-AC01: Guest/invalid actor denied, active eligible actor gets exact dependency descriptor.
- 09R.04-AC02: Revocation/retirement/corruption after discovery fails closed on download, no cached 304 bypass.
- 09R.04-AC03: Unsupported app/format rejected, old catalog v1 endpoints unchanged.

**Task-specific DoD:** HTTP security/integration tests and disabled/prod guard even when flag requested true; no public object URL. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.05 — Offline entitlement and native trust threat spike
**Lane:** BE-DESIGN | **Responsible:** TL/B/M | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09R.01. **External gates:** DEC08; approved isolated spike only; SPK04. **Trace:** NAC004/017/023/024; BAC13/15; SDD-T10.

**Scope & deliverable:** Offline grant claims, key separation, device binding and trusted-time options, threat model and test protocol.

**Acceptance criteria (proposed):**
- 09R.05-AC01: Distinguish online JWT/refresh from signed offline grant.
- 09R.05-AC02: Show limitations on reboot/time rollback/rooted device, require reconnect when uncertain.
- 09R.05-AC03: Choose or block max lease/clock/revocation policy based on evidence, no silent 7-day default.

**Task-specific DoD:** Security/PO approval required, no native capability claims before device test; no mobile repo implementation in BE09. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.06 — Server offline-entitlement issuance contract
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.04, 09R.05. **External gates:** G-INTEGRATION; DEC08 approved; security review. **Trace:** NAC004/023/024; BAC13; SDD-T10.

**Scope & deliverable:** Local/test issuance endpoint and signed synthetic grant verification vectors, key config and audit policy.

**Acceptance criteria (proposed):**
- 09R.06-AC01: Active session/owner and live eligible scope required.
- 09R.06-AC02: wrong scope, stale or revoked actor refused.
- 09R.06-AC03: Bounded expiry and key/audience/env validation, no client HMAC server secret or offline renewal.
- 09R.06-AC04: Production disabled until signing/native checks.

**Task-specific DoD:** Synthetic key fixtures only, secrets redacted, denial/race tests; actual device enforcement later. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.07 — M2 companion capability and compatibility extension
**Lane:** BE-M2 | **Responsible:** B/P | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.04, 09S.07. **External gates:** DEC09; G-INTEGRATION. **Trace:** BAC13; NAC018/019/021; SDD-T08/09.

**Scope & deliverable:** M2 manifest capability sections, complete dependency closure and independent verification.

**Acceptance criteria (proposed):**
- 09R.07-AC01: M1 installer does not silently accept unknown capability.
- 09R.07-AC02: M2 exact refs and entries verified with whole closure budget.
- 09R.07-AC03: Update preserves semantic state contract, no forced full catalog redownload if exact dependency cached.

**Task-specific DoD:** Golden M1/M2 negative cross-version fixtures; no format mutation or size bypass. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.08 — SQLite/native storage, transaction and clock spike
**Lane:** M-SPIKE | **Responsible:** M/TL | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.06. **External gates:** mobile phase authorized; DEC08/12; SPK02/03/04. **Trace:** NAC005/023/024; SDD-T06/10.

**Scope & deliverable:** Android/iOS native spike for exclusive writes, WAL durability, key store/encryption candidate, time continuity.

**Acceptance criteria (proposed):**
- 09R.08-AC01: Prove transaction cannot interleave unrelated async writes, test kill before/after commit.
- 09R.08-AC02: Test per-owner DB and secure key lifecycle, platform support/limitations.
- 09R.08-AC03: Test reboot/time rollback and safe entitlement response.

**Task-specific DoD:** Reproducible native results; unresolved crypto/time policy blocks dependent code, no assumption SecureStore encrypts DB. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.09 — Owner-local SQLite and session fencing foundation
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.08. **External gates:** DEC08/12; G-CORE. **Trace:** NAC005/012/024/026; BAC15; SDD-T10/13.

**Scope & deliverable:** Versioned owner DB, migrations, repository queue, owner epoch and lock/logout.

**Acceptance criteria (proposed):**
- 09R.09-AC01: A→B cannot read or write A via stale callback/query/cache.
- 09R.09-AC02: Foreign keys and atomic migration verified, failed write rolled back.
- 09R.09-AC03: Logout locks not silently deletes, no credentials in DB.

**Task-specific DoD:** Device tests, migration/reopen and stale command fixtures; encryption policy reviewed. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.10 — Immutable content generation and atomic installer
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.09, 09R.03. **External gates:** DEC09; G-CORE; SPK05 runtime. **Trace:** NAC014/018/019/021; BAC13; SDD-T08/09.

**Scope & deliverable:** Download staging, bounded verification, registry, pointer activation and crash journal.

**Acceptance criteria (proposed):**
- 09R.10-AC01: Invalid hash/dependency/size, low disk or kill leaves old eligible generation.
- 09R.10-AC02: Active session pins old content and GC cannot delete referenced/unreadable-owner generation.
- 09R.10-AC03: No personal state changed by install.

**Task-specific DoD:** Actual Android/iOS file/DB interruption tests, no cross-DB atomicity claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.11 — Offline entitlement runtime and identity lifecycle
**Lane:** M-M1 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.09, 09R.10, 09R.06. **External gates:** DEC08; G-CORE. **Trace:** NAC004/023/024/026; BAC13/15; SDD-T10.

**Scope & deliverable:** Secure grant verification, reconnect/expiry/logout/delete handling, public lookup isolation.

**Acceptance criteria (proposed):**
- 09R.11-AC01: Valid signed owner/device/scope lease allows approved offline modes.
- 09R.11-AC02: Wrong/expired/uncertain time blocks without deleting state, guest cannot learn.
- 09R.11-AC03: Reauth/account deletion follows approved server/local policy, remote revoke limitation disclosed.

**Task-specific DoD:** Native security tests and platform compatibility; no fake instant offline revocation. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.12 — Protected backup and restore spike
**Lane:** M-SPIKE | **Responsible:** TL/M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.08, 09R.09. **External gates:** DEC12; SPK07; NFR015 unresolved. **Trace:** NAC015/024/026; BAC15; SDD-T13.

**Scope & deliverable:** Reviewed encryption/key portability/recovery, consistent SQLite snapshot and staged restore design.

**Acceptance criteria (proposed):**
- 09R.12-AC01: Wrong owner/schema/tampered file rejected.
- 09R.12-AC02: No tokens, entitlement or arbitrary path in export.
- 09R.12-AC03: Explain device-loss/key-loss and older-backup rollback tradeoff.

**Task-specific DoD:** PO approves recovery priority and format, no custom crypto or plaintext credentials. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.13 — Local backup/restore and deletion recovery
**Lane:** M-RECOVERY | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.12, 09R.11, 09M.04. **External gates:** DEC12 approved; NFR015 public release gate. **Trace:** NAC015/024/026; BAC15; SDD-T10/13.

**Scope & deliverable:** User-initiated protected export/import, restore journal/epoch, delete confirmation.

**Acceptance criteria (proposed):**
- 09R.13-AC01: Owner-bound integrity and version checks, explicit replacement confirmation.
- 09R.13-AC02: Interrupted restore keeps prior committed data, no overwrite of open WAL DB.
- 09R.13-AC03: Reconnect/deletion recovery safe, no auto cloud sync.

**Task-specific DoD:** Actual-device restore/crash tests; if deferred require explicit NFR015 change not PASS. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.14 — Guided package installation extension
**Lane:** M-M2 | **Responsible:** M | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.10, 09S.08. **External gates:** DEC06/09; M2 approved. **Trace:** BAC13; NAC018/019/021; SDD-T09.

**Scope & deliverable:** M2 capability import and compatible generation switch.

**Acceptance criteria (proposed):**
- 09R.14-AC01: Unknown guided section rejects safely.
- 09R.14-AC02: M1 data remains intact and session pins exact version.
- 09R.14-AC03: Incompatible card/target does not inherit old evidence.

**Task-specific DoD:** M1/M2 install/update cross-version tests. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09R.15 — Production storage, signing and retention readiness
**Lane:** PROD-GATE | **Responsible:** B/Ops/TL | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.06, 09R.05. **External gates:** BE10/11 production authorization; DEC08/09; external infrastructure review. **Trace:** NAC016/017/018/020/021/022/023/025; SDD-T14.

**Scope & deliverable:** Private storage delivery, detached signing/key rotation/anti-rollback, quotas and retention runbook (separate production work).

**Acceptance criteria (proposed):**
- 09R.15-AC01: No public bucket, unsigned fallback or JVM 500 MiB load.
- 09R.15-AC02: Fresh authorization before delivery, TTL bounded and revocation limits explicit.
- 09R.15-AC03: Real resource/backup/key rotation tests, least privilege and recovery.

**Task-specific DoD:** No procurement/enablement in BE09; production-specific approval and exact SHA evidence required. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 21. Epic 09S — API & Integration

### 09S.01 — Integration baseline and schema/lock inventory
**Lane:** BE-DESIGN | **Responsible:** TL/B | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** D0/D1 context; no code authorization. **External gates:** D0; G-INTEGRATION before dependent code. **Trace:** NFR009/021; SDD-T01/02; DEC14.

**Scope & deliverable:** Pinned migration tree, actual V10 filename/keys, current routes, dependency/lock map, branch/CI gate report.

**Acceptance criteria (proposed):**
- 09S.01-AC01: Record exact integration SHA and migration schema from inspected sources, including release/media/identity writers.
- 09S.01-AC02: Identify missing locks or FK constraints with remediation decision, no guessed V31 or replayed migrations.
- 09S.01-AC03: Confirm 08/08B independent gate separately, keep implementation blocked on HOLD.

**Task-specific DoD:** Schema/lock inventory and affected contracts reviewed by TL; no source mutation in inventory task. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.02 — Freeze candidate core shared definitions contract
**Lane:** BE-DESIGN | **Responsible:** TL/B/P/M | **Initial status:** CANDIDATE — design/spike approval required

**Dependencies:** 09E.01, 09G.01, 09K.01, 09M.01, 09R.01. **External gates:** D0/D1; DEC02/03/09/11; G-MEM/G-QUIZ. **Trace:** BAC03/07/12/13; NAC009/021.

**Scope & deliverable:** Versioned JSON Schema/OpenAPI candidates and Java/Python/TS golden data; contract review.

**Acceptance criteria (proposed):**
- 09S.02-AC01: Canonical IDs, revisions, semantic versions, nullable CAS and finite numbers are explicit.
- 09S.02-AC02: Reject unknown schema, wrong references and unsupported app version.
- 09S.02-AC03: No learner-state endpoints or dependency on guided M2.

**Task-specific DoD:** Approved contract delta and reviewers, exact vectors committed only on approved feature branch in implementation; no breaking v1. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.03 — Core authoring draft and atomic apply API
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09E.02, 09K.02, 09M.02. **External gates:** G-INTEGRATION; DEC13; G-CORE. **Trace:** BAC02/03/07/12; NAC009/025; SDD-T01/02.

**Scope & deliverable:** Learning draft root, revision bindings, admin create/read/apply endpoints, idempotency receipt and audit.

**Acceptance criteria (proposed):**
- 09S.03-AC01: Active ADMIN only and rechecked in write tx.
- 09S.03-AC02: CAS stale draft or altered duplicate key conflicts with no partial writes.
- 09S.03-AC03: Same key/payload returns prior result, seal prevents editing.

**Task-specific DoD:** Integration tests with simultaneous edits, admin demotion, missing vs explicit-null CAS, audit rollback. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.04 — Closure validation and editorial review evidence
**Lane:** BE-M1 | **Responsible:** B/P/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.03, 09F.01, 09H.01. **External gates:** G-INTEGRATION; DEC10/13. **Trace:** BAC02/03/16; NAC016/025; SDD-T02/03.

**Scope & deliverable:** Canonical content digest, bounded diagnostics, validation and review endpoints, exact review record.

**Acceptance criteria (proposed):**
- 09S.04-AC01: Reject dangling refs, missing required primary targets/rubrics/assets and stale review digest.
- 09S.04-AC02: Exact sorted canonical vectors reproduce across language fixtures.
- 09S.04-AC03: Editing invalidates review/validation, no implicit grant.

**Task-specific DoD:** No arbitrary PASS from validator; signed-off reviewed fixture or explicit blocker, storage I/O outside long transaction. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.05 — Rights, publication and rollback transactions
**Lane:** BE-M1 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.04. **External gates:** G-INTEGRATION; DEC09/13. **Trace:** BAC02/13; NAC016/017/025; SDD-T02.

**Scope & deliverable:** Separate append-only rights decisions, sealed release, publish/rollback endpoints and audit.

**Acceptance criteria (proposed):**
- 09S.05-AC01: Recheck actor, exact dependencies and rights with shared lock protocol.
- 09S.05-AC02: Concurrent publish yields one active release, stale request conflict.
- 09S.05-AC03: Revoke or retire dependency blocks distribution, rollback rechecks eligibility and does not rewrite seal.

**Task-specific DoD:** PG17 race tests incl actor demotion, rights and catalog rollback, no unreviewed lock inversion or catalog mutation. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.07 — M2 authoring and publication extension
**Lane:** BE-M2 | **Responsible:** B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.05, 09D.01. **External gates:** DEC06/09/13; G-INTEGRATION. **Trace:** BAC01/02/06/07/11; NAC025.

**Scope & deliverable:** Extend typed apply/review/validate/publish for guided capabilities.

**Acceptance criteria (proposed):**
- 09S.07-AC01: M1 contract still valid without M2 rows.
- 09S.07-AC02: M2 release seals all transitive refs, rejects incomplete/revoked dependency.
- 09S.07-AC03: Admin CAS and audit remain atomic.

**Task-specific DoD:** Regression old M1 fixture and actual M2 fixture, explicit capability negotiation. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.06 — Backend M1 contract freeze and handoff
**Lane:** GATE-BE | **Responsible:** TL/Q/PO | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09T.01. **External gates:** BE10/11 approved applicable integration/security/perf gate; D0/D1. **Trace:** NAC009/017/020/021; SDD-T01/13.

**Scope & deliverable:** Approved schema/API versions, fixtures, consumer compatibility report, release/merge recommendation.

**Acceptance criteria (proposed):**
- 09S.06-AC01: Resolve required findings and exact SHA gate, preserve feature-disabled production guards.
- 09S.06-AC02: Document unimplemented device behavior and known restrictions.
- 09S.06-AC03: No mobile starts until approved backend handoff.

**Task-specific DoD:** Separate BE acceptance from merge/public release, signed gate decision; no automatic develop merge. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.08 — Backend M2 contract freeze and handoff
**Lane:** GATE-BE-M2 | **Responsible:** TL/Q/PO | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09T.02, 09S.06. **External gates:** M2 approved; BE10/11 rerun on integrated head. **Trace:** BAC01/02/13; NAC021.

**Scope & deliverable:** Conditional M2 contract version, approved capability and consumer fixtures.

**Acceptance criteria (proposed):**
- 09S.08-AC01: Exact M2 integrated head passes applicable backend gates and M1 regressions.
- 09S.08-AC02: Review all changed schemas and compatibility.
- 09S.08-AC03: No partial guide advertised as full course.

**Task-specific DoD:** Approved change record and QA acceptance, not a prerequisite of unapproved M2 for M1. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.09 — Admin Web core authoring and release workflows
**Lane:** ADMIN-M1 | **Responsible:** A/B | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.06. **External gates:** admin phase authorized; DEC13. **Trace:** BAC02/03/07/12/13; NAC025; FR122-130 adjacent.

**Scope & deliverable:** Authorized UI for draft/typed definitions/review/validation/rights/publish/package.

**Acceptance criteria (proposed):**
- 09S.09-AC01: Uses frozen APIs only, active admin permissions and stale CAS feedback.
- 09S.09-AC02: No publish without reviewed eligible content.
- 09S.09-AC03: No learner records exposed.

**Task-specific DoD:** UI/integration tests, explicit scope preserves existing admin obligations. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09S.10 — Admin Web guided-content authoring extension
**Lane:** ADMIN-M2 | **Responsible:** A/B/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09S.08, 09S.09. **External gates:** DEC06/13; admin phase authorized. **Trace:** BAC01/02/06/07/11/16.

**Scope & deliverable:** Approved limited unit/lesson/objective/dialogue/rubric authoring and review UI.

**Acceptance criteria (proposed):**
- 09S.10-AC01: Graph/closure/held-out validation errors shown.
- 09S.10-AC02: Edits create revisions with audit, stale admin denied.
- 09S.10-AC03: No full visual DSL or automatic rights approval.

**Task-specific DoD:** Approved guided sample authoring end-to-end. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

## 22. Epic 09T — Acceptance

### 09T.01 — Independent backend M1 acceptance
**Lane:** QA-BE | **Responsible:** Q/E/TL | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.04, 09R.06. **External gates:** G-INTEGRATION; relevant G-*; actual QA available. **Trace:** SDD-T01/02/03/04/05/08/10/13; BAC02/03/07/12/13.

**Scope & deliverable:** Exact-head backend acceptance report, independent artifact verification, bug register.

**Acceptance criteria (proposed):**
- 09T.01-AC01: Backend applicable AC/NAC/BAC each PASS/FAIL/BLOCKED with scope.
- 09T.01-AC02: Test DB migrations, rights, auth, concurrency, corpus fixtures and no personal state API.
- 09T.01-AC03: All required project CI jobs on tested SHA, no bypass.

**Task-specific DoD:** Independent QA signs evidence or HOLD, no mobile or production acceptance claim. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.02 — Independent backend guided-content acceptance
**Lane:** QA-BE-M2 | **Responsible:** Q/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.07, 09T.01. **External gates:** DEC06 approved; reviewer available. **Trace:** SDD-T01/02/04/05/07/08/11; BAC01/04/05/06/08/11/16.

**Scope & deliverable:** M2 backend test report and reviewed pilot fixture.

**Acceptance criteria (proposed):**
- 09T.02-AC01: Test graph, closure, authored spans, rubric/held-out integrity and exact rights.
- 09T.02-AC02: M1 backward compatibility and no reindex dependency.
- 09T.02-AC03: Report unresolved language/coverage separately.

**Task-specific DoD:** Independent QA and reviewer verdict; not full syllabus or device acceptance. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.03 — Independent mobile M1 core acceptance
**Lane:** QA-M | **Responsible:** Q/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.03, 09I.03, 09L.02, 09Q.01, 09P.01. **External gates:** actual Android+iOS devices; approved policy; M1 scope. **Trace:** SDD-T04/05/06/07/09/10/12/13; NAC004/005/011/012/024.

**Scope & deliverable:** Core FR acceptance matrix with exact package/content/software versions.

**Acceptance criteria (proposed):**
- 09T.03-AC01: Airplane mode flashcard/review/quiz/trace/audio works after valid installation.
- 09T.03-AC02: Crash/race/owner/expiry negative tests and all 33 Must AC pairs reconciled.
- 09T.03-AC03: No unapproved scope, no personal network state.

**Task-specific DoD:** Independent QA HOLD if any required policy/device/AC missing, no green CI substitution. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.04 — Independent guided runtime acceptance
**Lane:** QA-M2 | **Responsible:** Q/E | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09D.05, 09N.02, 09O.02, 09T.03. **External gates:** M2 approved; conditional I.05 if promoted. **Trace:** BAC01/04/05/06/07/08/09/11; SDD-T07/09/11.

**Scope & deliverable:** Reviewed M2 pilot lesson and checkpoint/plan evidence.

**Acceptance criteria (proposed):**
- 09T.04-AC01: Validate approved guided coverage, reading/listening/writing distinctions and offline resume.
- 09T.04-AC02: Verify assessment isolation and unknown mastery.
- 09T.04-AC03: Reconcile exact approved BACs and FR046 only if promoted.

**Task-specific DoD:** M2 QA verdict on approved scope, no blocked optional treated PASS. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.05 — Linguistic, syllabus and rights acceptance
**Lane:** QA-CONTENT | **Responsible:** E/P/Q | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09T.01. **External gates:** reviewer and lawful source access; real data gate; conditional T.02 for M2. **Trace:** NAC006/007/016; BAC16; INV25.

**Scope & deliverable:** Actual inventory, language accuracy, asset rights and approved syllabus crosswalk report.

**Acceptance criteria (proposed):**
- 09T.05-AC01: Reconcile 504/300/828 project inventory and current eligible counts separately, not assumed true.
- 09T.05-AC02: Every distributed asset/text has valid provenance/permission and correct reading.
- 09T.05-AC03: Missing/restricted item blocks claimed coverage/public distribution.

**Task-specific DoD:** Independent linguistic/rights reviewer evidence, no real Hanzii data upload to public repo. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.06 — Device performance and resource regression
**Lane:** QA-M | **Responsible:** M/Q | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09T.03. **External gates:** approved NFR measurement protocol; SPK08; iOS device required. **Trace:** NAC001/002/003/008/010/011/013/014; SDD-T12.

**Scope & deliverable:** Actual Android/iOS release benchmark report, 504 eligible/10k synthetic and storage staging measurements.

**Acceptance criteria (proposed):**
- 09T.06-AC01: Record p50/p95/max and sample size for startup/card/audio targets without changing original thresholds.
- 09T.06-AC02: Report installed/compressed/expanded/staged memory/disk and low-storage behavior.
- 09T.06-AC03: Fail or HOLD if thresholds/protocol/device evidence missing, no extrapolation from desktop.

**Task-specific DoD:** Raw results and reproducible commands/fixtures, exact build and content digests, independent review. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.07 — Security, operations and recovery release audit
**Lane:** QA-PROD | **Responsible:** Q/Ops/TL | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09R.15, 09T.03. **External gates:** NFR015 recovery or signed change; actual R.13 evidence if required; approved deployment. **Trace:** NAC015/017/018/019/020/021/022/023/024/025/026/027; SDD-T10/13/14.

**Scope & deliverable:** Independent security/ops evidence, SCA/SBOM review, restore and rollback runbook.

**Acceptance criteria (proposed):**
- 09T.07-AC01: Verify TLS, least privilege, key rotation, private delivery, feature flags and audited authorization.
- 09T.07-AC02: Verify recovery/owner isolation and deletion against approved policy.
- 09T.07-AC03: No production readiness from local/test bytea or disabled flag.

**Task-specific DoD:** Independent security and operational signoff, unresolved applicable finding blocks release. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.08 — Consolidated MVP go/no-go and release handoff
**Lane:** RELEASE-GATE | **Responsible:** PO/Q/TL/E/Ops | **Initial status:** BLOCKED — dependency/policy gate

**Dependencies:** 09T.05, 09T.06, 09T.07, 09S.09. **External gates:** conditional T.02/S.08/T.04/S.10 if M2 approved; optional approved scope evidence; full product gate. **Trace:** All applicable AC/NAC/BAC; SDD-T01-14; NAC027.

**Scope & deliverable:** Final signed RTM/evidence index, store readiness/UAT, release decision and rollback plan.

**Acceptance criteria (proposed):**
- 09T.08-AC01: All 33 baseline Must and applicable adjacent Must/NFR have exact evidence, all approved additions accepted.
- 09T.08-AC02: No critical unresolved defect, missing rights, policy or actual device evidence.
- 09T.08-AC03: PO explicitly approves release or records HOLD, no automatic merge/deploy.

**Task-specific DoD:** Record exact commit/content versions, independent QA and reviewer signoff, exceptions via formal change only. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.

### 09T.09 — Exploratory educational pilot — conditional
**Lane:** RESEARCH | **Responsible:** E/Q/PO | **Initial status:** CONDITIONAL — separate approval

**Dependencies:** 09T.03. **External gates:** separate approval, consent and safe eligible data; conditional T.04 if guided pilot. **Trace:** BAC16; PED01-12.

**Scope & deliverable:** Optional exploratory pilot protocol and results, not release certification.

**Acceptance criteria (proposed):**
- 09T.09-AC01: Equal-time comparable materials, first attempt and delayed recall where measured.
- 09T.09-AC02: Record limitations/dropout and no personal data in public repo.
- 09T.09-AC03: No superiority or guaranteed retention claim from small sample.

**Task-specific DoD:** Approved ethical/privacy plan, reviewed anonymized evidence; not automatic product release requirement. Common DoD in section 2 applies; all evidence NOT_RUN. No unapproved expansion.


## 23. Full scoped FR/AC traceability matrix
Original scope and priority from pinned 09A.06. Each pair of acceptance IDs refers to SRS (the negative/positive scenario is not rewritten). Backend work covers content portion only for B+M FR, never credits Mobile runtime as passed. Status of every active row NOT_RUN/BLOCKED as applicable. 11 deferred items retained; formal scope approval needed to mark NOT_APPLICABLE to MVP, not removed from SRS.
| FR | Original priority | Scope proposal | SRS AC pair | Task / later disposition | Independent acceptance |
|---|---|---|---|---|---|
| FR-018 | Must | M1 — baseline | AC-018-01 / -02 | 09D.02, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-019 | Must | M1 — baseline | AC-019-01 / -02 | 09D.02, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-020 | Must | M1 — baseline | AC-020-01 / -02 | 09D.02, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-021 | Must | M1 — baseline | AC-021-01 / -02 | 09H.01, 09H.03, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-022 | Must | M1 — baseline | AC-022-01 / -02 | 09M.01, 09M.04, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-023 | Must | M1 — baseline | AC-023-01 / -02 | 09M.04, 09D.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-024 | Must | M1 — baseline | AC-024-01 / -02 | 09Q.01 | 09T.03 core device + applicable 09T.01 backend |
| FR-025 | Should | M1+ — optional after core | AC-025-01 / -02 | 09D.04 | Optional independent retest if selected |
| FR-026 | Should | Later — retain Should | AC-026-01 / -02 | DEFERRED — Card presentation options; reviewed cue compatibility; retain Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-027 | Could | Later — excluded | AC-027-01 / -02 | DEFERRED — Autoplay Flashcard presentation only; Could. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-028 | Must | M1 — baseline | AC-028-01 / -02 | 09H.01, 09H.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-029 | Must | M1 — baseline | AC-029-01 / -02 | 09H.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-030 | Must | M1 — baseline | AC-030-01 / -02 | 09H.01, 09H.03, 09R.10 | 09T.03 core device + applicable 09T.01 backend |
| FR-031 | Should | M1+ — optional after core | AC-031-01 / -02 | 09H.04 | Optional independent retest if selected |
| FR-032 | Should | M1+ — optional after core | AC-032-01 / -02 | 09H.04 | Optional independent retest if selected |
| FR-033 | Could | Later — excluded | AC-033-01 / -02 | DEFERRED — Verified alternative voice metadata and rights; Could. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-034 | Could | Later — excluded | AC-034-01 / -02 | DEFERRED — Consent, microphone and retention; Could. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-035 | Could | Later — excluded | AC-035-01 / -02 | DEFERRED — Validated pronunciation scoring; Could, no AI API commitment. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-036 | Must | M1 — baseline | AC-036-01 / -02 | 09F.01, 09I.02 | 09T.03 core device + applicable 09T.01 backend |
| FR-037 | Must | M1 — baseline | AC-037-01 / -02 | 09I.02 | 09T.03 core device + applicable 09T.01 backend |
| FR-038 | Must | M1 — baseline | AC-038-01 / -02 | 09F.01, 09I.02 | 09T.03 core device + applicable 09T.01 backend |
| FR-039 | Must | M1 — baseline | AC-039-01 / -02 | 09I.01, 09I.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-040 | Must | M1 — baseline | AC-040-01 / -02 | 09F.01, 09I.01, 09I.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-041 | Must | M1 — baseline | AC-041-01 / -02 | 09I.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-042 | Must | M1 — baseline | AC-042-01 / -02 | 09I.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-043 | Must | M1 — baseline | AC-043-01 / -02 | 09F.01, 09I.02, 09I.03 | 09T.03 core device + applicable 09T.01 backend |
| FR-044 | Should | M1+ — optional after core | AC-044-01 / -02 | 09I.04 | Optional independent retest if selected |
| FR-045 | Should | Later — retain Should | AC-045-01 / -02 | DEFERRED — Reviewed radical highlighting and non-color cue; Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-046 | Should | M2 — promotion proposed | AC-046-01 / -02 | 09I.05 | 09T.04 only if promoted |
| FR-047 | Should | M1+ — optional after core | AC-047-01 / -02 | 09I.04 | Optional independent retest if selected |
| FR-048 | Should | Later — retain Should | AC-048-01 / -02 | DEFERRED — Writing-specific targeted recommendation; Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-049 | Must | M1 — baseline | AC-049-01 / -02 | 09K.01, 09K.02, 09K.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-050 | Must | M1 — baseline | AC-050-01 / -02 | 09K.01, 09K.02, 09K.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-051 | Must | M1 — baseline | AC-051-01 / -02 | 09G.01, 09K.02, 09K.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-052 | Must | M1 — baseline | AC-052-01 / -02 | 09H.01, 09K.02, 09H.03, 09K.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-053 | Must | M1 — baseline | AC-053-01 / -02 | 09K.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-054 | Must | M1 — baseline | AC-054-01 / -02 | 09L.02 | 09T.03 core device + applicable 09T.01 backend |
| FR-055 | Must | M1 — baseline | AC-055-01 / -02 | 09L.02, 09Q.01 | 09T.03 core device + applicable 09T.01 backend |
| FR-056 | Must | M1 — baseline | AC-056-01 / -02 | 09L.02, 09Q.01 | 09T.03 core device + applicable 09T.01 backend |
| FR-057 | Should | Later — retain Should | AC-057-01 / -02 | DEFERRED — Typed Hanzi rubric; Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-058 | Should | Later — retain Should | AC-058-01 / -02 | DEFERRED — Licensed unambiguous image questions; Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-059 | Could | Later — excluded | AC-059-01 / -02 | DEFERRED — Timed quiz, clock and accessibility policy; Could. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-060 | Should | Later — retain Should | AC-060-01 / -02 | DEFERRED — Level-wide vocabulary mock quiz, coverage; Should. | NOT_APPLICABLE to proposed MVP only after scope approval |
| FR-061 | Must | M1 — baseline | AC-061-01 / -02 | 09E.01, 09E.02, 09M.02, 09M.03, 09M.05 | 09T.03 core device + applicable 09T.01 backend |
| FR-062 | Must | M1 — baseline | AC-062-01 / -02 | 09M.03, 09M.05 | 09T.03 core device + applicable 09T.01 backend |
| FR-063 | Must | M1 — baseline | AC-063-01 / -02 | 09M.05, 09C.01 | 09T.03 core device + applicable 09T.01 backend |
| FR-064 | Must | M1 — baseline | AC-064-01 / -02 | 09M.03, 09M.04 | 09T.03 core device + applicable 09T.01 backend |
| FR-065 | Must | M1 — baseline | AC-065-01 / -02 | 09M.05 | 09T.03 core device + applicable 09T.01 backend |
| FR-066 | Must | M1 — baseline | AC-066-01 / -02 | 09M.04, 09M.05, 09Q.01 | 09T.03 core device + applicable 09T.01 backend |
| FR-067 | Should | M1+ — optional after core | AC-067-01 / -02 | 09O.01 | Optional independent retest if selected |
| FR-068 | Should | M1+ — optional after core | AC-068-01 / -02 | 09C.02 | Optional independent retest if selected |
| FR-069 | Must | M1 — baseline | AC-069-01 / -02 | 09M.01, 09M.02, 09M.03, 09M.05 | 09T.03 core device + applicable 09T.01 backend |

## 24. Full NFR, candidate BR and design test traceability
NFR original targets and verification contracts in 09A.05, preserved; no PASS. Conditional M2/optional tasks in a row apply only if approved; a cross-cutting baseline NFR remains required even when optional scope not selected. Device evidence cannot be replaced by backend CI. NFR015 explicit recovery decision, NFR022 production only; no silently excluding.
| NFR | SRS verification | Primary tasks |
|---|---|---|
| NFR-001 | NAC-001 | 09T.06 |
| NFR-002 | NAC-002 | 09T.06 |
| NFR-003 | NAC-003 | 09H.03, 09T.06 |
| NFR-004 | NAC-004 | 09R.05, 09R.06, 09R.11, 09T.03 |
| NFR-005 | NAC-005 | 09R.08, 09M.04, 09T.03 |
| NFR-006 | NAC-006 | 09E.02, 09F.01, 09T.05 |
| NFR-007 | NAC-007 | 09H.01, 09F.01, 09T.05 |
| NFR-008 | NAC-008 | 09T.06 |
| NFR-009 | NAC-009 | 09S.01, 09S.02, 09S.03, 09T.01 |
| NFR-010 | NAC-010 | 09P.01, 09T.06 |
| NFR-011 | NAC-011 | 09R.08, 09T.03, 09T.06 |
| NFR-012 | NAC-012 | 09R.09, 09Q.01, 09T.03 |
| NFR-013 | NAC-013 | 09P.01, 09T.06 |
| NFR-014 | NAC-014 | 09R.10, 09T.06 |
| NFR-015 | NAC-015 | 09R.12, 09R.13, 09T.07 |
| NFR-016 | NAC-016 | 09S.05, 09T.05, 09R.15 |
| NFR-017 | NAC-017 | 09S.05, 09R.04, 09R.15, 09T.07 |
| NFR-018 | NAC-018 | 09R.02, 09R.03, 09R.10, 09T.07 |
| NFR-019 | NAC-019 | 09R.10, 09R.14, 09T.07 |
| NFR-020 | NAC-020 | 09R.15, 09T.07 |
| NFR-021 | NAC-021 | 09S.02, 09R.03, 09R.04, 09R.10 |
| NFR-022 | NAC-022 | 09R.15, 09T.07 |
| NFR-023 | NAC-023 | 09R.05, 09R.06, 09R.11, 09T.07 |
| NFR-024 | NAC-024 | 09R.09, 09R.11, 09R.13, 09T.07 |
| NFR-025 | NAC-025 | 09S.03, 09S.05, 09S.09, 09T.01, 09T.07 |
| NFR-026 | NAC-026 | 09R.11, 09R.13, 09T.07 |
| NFR-027 | NAC-027 | 09T.08 |

| Candidate BR | SRS acceptance | Tasks (scope conditional) |
|---|---|---|
| BR09-01 | BAC-01 | 09B.01, 09B.02, 09D.01, 09B.03, 09D.05 |
| BR09-02 | BAC-02 | 09S.03, 09S.04, 09S.05, 09T.01 |
| BR09-03 | BAC-03 | 09E.01, 09E.02, 09M.02 |
| BR09-04 | BAC-04 | 09G.01, 09G.02, 09G.03, 09H.05 |
| BR09-05 | BAC-05 | 09F.01, 09F.02, 09I.03, 09I.05 |
| BR09-06 | BAC-06 | 09J.01, 09H.02, 09J.02 |
| BR09-07 | BAC-07 | 09K.01, 09K.02, 09K.03, 09K.04, 09K.05 |
| BR09-08 | BAC-08 | 09D.02, 09L.02, 09D.05, 09L.03 |
| BR09-09 | BAC-09 | 09C.03, 09O.02 |
| BR09-10 | BAC-10 | 09E.03 |
| BR09-11 | BAC-11 | 09N.01, 09L.03, 09N.02 |
| BR09-12 | BAC-12 | 09M.01, 09M.02, 09M.03, 09M.04 |
| BR09-13 | BAC-13 | 09R.01, 09R.02, 09R.03, 09R.04, 09R.10, 09R.11, 09R.14 |
| BR09-14 | BAC-14 | 09P.01, 09P.02 |
| BR09-15 | BAC-15 | 09R.09, 09R.11, 09R.12, 09R.13 |
| BR09-16 | BAC-16 | 09T.05, 09T.09 |

| Design test | Tasks / evidence |
|---|---|
| SDD-T01 | 09S.01, 09E.02, 09S.03, 09T.01 |
| SDD-T02 | 09S.04, 09S.05, 09T.01 |
| SDD-T03 | 09E.01, 09M.02, 09M.03 |
| SDD-T04 | 09K.01, 09K.02, 09K.04, 09T.03 |
| SDD-T05 | 09F.01, 09H.01, 09I.01, 09I.03, 09H.03 |
| SDD-T06 | 09M.01, 09M.03, 09M.04, 09M.05, 09T.03 |
| SDD-T07 | 09D.02, 09D.03, 09L.02, 09L.03, 09T.03 |
| SDD-T08 | 09R.01, 09R.02, 09R.03, 09R.04, 09R.15 |
| SDD-T09 | 09R.10, 09R.14 |
| SDD-T10 | 09R.05, 09R.06, 09R.08, 09R.09, 09R.11, 09R.13, 09T.07 |
| SDD-T11 | 09B.01, 09C.03, 09E.03, 09N.01, 09N.02, 09O.02 |
| SDD-T12 | 09P.01, 09T.06 |
| SDD-T13 | 09R.09, 09R.12, 09R.13, 09Q.01, 09T.07 |
| SDD-T14 | 09R.15, 09T.05, 09T.07, 09T.08 |

## 25. Decision register and spike coverage
All 14 DEC remain PENDING_PO except prior architectural direction already agreed; exact values not automatically approved by request to continue documentation. SDD-ADR03 M1 companion and SDD-ADR04 per-owner DB require explicit design approval in DEC09/08/12. Eight spikes covered below, approvals/actual results pending.
| Decision | Dependent work (not complete list) |
|---|---|
| DEC09-01 | 09C.03, 09O.02 |
| DEC09-02 | 09E.01, 09M.01, 09M.02 |
| DEC09-03 | 09K.01, 09L.01, 09L.03 |
| DEC09-04 | 09I.05 |
| DEC09-05 | 09E.03 |
| DEC09-06 | 09B.01, 09B.02, 09D.01 |
| DEC09-07 | 09N.01, 09N.02 |
| DEC09-08 | 09R.05, 09R.06, 09R.08, 09R.11 |
| DEC09-09 | 09R.01, 09R.02, 09R.10, 09R.14 |
| DEC09-10 | 09B.01, 09T.05 |
| DEC09-11 | 09M.01, 09M.03, 09M.04, 09M.05 |
| DEC09-12 | 09R.12, 09R.13, 09T.07 |
| DEC09-13 | 09S.03, 09S.04, 09S.09, 09S.10 |
| DEC09-14 | 09S.01, 09S.02, 09S.06 |
| Spike (from SDD handoff) | Task | Expected proof |
|---|---|---|
| SPK-01 FSRS | 09M.01 | library/license/golden vectors/workload, no guessed defaults |
| SPK-02 SQLite transaction | 09R.08 | exclusive serialized transaction and crash |
| SPK-03 encryption/isolation | 09R.08 | real native support, owner/key lifecycle |
| SPK-04 offline trust/time | 09R.05, 09R.08 | server trust and actual reboot/clock behavior |
| SPK-05 package/install | 09R.01, 09R.10 | exact dependency/size and file/DB activation recovery |
| SPK-06 Hanzi Writer | 09I.01 | safe offline bridge and matcher evidence |
| SPK-07 backup/restore | 09R.12 | protected key/recovery and staged restore |
| SPK-08 low-end device | 09T.06 | real reference-device measurements, no laptop extrapolation |
Cross-cutting source SRS FR001/002/006 and 009–013 continue existing catalog/selection/resume; FR070/071/073 trace N.01/Q.01; FR003–005/007/008/072/083 TBD C.03; FR014/017 optional E.03; FR095/096 recovery R.12–13; FR098 excluded sync; FR099–106/109–112 and 113–121 package/auth/isolation R.01–15 as applicable; FR122–130 admin S.03–05/S.09–10. Other adjacent Should/Could and existing admin/corpus obligations remain original priority, no claim of full 130-FR mapping. BE10/11 and production/actual device gates independent. 
## 26. Review, self-check and next action
Machine check at authoring: 86 unique task IDs, 19 downstream epics, 259 task-specific AC, 86 task-specific DoD, all hard dependencies resolve and DFS finds no cycle; 52 unique sequential original FR, 33 Must mapped to implementation and core QA, seven optional Should, one promotion proposal, 11 deferred, 104 original AC anchors; 27 NFR, 16 BR, 14 SDD test groups, 14 DEC, eight spikes traced. These are structural checks, not executed functional tests. No Jira cards created, source code changed, CI rerun, migrations or merge. No task estimates, reviewer staffing, actual SRS approval or production rights inferred. Review task split/physical schema/lock order (including exact V10) at 09S.01; detailed feature policies and native proof still pending. 
09A.01–08 documentation complete; D0/D1 pending. Recommended first next action: 09A design/scope consolidation PO approval and read-only 09S.01 integration/schema inventory in parallel, then approved 09E.01/G.01/K.01/M.01 and 09R.01/R.05 bounded design/spikes, followed by 09S.02 contract review. Do not jump straight to 09B migrations or feature implementation; G-INTEGRATION must clear. If 08/08B HOLD persists, address its evidence independently before dependent code. Final verdict: BACKLOG DRAFT COMPLETE — READY FOR REVIEW, NOT IMPLEMENTATION AUTHORIZATION.
