# Lao Ban Learning — Learning Software Requirements Specification

> **2026-12-08 D1 review addendum:** [Final API/SDD reconciliation candidate](TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md) records approved product scope and newer contract/transaction research. Older candidate values and pending PO language are historical where superseded by the Decision Register and PO Scope Addendum. No FR/NFR priority change, gate waiver, technical sign-off or implementation authorization.
Version: 0.1 | Date: 2026-12-06 | Task 09A.05
Status: **SRS DRAFT — READY FOR PO REVIEW; NOT APPROVED FOR IMPLEMENTATION**
Baseline: Hanzi Master System Design & Requirements v0.3 (27/11/2026), SCREEN_API_MAPPING v0.1, analysis commit 1af41db7da9f4ac9a97a34c0aa82180ddd070658. Docs-only branch. Product Owner approval of 09A.06 and relevant domain decisions required before code.

## 1. Purpose, source precedence and scope
This SRS specifies externally observable learning behavior, acceptance scenarios and constraints, not final ERD, API paths, SQL migrations or algorithm parameters. Source register: original v0.3 pp.5–14,19–21; draft screen mapping M01–M25; [09A.01](TASK_09A_01_PEDAGOGICAL_FOUNDATION.md) PED-01–12; [09A.02](TASK_09A_02_COMPETITOR_RESEARCH.md) CR-01–14; [09A.03](TASK_09A_03_LEARNING_DOMAIN_MODEL.md) INV-01–26 and D09-01–10; [09A.04](TASK_09A_04_BUSINESS_REQUIREMENTS_ANALYSIS.md) RTM, UC09-01–14, BR09-01–16, GAP-01–14; BACKEND_FIRST and Architecture Decisions. Source documents recovered previously; preserve original IDs, titles and priorities. The original private documents are not uploaded to the public repository. This derived specification is narrower than the 130-FR product SRS.
Precedence: explicit approved PO decisions, approved ADRs/change records, original requirements, then draft mappings and research. Existing behavior does not by itself override a requirement. Requirements marked Must are baseline product obligations, not a claim of acceptance or permission to implement unresolved details. Shall statements describe required behavior when that scoped capability is approved; Should/Could retain their original priority. New BR remain proposed until PO action; do not allocate FR-131+ or silently promote scope. AC identifiers are proposed acceptance contracts, not executed test results.

Product scope: Vietnamese-first Mandarin learning, initial 504-word project dataset, not certified syllabus coverage. Android+iOS and Admin Web in MVP; backend-first delivery. Baseline core: authenticated offline Flashcard, audio, guided writing, four quiz forms, FSRS and local history. Guest public lookup/audio/demo allowed. No cloud progress sync, paid AI API, automatic speech scoring, leaderboard, real HSK2 release commitment, second dictionary, or server-side FSRS. Guided curriculum/grammar/contextual lessons, notebook, multidimensional mastery and personal plan are candidates, not wholesale new Must. All 33 baseline Must preserved. 14-day configurable exposure target retained as option; exact default/pacing/completion unresolved. No efficacy guarantee.

## 2. Actors, ownership and interfaces
| Actor / component | Authority and responsibility |
|---|---|
| Guest | Public eligible catalog lookup, audio, stroke DEMO only; cannot start learning or create personal state |
| Learner | Authenticated account and approved offline session; own installed eligible content, sessions, attempts, review and history |
| Admin | Existing approved management permissions, content validation, publication and audit; not automatically a Learner; no access to other learner records |
| Content Reviewer / Rights Operator | Logical responsibilities for linguistic and distribution evidence, not new RBAC roles |
| Backend | Java21/Spring Boot modular monolith/JDBC/PostgreSQL, existing identity/catalog/media/release plus approved educational definitions and validation only |
| Mobile | Expo/TypeScript/SQLite, owner-local learning execution, review/FSRS, quiz/writing, progress and presentation; SecureStore for credentials |
| Admin Web / Pipeline | Admin Web in product MVP, but no UI implementation in backend-first stage; authorized Python preparation/validation, no real-time TTS while learning |
Interfaces: reuse approved catalog/media/identity/package APIs; no progress ingestion, review-rating, quiz-attempt or learning sync REST API in MVP. Candidate educational authoring/publication/read and package contract described logically, actual endpoints/schemas only in 09A.07/09S. Mobile resolves pinned IDs, asset hashes and approved rules via installed content; no direct DB access from clients. External service errors do not silently change scores. S2 screen IDs are draft mapping, not new UI commitments.

## 3. Use cases and alternate flows
| UC | Actor / entry | Main success and postcondition | Alternate / error / authorization | Trace |
|---|---|---|---|---|
| UC09-01 | Guest, online/offline public lookup | Open published word, listen or DEMO strokes, no personal state | No permitted data: explicit unavailable; start learning → login gate, no progress | FR116/117,028,036 |
| UC09-02 | Learner, level/topic with valid package | Select scope, resume existing session or create pinned flashcard session | Empty, all learned, invalid package, expired identity, blocked rights: explain, no silent empty completion | FR002/006/018/118 |
| UC09-03 | Learner, Flashcard | Present cue, flip, replay, navigate, explicit rating eligible opportunity; persist and show result | Double tap/retry same payload returns receipt; previous rated card read-only; failure stays current; crash resume | FR019–024,061–066 |
| UC09-04 | Learner, Due queue | Load due/relearning cards, review in approved order; Again re-enters relearning | Zero due suggests learning; missing content shown blocked, no fabricated review; clock anomaly pause | FR061–069 |
| UC09-05 | Guest demo / Learner TRACE | Load exact stroke data, display count, guide trace, feedback, clear, ordered next occurrence | Missing/corrupt JSON, WebView error, logout; no invented strokes or mastery | FR036–043,117 |
| UC09-06 | Learner, quiz config | Select learned pool, deterministic eligible variants, answer and score, persist history and wrong answers | Fewer than distinct valid choices: alternate approved template or change scope; no invented distractor; no FSRS | FR049–056 |
| UC09-07 | Learner, history | Review summary and wrong answers from pinned snapshot | Retired/restricted content hidden when policy requires; metadata/history safe; account change locks | FR024/055/056/070/071/073 |
| UC09-08 | Learner, downloaded scope | Stage update, verify schema/hash/references, activate atomically, preserve state | Network loss, low disk, unknown schema, incompatible semantic revision; keep prior eligible package; active session pin | FR099–106/111, NFR018/019 |
| UC09-09 | Learner, logout/account switch/deletion | Lock prior account data, clear session UI, authenticate different owner | Offline expiry/logout, denied restore from other owner; no server sync; deletion confirmation and policy | FR117–121,NFR024/026 |
| UC09-10 | Authorized Admin, content release candidate (new scope) | Author/validate reviewed objectives/templates, pin dependencies, publish version, audit | Stale revision, cyclic graph, invalid answer, unlicensed asset, invalid dependency: reject; no publish; no personal data access | FR109/122–130 + BR09-01/02 |
| UC09-11 | Learner, structured lesson (new scope) | Intro → guided → independent check → contextual application; enroll eligible card only under approved rule | Missing audio/ambiguous variant/invalid prerequisite, preserve progress and explain; no artificial lock | BR09-01–08 |
| UC09-12 | Learner, daily plan (TBD) | Review-first time budget, add eligible new words, explain/replan | Due backlog > budget → pause new; missed day no reset; optional intensive 14-day exposure | FR003–005/007/008/072/083 + BR09-09 |
| UC09-13 | Learner, notebook (promotion TBD) | Save exact sense from dictionary, dedup, explicit enroll; return to lesson | Unavailable entry labeled; no auto-download or cross-account leak | FR014/017 + BR09-10 |
| UC09-14 | Learner, independent checkpoint (new scope) | Select held-out variants, no hints, score after end, distinct evidence | Insufficient independent coverage blocks; abort/resume pinned; no score certification | BR09-08/11 |
All UC10–14 extensions remain candidates, not evidence of original FR or implemented UI.



## 4. Shared business rules and observable failure behavior
| ID | Rule |
|---|---|
| SR-01 | Authorize every learning entry and resume; deny guest/expired/unknown entitlement under approved policy; preserve saved history; no implicit access to another owner or Admin entitlement. Offline revocation cannot be known instantly. |
| SR-02 | Pin eligible release, content revisions, rubric, scheduler/policy and question order at session start; never fetch latest revision to reinterpret prior answers. An unresolved or revoked dependency blocks new distribution; local access follows approved offline policy. |
| SR-03 | Distinguish introduction, guided/free practice, scheduled review and assessment. Baseline practice quiz immediate feedback; independent checkpoint is candidate. A self-rated flashcard may recall mentally, flip to compare, then rate; flipping is not proof of independent correctness. Hints/retries/reveal-before-recall cannot masquerade as unaided evidence. Exact aided rating eligibility is open. |
| SR-04 | Only approved review opportunity produces one accepted rating. Unique event ID + payload identity and opportunity fence; same ID/same payload returns previous receipt; changed payload or stale state conflicts. One atomic local write for review event, state and receipt; state not advanced before commit. |
| SR-05 | Persist session identity, owner, item order, cursor, attempt status and relevant revisions. Proposed state CREATED→ACTIVE↔PAUSED→COMPLETED/ABORTED; terminal state cannot resume. Recovery returns last committed state; failed save remains retryable; navigation/replay never duplicates accepted review. |
| SR-06 | Use approved contextual answer contract, not generic accent stripping, fuzzy synonyms or arbitrary distractors. For objective-specific Pinyin, preserve tones and ü where needed. Invalid/ambiguous question is unavailable or uses separately approved alternate template; no fabricated answer or score. |
| SR-07 | Guest DEMO never writes progress; TRACE does not prove unaided writing. Use exact approved stroke assets and occurrence order. Missing, corrupted or mismatched media means explicit unavailable; no substitute modality counted as assessed skill. |
| SR-08 | Report distinct words, cards, reviews, attempts, and scores with explicit denominators; incomplete/aborted/unscored separate from wrong. Unknown skill not zero or mastered. No XP, streak, completion, FSRS R or self-report automatically proves competence. |
| SR-09 | Stable existing catalog identity reused. Candidate semantic version distinguishes meaning/cue/rubric change from editorial revision. Compatible state preservation needs explicit approved compatibility; incompatible target separate namespace, old history retained under policy. |
| SR-10 | Stage and verify package before atomic activation; reject unknown format, corrupt bytes, unsafe paths or invalid references; keep prior eligible generation on failure; no learning state mutation from installation. Current manifest v1 not silently extended. |
| SR-11 | All linked assets incl optional media must have approved offline rights; seal and exact dependencies pinned; recheck rights on authorized server delivery. Local/test 32 MiB compressed AND expanded incl manifest. Future production design ceiling 500 MiB expanded, not runtime. Current feature flag disabled; production rights/storage/signing/retention gates remain. |
| SR-12 | Owner-scoped personal history, notebook, card and settings; switch/logout clears active presentation/cache and locks old data, not silent deletion. Export/restore/delete only approved owner scope, no automatic cloud backup. No secrets in logs. |
| SR-13 | UTC accepted review instants and explicit local date policy; clock anomaly handled explicitly per approved policy, no fabricated elapsed time. Algorithm changes require versioned migration tests. |
| SR-14 | Accessibility and explainability: readable controls and feedback, optional reminders; no coercive lockout for streak loss. Plan/assessment changes do not falsify scheduled review or evidence. |

### Shared decision tables
| State / action | Result | Persistent side effect |
|---|---|---|
| Guest + public DEMO / lookup | allowed | no personal record |
| Guest / invalid local session + learning | auth required or policy block | no learning mutation |
| Valid Learner + missing or unapproved required content | unavailable with reason | no false score/rating |
| Scheduled eligible rating, committed | success receipt | one event and state update |
| Duplicate exact accepted rating | existing receipt | zero new changes |
| Changed duplicate / competing stale opportunity | conflict, reload/replan | zero new accepted changes |
| Practice quiz / trace / lesson completion / XP | normal mode result | no scheduled review update |
| Checkpoint with hints or exposed variant | invalid independent evidence per approved policy | no FSRS |
| Failed install / incompatible package | previous eligible content retained | no learner-state overwrite |
| Retired/unlicensed content | deny new distribution | retain history per approved policy; no promise of remote recall |

Error categories (logical, not HTTP mappings): AUTH_REQUIRED, ACCESS_EXPIRED, NOT_ENTITLED, CONTENT_UNAVAILABLE, MEDIA_INVALID, NO_ELIGIBLE_ITEMS, QUESTION_INVALID, SESSION_CONFLICT, REVIEW_CONFLICT, SAVE_FAILED, CLOCK_POLICY_REQUIRED, PACKAGE_INVALID, STORAGE_INSUFFICIENT, UNSUPPORTED_VERSION. Each error must leave state consistent, explain retry/re-auth/change scope where safe, avoid leaking personal data/secrets, and not fabricate success. Only transport API errors use the existing server error contract. Logical names are candidates for SDD.

## 5. Functional requirements (52 original FR)
FR-018–069, original 33 Must / 14 Should / 5 Could. B=Backend content/eligibility/contract, M=Mobile runtime, B+M=both. Test IDs AC-xxx-01 (positive) and AC-xxx-02 (negative) are stable proposed trace anchors; test design and exact boundary values to be refined in 09A.08/feature specification. No tests executed in this documentation task. All acceptance scenarios inherit SR-01–14; gate names defined in section 9. FR priority is not changed by examples.
### FR-018 — Bắt đầu phiên học Flashcard
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09D/K/M | **Screen (draft):** M11/M12 | **Use case:** UC09-02/03 | **Trace:** INV-04/20/21 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Learner + installed eligible scope; persist pinned session, no eligible item explains why.

- AC-018-01: Given A learner with an eligible installed scope and no active session, when starts Flashcard, then a pinned session and reproducible queue are persisted; zero eligible items produces an explained empty state.
- AC-018-02: Verify boundary/negative case(s): guest, expired identity, missing content, existing paused session; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-019 — Lật mặt trước và mặt sau
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09K/M | **Screen (draft):** M12 | **Use case:** UC09-02/03 | **Trace:** INV-09/10 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Reveal persisted before rating; flip repeatedly does not mutate schedule; distinguish self-rated recall vs scored answer.

- AC-019-01: Given A presented Flashcard, when flips front/back repeatedly after recall, then the presentation changes without rating or schedule mutation; reveal order is recorded.
- AC-019-02: Verify boundary/negative case(s): reveal before recall cannot count as independent evidence; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-020 — Chuyển sang từ tiếp theo hoặc từ trước
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09D/K | **Screen (draft):** M12 | **Use case:** UC09-02/03 | **Trace:** INV-11/21 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Cursor persists; already rated item read-only; returning never duplicates review.

- AC-020-01: Given A session with rated and unrated items, when moves forward/back and resumes, then cursor and item order persist; a previously rated opportunity is read-only.
- AC-020-02: Verify boundary/negative case(s): double navigation, out-of-range cursor, crash; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-021 — Phát âm từ vựng trong Flashcard
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09G/H | **Screen (draft):** M12 | **Use case:** UC09-02/03 | **Trace:** INV-17/24 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Resolve pinned approved default audio; replay does not rate; missing asset explicit.

- AC-021-01: Given A word with approved pinned audio, when requests playback from Flashcard, then the matching recording plays; neither playback nor replay writes a review.
- AC-021-02: Verify boundary/negative case(s): asset missing, corrupt or unauthorized; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-022 — Đánh giá mức nhớ bằng Again, Hard, Good, Easy
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M | **Screen (draft):** M12 | **Use case:** UC09-02/03 | **Trace:** INV-09/10/12 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Valid rating only in review opportunity; exact semantics and policy approval before implementation.

- AC-022-01: Given An eligible review opportunity, when submits one of Again/Hard/Good/Easy under approved policy, then one accepted rating is associated with the opportunity; result reflects pinned scheduler policy.
- AC-022-02: Verify boundary/negative case(s): invalid rating, non-review mode, stale state, hint eligibility; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-023 — Lưu tiến độ sau mỗi lần đánh giá
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M/R | **Screen (draft):** M12 | **Use case:** UC09-02/03 | **Trace:** INV-11/12 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Review event, state and receipt atomic; crash/double tap cannot duplicate.

- AC-023-01: Given A valid rating, when is submitted, retried and interrupted at transaction boundaries, then event, state and receipt either all commit once or none commit; retry returns original receipt.
- AC-023-02: Verify boundary/negative case(s): same event different payload and competing IDs for same opportunity; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-024 — Xem kết quả sau khi hoàn thành buổi học
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09N/Q | **Screen (draft):** M13 | **Use case:** UC09-02/03 | **Trace:** INV-10/16 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Read-only summary, distinct words vs review counts; no extra rating.

- AC-024-01: Given A completed session, when opens the result twice, then distinct-word and review totals reconcile to committed records; no new events created.
- AC-024-02: Verify boundary/negative case(s): aborted/empty session and partial progress not shown as completed; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-025 — Đảo ngẫu nhiên thứ tự Flashcard
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09K | **Screen (draft):** M12 | **Use case:** UC09-03 | **Trace:** INV-21 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Seed/order persisted; never shuffle away due/learning policy; resume exact sequence.

- AC-025-01: Given A valid session with shuffle enabled, when is created and reopened, then persisted order has each intended opportunity once and is unchanged on resume.
- AC-025-02: Verify boundary/negative case(s): due/relearning priorities remain valid; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-026 — Tùy chỉnh nội dung hiển thị ở mỗi mặt
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09K/M | **Screen (draft):** M12 | **Use case:** UC09-03 | **Trace:** INV-19 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Display preference must not change assessed cue or semantic identity silently.

- AC-026-01: Given A user changes card display preferences, when reopens a card, then presentation changes only within the approved cue contract.
- AC-026-02: Verify boundary/negative case(s): a changed assessed direction cannot silently reuse old state; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-027 — Tự động phát Flashcard
**Priority (unchanged):** Could | **Owner:** M | **Epic:** 09D/K | **Screen (draft):** Chưa có mapping core | **Use case:** UC09-03 | **Trace:** INV-10 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Later; presentation only, no automatic completion or rating.

- AC-027-01: Given An opted-in autoplay session, when advances presentation, then no rating, completion or mastery is inferred without eligible user action.
- AC-027-02: Verify boundary/negative case(s): pause, interruption, unsupported media; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; future, not MVP obligation.

### FR-028 — Phát audio tiếng Trung của từng từ
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09G/H | **Screen (draft):** M07/M09/M12 | **Use case:** UC09-01/03 | **Trace:** INV-05/17/24 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Exact word revision and approved audio, not unrelated reading.

- AC-028-01: Given An approved audio asset for a pinned word revision, when is selected, then the expected lexical reading plays with correct metadata.
- AC-028-02: Verify boundary/negative case(s): ambiguous reading, unavailable or mismatched asset; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-029 — Phát lại audio nhiều lần
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09H | **Screen (draft):** M07/M12 | **Use case:** UC09-01/03 | **Trace:** INV-10/24 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Replay allowed in learning; assessment replay policy pinned; no extra review.

- AC-029-01: Given An eligible teaching-mode recording, when is replayed repeatedly, then playback repeats without altering review or score.
- AC-029-02: Verify boundary/negative case(s): checkpoint replay limits if later approved; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-030 — Phát audio offline
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09H/R | **Screen (draft):** M12 | **Use case:** UC09-01/03 | **Trace:** INV-17/18/24 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Authorized downloaded audio plays without network; corrupt/missing file reported.

- AC-030-01: Given An authorized installed recording and valid local session, when device network is disabled and play requested, then audio plays from local verified bytes without server request.
- AC-030-02: Verify boundary/negative case(s): missing or corrupt bytes explicitly unavailable; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-031 — Điều chỉnh tốc độ phát âm
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09H | **Screen (draft):** M12 | **Use case:** UC09-01/03 | **Trace:** INV-24 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Slow mode labeled; playback respects objective and does not invent pronunciation.

- AC-031-01: Given A recording with supported playback controls, when speed changes, then playback uses selected supported speed and displays the mode.
- AC-031-02: Verify boundary/negative case(s): unsupported speed, no changed lexical reading; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-032 — Tự động phát âm khi mở Flashcard mới
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09H | **Screen (draft):** M12 | **Use case:** UC09-01/03 | **Trace:** INV-09 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Opt-in setting; no autoplay during a prompt if it reveals assessed answer.

- AC-032-01: Given Autoplay enabled in an eligible Flashcard mode, when next item opens, then approved recording plays without leaking assessed answer.
- AC-032-02: Verify boundary/negative case(s): setting off and assessment cue restrictions; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-033 — Lựa chọn giọng nam hoặc giọng nữ nếu có
**Priority (unchanged):** Could | **Owner:** B+M | **Epic:** 09H | **Screen (draft):** Chưa có mapping core | **Use case:** UC09-01/03 | **Trace:** INV-17 | **Gate:** G-MEDIA.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Later; only licensed, verified voice metadata; absence not fabricated.

- AC-033-01: Given A word with verified eligible voice alternatives, when user selects one, then chosen voice is matched to same target reading.
- AC-033-02: Verify boundary/negative case(s): one voice or unknown metadata does not imply alternatives; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; future, not MVP obligation.

### FR-034 — Ghi âm phát âm của người học
**Priority (unchanged):** Could | **Owner:** M | **Epic:** 09G/H | **Screen (draft):** Chưa có mapping core | **Use case:** UC09-01/03 | **Trace:** INV-24 | **Gate:** G-FUTURE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Later; explicit microphone consent and retention policy; self-recording not mastery.

- AC-034-01: Given An opted-in future recording mode, when user grants or denies microphone access, then recording requires permission; refusal is nonblocking and unvalidated output unscored.
- AC-034-02: Verify boundary/negative case(s): retention and deletion policy required; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; future, not MVP obligation.

### FR-035 — Chấm điểm phát âm của người học
**Priority (unchanged):** Could | **Owner:** Future | **Epic:** 09G/H/L | **Screen (draft):** Ngoài MVP | **Use case:** UC09-01/03 | **Trace:** INV-24 | **Gate:** G-FUTURE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: No score until validated speech-assessment approach; no paid ASR commitment.

- AC-035-01: Given A future pronunciation assessment with validated model/rubric, when a recording is evaluated, then only validated capability is scored with documented uncertainty.
- AC-035-02: Verify boundary/negative case(s): unvalidated model or unavailable service must not produce fabricated score; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: future scope review and validation before implementation; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; future, not MVP obligation.

### FR-036 — Hiển thị hướng dẫn thứ tự nét chữ bằng animation
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09F/I | **Screen (draft):** M09/M10 | **Use case:** UC09-05 | **Trace:** INV-04/17 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Guest demo permitted; exact approved stroke JSON and revision.

- AC-036-01: Given A public character with approved stroke revision, when guest opens DEMO, then matching stroke-order animation displayed; zero learner records written.
- AC-036-02: Verify boundary/negative case(s): invalid JSON or missing asset shown unsupported; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-037 — Phát lại animation viết chữ
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Replay resets demonstration cursor only, no learning evidence.

- AC-037-01: Given A stroke demo already viewed, when replay requested, then animation resets/replays only.
- AC-037-02: Verify boundary/negative case(s): no writing attempt or review created; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-038 — Hiển thị số lượng nét của chữ Hán
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09F/I | **Screen (draft):** M09/M10 | **Use case:** UC09-05 | **Trace:** INV-17 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Use reviewed metadata matching stroke asset; missing data explicit.

- AC-038-01: Given A character with reviewed stroke metadata, when detail is displayed, then count matches pinned approved data.
- AC-038-02: Verify boundary/negative case(s): mismatch or missing data is unavailable, not guessed; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-039 — Luyện viết bằng ngón tay trên màn hình
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08/20 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Learner TRACE with eligible stroke content; guest only demo.

- AC-039-01: Given An authenticated learner with eligible strokes, when draws on TRACE canvas, then stroke attempt handled in the pinned session.
- AC-039-02: Verify boundary/negative case(s): guest gate, loss of access, canvas error; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-040 — Kiểm tra thứ tự và hình dạng nét viết
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Approved matcher and tolerances, per-stroke feedback; not full linguistic scoring.

- AC-040-01: Given An approved matcher fixture with correct and incorrect strokes, when learner traces, then order and shape feedback distinguish golden positive and negative cases within approved tolerance.
- AC-040-02: Verify boundary/negative case(s): no full handwriting proficiency claim; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-041 — Hiển thị gợi ý khi người dùng viết sai
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08/09 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Record assistance before next attempt; no unaided credit.

- AC-041-01: Given An incorrect stroke, when learner receives a hint and retries, then assistance is recorded before retry; feedback is specific.
- AC-041-02: Verify boundary/negative case(s): hinted retry not independent writing evidence; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-042 — Xóa và viết lại chữ Hán
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08/09 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Clear canvas, preserve mistake history as policy; restart does not create mastery.

- AC-042-01: Given A partially traced character, when learner clears and restarts, then canvas resets while history follows explicit policy.
- AC-042-02: Verify boundary/negative case(s): no automatic pass, no hidden review; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-043 — Luyện viết từng chữ trong từ nhiều âm tiết
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09F/I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-04/06 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Ordered pinned character occurrences (including repeats), not dedup character list.

- AC-043-01: Given A word with ordered repeated characters, e.g. 谢谢, when writing exercise traverses occurrences, then both positions are presented in order with pinned character data.
- AC-043-02: Verify boundary/negative case(s): supplementary Han and repeated IDs; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-044 — Điều chỉnh tốc độ animation
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Accessible speed/reduce-motion; no effect on score.

- AC-044-01: Given A supported demo, when animation speed changed, then selected speed applies to animation only.
- AC-044-02: Verify boundary/negative case(s): reduce-motion/accessibility and unsupported options; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-045 — Hiển thị bộ thủ bằng màu khác
**Priority (unchanged):** Should | **Owner:** B+M | **Epic:** 09F/I | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-05 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Verified radical data, no inferred decomposition or color-only accessibility.

- AC-045-01: Given A character with verified radical metadata, when radical display requested, then correct component highlighted with accessible non-color cue.
- AC-045-02: Verify boundary/negative case(s): no invented radical if data missing; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-046 — Kiểm tra viết chữ không nhìn mẫu
**Priority (unchanged):** Should | **Owner:** B+M | **Epic:** 09I/L | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-08/09 | **Gate:** G-SCOPE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: No template reveal; independent writing evidence; proposed promotion requires PO.

- AC-046-01: Given An independent-writing prompt (Should), when learner writes without visible model, then only unaided evidence is recorded when no assistance occurred.
- AC-046-02: Verify boundary/negative case(s): reveal/hint invalidates independent classification; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-047 — Lưu thống kê số lần viết sai
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09I/Q | **Screen (draft):** M10/M19 | **Use case:** UC09-05 | **Trace:** INV-08/16 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Count attempts/errors by character occurrence and policy, not overwrite on restart.

- AC-047-01: Given A writing session with wrong strokes and restart, when statistics opened, then errors reconcile to recorded attempts according to policy.
- AC-047-02: Verify boundary/negative case(s): restart does not silently erase or double count; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-048 — Đề xuất luyện lại những chữ thường xuyên viết sai
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09I/O | **Screen (draft):** M10 | **Use case:** UC09-05 | **Trace:** INV-10/16 | **Gate:** G-STROKE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Derived from error events; no auto FSRS rating.

- AC-048-01: Given A learner with repeated writing errors, when targeted practice requested, then eligible weak characters are suggested from owner-local evidence.
- AC-048-02: Verify boundary/negative case(s): no FSRS mutation or cross-account results; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-049 — Kiểm tra chữ Hán → nghĩa tiếng Việt
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09E/K/L | **Screen (draft):** M15/M16 | **Use case:** UC09-06 | **Trace:** INV-05/07 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Objective-specific accepted meaning; unique valid distractors, no ambiguous polysemy.

- AC-049-01: Given A reviewed Hanzi-to-meaning question, when answers presented and submitted, then rubric determines correct answer with distinguishable alternatives.
- AC-049-02: Verify boundary/negative case(s): polysemy/context collision rejected; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-050 — Kiểm tra nghĩa tiếng Việt → chữ Hán
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09E/K/L | **Screen (draft):** M15/M16 | **Use case:** UC09-06 | **Trace:** INV-05/07 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Context resolves multiple accepted translations; choice vs typed production distinguished.

- AC-050-01: Given A Vietnamese-to-Hanzi question, when options shown and answer submitted, then correct contextual target accepted; alternatives valid and distinct.
- AC-050-02: Verify boundary/negative case(s): multiple acceptable forms disambiguated, recognition not typed production; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-051 — Kiểm tra chữ Hán → Pinyin
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09G/K/L | **Screen (draft):** M15/M16 | **Use case:** UC09-06 | **Trace:** INV-05/07 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Rubric pins reading context and tone representation, not search normalizer.

- AC-051-01: Given A Hanzi-to-Pinyin question, when answer is evaluated, then reviewed reading and objective-specific tone normalization used.
- AC-051-02: Verify boundary/negative case(s): accent-stripping search normalization not used for scoring; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-052 — Nghe audio và chọn chữ Hán
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09H/K/L | **Screen (draft):** M15/M16 | **Use case:** UC09-06 | **Trace:** INV-07/24 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Eligible audio, no leaked transcript; homophone ambiguity resolved or excluded.

- AC-052-01: Given An eligible audio-to-Hanzi question, when learner listens and selects, then pinned audio used; options distinguish target without transcript leak.
- AC-052-02: Verify boundary/negative case(s): homophones and missing media handled explicitly; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-053 — Tạo bài kiểm tra từ các từ đã học
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09K/L | **Screen (draft):** M15 | **Use case:** UC09-06 | **Trace:** INV-07/20/21 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Use per-owner learned set and selected scope; insufficient pool yields explicit alternative.

- AC-053-01: Given An eligible learned-word set for one account, when generates quiz within scope, then selected questions come from that set and pinned allowed inputs.
- AC-053-02: Verify boundary/negative case(s): insufficient candidates gives explicit safe alternative or no quiz; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-054 — Chấm điểm và hiển thị đáp án
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09K/L | **Screen (draft):** M16/M17 | **Use case:** UC09-06 | **Trace:** INV-09/22 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Pinned rubric and denominator; normal quiz immediate feedback; assessment end feedback proposal.

- AC-054-01: Given A practice quiz answer and pinned rubric, when learner submits and opens summary, then correctness, feedback and totals match rubric and denominator; retry history separate.
- AC-054-02: Verify boundary/negative case(s): assessment end-feedback only if separately approved; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-055 — Lưu lịch sử bài kiểm tra
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09L/Q | **Screen (draft):** M16–M18 | **Use case:** UC09-06/07 | **Trace:** INV-10/20 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Persist attempt, answers, score version and status; no silent FSRS mutation.

- AC-055-01: Given A quiz with committed answers, when app restarts and history opened, then session/answers remain owner-scoped and reproducible.
- AC-055-02: Verify boundary/negative case(s): abort and incomplete status retained, no FSRS mutation; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-056 — Xem lại các câu trả lời sai
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09L/O | **Screen (draft):** M17/M18 | **Use case:** UC09-06/07 | **Trace:** INV-04/20 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Read exact historical prompt/rubric; retired content handled under rights policy.

- AC-056-01: Given A prior quiz with wrong answers, when learner views review, then wrong-answer record matches historical variant/rubric; restricted assets not leaked.
- AC-056-02: Verify boundary/negative case(s): content retired and account switch; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-057 — Kiểm tra bằng cách nhập chữ Hán
**Priority (unchanged):** Should | **Owner:** B+M | **Epic:** 09E/K | **Screen (draft):** M16 | **Use case:** UC09-06 | **Trace:** INV-05/07 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: NFC and explicit rubric; no arbitrary fuzzy acceptance.

- AC-057-01: Given A typed-Hanzi quiz with approved normalization, when learner submits valid/invalid variants, then only rubric-accepted variants are correct.
- AC-057-02: Verify boundary/negative case(s): no arbitrary fuzzy match; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-058 — Kiểm tra bằng cách nhìn hình ảnh
**Priority (unchanged):** Should | **Owner:** B+M | **Epic:** 09K | **Screen (draft):** M16 | **Use case:** UC09-06 | **Trace:** INV-17/24 | **Gate:** G-QUIZ.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Image approved and unambiguous; missing image means unavailable.

- AC-058-01: Given A verified unambiguous licensed image prompt, when learner responds, then question matches reviewed target.
- AC-058-02: Verify boundary/negative case(s): missing or ambiguous image not scored; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-059 — Kiểm tra giới hạn thời gian
**Priority (unchanged):** Could | **Owner:** M | **Epic:** 09L | **Screen (draft):** M16 | **Use case:** UC09-06 | **Trace:** INV-13 | **Gate:** G-ASSESS.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Later; monotonic elapsed time and accessibility policy; no fake result on pause.

- AC-059-01: Given A future timed quiz, when app pauses or wall clock changes, then elapsed-time policy is applied without inventing score.
- AC-059-02: Verify boundary/negative case(s): accessibility and timeout semantics pending; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; future, not MVP obligation.

### FR-060 — Thi thử toàn bộ từ vựng theo cấp độ
**Priority (unchanged):** Should | **Owner:** B+M | **Epic:** 09L | **Screen (draft):** M15 | **Use case:** UC09-06 | **Trace:** INV-22/25 | **Gate:** G-ASSESS.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Level scope coverage, not official exam certification; no protected mock corpus.

- AC-060-01: Given An eligible level-wide practice pool, when learner requests vocabulary mock quiz, then scope and coverage are stated; score not an official exam certification.
- AC-060-02: Verify boundary/negative case(s): insufficient eligible items or unverified syllabus; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-061 — Tạo lịch ôn tập cho từng từ đã học
**Priority (unchanged):** Must | **Owner:** B+M | **Epic:** 09M | **Screen (draft):** M12/M14 | **Use case:** UC09-04 | **Trace:** INV-01/19 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: One word-level recognition card proposed in baseline; semantic objective extension pending approval.

- AC-061-01: Given A learner completes approved first learning/review opportunity, when scheduler enrollment rule applies, then eligible learned target has one scheduling identity per owner and semantic version.
- AC-061-02: Verify boundary/negative case(s): exact enrollment/granularity policy open; same word across topics not duplicated; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Backend content contract/validation plus Mobile integration/device tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-062 — Tính toán thời điểm ôn tiếp theo
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M | **Screen (draft):** M12/M14 | **Use case:** UC09-04 | **Trace:** INV-11/13 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Pinned library, valid rating/time, deterministic reference vectors.

- AC-062-01: Given A known scheduler vector and fixed time, when eligible rating is applied, then next due matches pinned library and approved configuration.
- AC-062-02: Verify boundary/negative case(s): invalid timestamp, clock rollback and version mismatch; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-063 — Hiển thị danh sách từ đến hạn ôn hôm nay
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09C/M | **Screen (draft):** M01/M14 | **Use case:** UC09-04 | **Trace:** INV-14/17/20 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Due boundary and local date policy explicit; blocked items reported, no loss.

- AC-063-01: Given A fixed local-date boundary and eligible due records, when due list loads, then due/overdue/relearning and blocked content are shown according to approved time policy.
- AC-063-02: Verify boundary/negative case(s): DST/timezone, zero due, missing package; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-064 — Tính lịch ôn bằng FSRS theo đánh giá và trạng thái thẻ
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M | **Screen (draft):** M12/M14 | **Use case:** UC09-04 | **Trace:** INV-11/12/13 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: FSRS version and parameters approved; atomic update per opportunity.

- AC-064-01: Given A known FSRS state, configuration and rating, when review is committed, then state and next due match versioned reference vector and persisted history.
- AC-064-02: Verify boundary/negative case(s): stale or concurrent state cannot overwrite; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-065 — Đưa từ bị quên trở lại hàng đợi học
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M | **Screen (draft):** M12/M14 | **Use case:** UC09-04 | **Trace:** INV-11/12 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Again triggers approved relearning policy; no duplicate queue entry.

- AC-065-01: Given A review rated Again, when queue is recalculated, then approved relearning rule makes the target eligible as specified without duplicate scheduling identity.
- AC-065-02: Verify boundary/negative case(s): same-day steps and exact intervals pending; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-066 — Lưu lịch sử các lần ôn tập
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M/Q | **Screen (draft):** M12/M13/M14 | **Use case:** UC09-04 | **Trace:** INV-11/19/20 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Immutable normal-operation log with rating, time, algorithm and card semantic version.

- AC-066-01: Given Committed reviews for one owner, when history is read and app restarted, then rating/time/card/version records remain consistent with state; no other owner visible.
- AC-066-02: Verify boundary/negative case(s): deletion/export only via approved policy; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.

### FR-067 — Ưu tiên những từ thường xuyên trả lời sai
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09O | **Screen (draft):** M14 | **Use case:** UC09-04 | **Trace:** INV-10/16 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Explainable targeted queue; no automatic fake reviews, preserve due rules.

- AC-067-01: Given A learner has repeated mistakes, when weak-item practice is selected, then selection is explainable from eligible owner-local evidence without falsifying ratings.
- AC-067-02: Verify boundary/negative case(s): due-order override requires explicit policy; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-068 — Ôn tập riêng theo chủ đề
**Priority (unchanged):** Should | **Owner:** M | **Epic:** 09C/M | **Screen (draft):** M14 | **Use case:** UC09-04 | **Trace:** INV-01/20 | **Gate:** G-CORE.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Filter pinned topic scope; one card state per owner+card version across topics.

- AC-068-01: Given A card belongs to multiple topics, when learner filters review by topic, then same underlying card and due state reused, no duplicate enrollments.
- AC-068-02: Verify boundary/negative case(s): unavailable content and scope changes; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; later/after core unless explicitly promoted.

### FR-069 — Sử dụng FSRS ngay trong MVP; lưu phiên bản thuật toán
**Priority (unchanged):** Must | **Owner:** M | **Epic:** 09M | **Screen (draft):** M12/M14 | **Use case:** UC09-04 | **Trace:** INV-11/19 | **Gate:** G-MEM.

Requirement: the system shall provide the capability stated in the heading, subject to approved authorization, content and session policies. Detailed constraint: Version pin, reference vectors and migration policy; no fixed 1–3–7–14 scheduler.

- AC-069-01: Given An approved FSRS library/version/configuration, when core MVP review executes and later upgrades, then algorithm version recorded per event and compatibility tested; not fixed interval replacement.
- AC-069-02: Verify boundary/negative case(s): unsupported version requires approved migration; enforce the detailed constraint above and shared failure rules in section 4, with no unauthorized state or false success. Where a policy is unresolved, the test is BLOCKED_POLICY until an approved expected result exists.
- Verification: Mobile unit/repository and device workflow tests; evidence pending. Status: SPECIFIED_NOT_ACCEPTED; baseline core obligation.


## 6. Proposed extended requirements — pending approval
These sixteen BR retain their identifiers from analysis. Existing safety obligations in an overlapping BR do not become optional because new scope is pending. Separate future additions from baseline in change control. BAC identifiers are proposed validation scenarios, not new approved FR.
| Candidate ID | Proposed capability | PED / CR / INV trace | Owner and suggested scope | Acceptance proposal | Status |
|---|---|---|---|---|---|
| BR09-01 | Versioned curriculum, units, lessons and observable objectives; DAG prerequisites, independent checks | PED01/12; CR01/12; INV01–04/25 | Proposed core B content/M runtime | BAC-01: reject cycle, missing objective/ref; official syllabus label only verified | PENDING_PO (baseline obligations remain) |
| BR09-02 | Separate immutable learning release and catalog dependencies; review, publication and audit | PED12; CR01/11/12; INV04/17–19 | Proposed core B | BAC-02: changed lesson never mutates sealed catalog; stale/revoked dependencies block | PENDING_PO (baseline obligations remain) |
| BR09-03 | Stable curated lexical sense and contextual reading, not raw Hanzi as key | PED03/04/12; CR03/05; INV01/05/19 | Proposed core B | BAC-03: polysemy, pronunciation and semantic updates explicit; no automatic gloss split | PENDING_PO (baseline obligations remain) |
| BR09-04 | Structured Pinyin/tones foundation including lexical/surface tone and confusable sound | PED04; CR05; INV05/24 | Proposed core B+M | BAC-04: reviewed contrast with valid accepted answers; no fabricated audio/score | PENDING_PO (baseline obligations remain) |
| BR09-05 | Verified character components/confusable groups and distinguish trace vs independent writing | PED05; CR06; INV06/08 | Proposed core content + optional advanced writing (FR046 Should) | BAC-05: trace not independent evidence; verify source components | PENDING_PO (baseline obligations remain) |
| BR09-06 | Authored graded dialogue/passage, grammar and token links | PED01/04/12; CR08; INV05/06/24 | Proposed minimal context core, broader reading later B+M | BAC-06: NFC codepoint span correctness, pinned senses, review language/media | PENDING_PO (baseline obligations remain) |
| BR09-07 | Deterministic templates, approved variants/rubrics and explicit error categories | PED02/08/10; CR09; INV07/09/21 | Proposed core B+M | BAC-07: seed reproducible; duplicate/correct distractor rejected; no LLM | PENDING_PO (baseline obligations remain) |
| BR09-08 | Distinct teaching, guided/free practice, scheduled review and assessment; track assistance | PED02/06/10; CR04; INV08–12/22 | Core safety for existing FR + expanded modes proposal B+M | BAC-08: non-review zero scheduling updates; replay cannot gain independent credit | PENDING_PO (baseline obligations remain) |
| BR09-09 | Configurable time-budget plan, review-first, missed-day replan | PED07; CR02; INV14 | TBD until OPEN-02 PO, M | BAC-09: due workload pauses new, replan history retained | PENDING_PO (baseline obligations remain) |
| BR09-10 | Sense-specific local notebook and explicit card enrollment | PED12; CR07; INV15/20 | Later baseline FR014 Should,017 Could; MVP promotion request M | BAC-10: repeat save idempotent, enrollment separate | PENDING_PO (baseline obligations remain) |
| BR09-11 | Objective-specific evidence, independent checkpoint/transfer and delayed retention, transparent unknown | PED03/08–10; CR10; INV08/09/16/22 | FR071 Must basic distinction; rich assessment/mastery extension candidate B+M | BAC-11: no FSRS/XP=mastery; held-out first attempt and policy version | PENDING_PO (baseline obligations remain) |
| BR09-12 | Card semantic identity/version, compatible state migration, receipt and scheduler fencing | PED06/12; CR03/14; INV11–13/19 | Core integrity + granularity extension decision B+M | BAC-12: exactly once; stale state conflicts, incompatible state not copied | PENDING_PO (baseline obligations remain) |
| BR09-13 | Verified learning content install, dependency closure, core offline, rights & account policy | PED11/12; CR11/12; INV17–20 | Core safety FR118/103–106/111; new learning format candidate B+M | BAC-13: atomic failure rollback, access expiry policy and no online dependency | PENDING_PO (baseline obligations remain) |
| BR09-14 | Accessible prompts and optional reminders/goals without punitive constraints | PED07/11; CR13; INV23/24 | Accessibility baseline NFR013; reminders Should; achievement Could M | BAC-14: support larger text, contrast, replay policy; no XP effect | PENDING_PO (baseline obligations remain) |
| BR09-15 | Owner-isolated local history, deletion and explicit export/restore policy | PED12; CR14; INV20/26 | Isolation/deletion Must; backup Should; M + identity B | BAC-15: wrong owner backup rejected; no progress upload; atomic restore | PENDING_PO (baseline obligations remain) |
| BR09-16 | Content and pedagogical QA, review provenance and pilot before efficacy claims | PED01–12; CR01–14; INV03/07/22/25 | Proposed acceptance process across 09T | BAC-16: technical checks and linguistic reviewer distinct; exploratory pilot not certification | PENDING_PO (baseline obligations remain) |

## 7. Cross-cutting requirement dependencies (not a replacement for full product SRS)
| FR | Source priority | Impact / disposition |
|---|---|---|
| 001,002,006 | Must | Level selection, resume session; catalog reused, M01/M05/M06/M11/M12 local behavior |
| 003–005,007–008,072,083 | TBD | Custom plan/task/day/reschedule/progress/goal not automatic MVP; OPEN-02; proposal below |
| 009–013 | Must | Public catalog/search/detail/image if present; existing Task 08 contracts, no redesign |
| 014,015,016 | Should | Favorites, notes, related words; 014/015 personal local, 016 catalog existing |
| 017 | Could | Personal decks; CR07 notebook MVP promotion needs approval |
| 070,071,073 | Must | Learned count, distinct recall evidence, daily history; mastery threshold unresolved |
| 074–078 | Should | Accuracy, duration, streak, topic retention, writing stats; define denominators, privacy and time policy |
| 079 | Could | Achievements; not core, no mastery influence |
| 080–082,084–086 | Should | Appearance, font size, autoplay, reminders, reset with explicit confirmation and owner scope |
| 087–093 | Must | Content pipeline/media inputs existing; lesson/grammar/sense editorial extensions are new change requests |
| 094–097 | Should | Dataset versions, backup/restore, additional vocabulary datasets; versioning safety remains required for core via NFR/FR106 |
| 098 | Could/outside MVP | No progress sync |
| 099–106,109–112 | Must | Catalog/download/install/update/rights/admin/content dedup/rollback; current backend scope local/test only; 09R adds learning format candidate |
| 107,108 | Should | Remove downloaded bytes preserving progress, storage management |
| 113–121 | Must | Account/guest/learner permissions, offline identity lifetime, isolation, logout/delete; no offline revocation guarantee |
| 122–130 | Must | Admin authoring/audit/build/publish; existing vocab scope; lesson content editor extension requires new requirement |
No complete FR status beyond scoped dependency analysis. S2 M22/M23 Later and M24/M25 TBD; preserve until change approval.



## 8. Non-functional requirements (27 baseline NFR)
| NFR | Baseline requirement/target | Scope / owner | Verification contract | Status |
|---|---|---|---|---|
| NFR-001 | startup <3s on reference device | Mobile cold launch timing protocol, Samsung A05 candidate; iOS device TBD | NAC-001: Release build cold start on named Android/iOS devices; record time to interactive, individual samples, p50/p95/max; original target <3 s; protocol and percentile pending. | NOT_VERIFIED |
| NFR-002 | flashcard transition <200ms | Mobile local transition timing with real data; distinguish backend search P95 | NAC-002: Measure user next action to usable rendered card with local dataset and pinned fixture; target <200 ms; include cold/warm and restart, record distribution; not API search metric. | NOT_VERIFIED |
| NFR-003 | local audio start <500ms | Mobile offline playback benchmark | NAC-003: Measure play action to audible local playback start with representative assets; target <500 ms; airplane mode and corrupt/missing asset control; protocol pending. | NOT_VERIFIED |
| NFR-004 | offline core after valid login/package | M airplane-mode introduction/review/quiz/trace; auth policy gate | NAC-004: After authorized install and login, airplane mode: begin/resume flashcard, due review, trace, quiz and playback; no learning network dependency; expiry tests blocked until policy. | NOT_VERIFIED |
| NFR-005 | no loss of saved progress on shutdown | SQLite crash/restart and atomic review test | NAC-005: Force process termination before/after transaction commit; recover exactly committed reviews/answers with no lost acknowledged progress or duplicate event. | NOT_VERIFIED |
| NFR-006 | unique vocab identity | reuse catalog stable IDs; duplicate notebook/card/refs rejected | NAC-006: Import duplicate stable IDs and conflicting revisions; reject conflicts, preserve legitimate distinct senses/homographs; no duplicated identity. | NOT_VERIFIED |
| NFR-007 | audio matches Hanzi/Pinyin | B reviewer + media QA, contextual reading validated | NAC-007: Editorially verify exact Hanzi/Pinyin/audio correspondence on approved dataset; check contextual readings, default asset and rights; count reviewed/failed/missing. | NOT_VERIFIED |
| NFR-008 | at least 10,000 words | B/M synthetic packages, realistic card counts, device memory/time; no assumed 50K learning performance | NAC-008: Load synthetic 10k words plus representative characters/cards and real eligible HSK1 when available; measure memory/storage/latency on reference devices; define limits before gate. | NOT_VERIFIED |
| NFR-009 | separated business modules | domain boundaries, ArchUnit/module tests | NAC-009: Dependency/architecture tests enforce context/port boundaries; no Mobile-state API or reverse module dependency. | NOT_VERIFIED |
| NFR-010 | one-hand usability | mobile task completion UX test | NAC-010: Conduct named one-handed task flows (start/review/answer/back/replay); record completion and accessibility findings, usability threshold pending. | NOT_VERIFIED |
| NFR-011 | Android/iOS Expo compatibility | native builds and device tests | NAC-011: Build and execute core workflows on supported Android/iOS versions and actual devices; exact Expo/platform support matrix approved before release. | NOT_VERIFIED |
| NFR-012 | local per-account progress, no MVP sync | network audit verifies no learner-state uploads | NAC-012: Inspect network requests and server DB/logs while learning; no personal learning events uploaded; personal data remains owner-local. | NOT_VERIFIED |
| NFR-013 | font size and contrast | accessibility and writing/quiz controls; independent scoring not misrepresented | NAC-013: Verify font scaling, contrast, accessible labels, non-color feedback and reduced motion; document accommodated assessment semantics. | NOT_VERIFIED |
| NFR-014 | HSK1 resources target under 100 MB excluding runtime | device storage measurement; distinct from 32 MiB ZIP runtime limit | NAC-014: Measure installed HSK1 resource bytes excluding runtime; original target <100 MB; report separate compressed/expanded/staging sizes and 32 MiB local/test cap. | NOT_VERIFIED |
| NFR-015 | backup and restore mechanism | policy, owner-bound atomic restore; FR095/096 Should priority vs release NFR clarify | NAC-015: Test approved backup/restore on disposable owner-bound data, invalid checksum/schema/owner, atomic failure; MVP minimum pending GAP-12. | NOT_VERIFIED |
| NFR-016 | licenses before distribution | provenance and rights per text/asset incl learning extensions | NAC-016: Review rights/provenance of every distributed text/audio/image/stroke/font; block uncleared assets; no dataset coverage claim implies rights. | NOT_VERIFIED |
| NFR-017 | HTTPS, secrets server, admin auth, public rights | use approved security contracts, verify guards | NAC-017: Test authorization at server boundary, HTTPS in deployment, no JDBC/R2 secrets in client/logs; deny protected routes for unauthorized actor. | NOT_VERIFIED |
| NFR-018 | immutable package, checksum/schema/size/safe paths | verifier and staged installation | NAC-018: Reject bad checksum/schema/unsafe paths/expanded-size mismatch; package version immutable; independent verifier and installation tests. | NOT_VERIFIED |
| NFR-019 | failure retains old version/progress | corruption, network interruption, semantic compatibility | NAC-019: Fault inject interrupted update, insufficient space and incompatible version; previous eligible generation/history remain intact; no silent semantic state copy. | NOT_VERIFIED |
| NFR-020 | health/logging/no secrets/PG backup/restore | BE10/11 operational gate; no personal state in logs | NAC-020: Verify health checks, redacted logs and disposable PG backup/restore runbook; operational gate BE10/11, no learning data on server. | NOT_VERIFIED |
| NFR-021 | versioned API, schema/min_app_version, reject unsupported | package v1 gap: min app version absent; negotiate version in SDD, no silent mutation | NAC-021: Test versioned API, package schema and min-app-version contract; unknown version rejected; existing v1 unchanged; compatibility extension pending. | NOT_VERIFIED |
| NFR-022 | files directly from object storage, limits/pool | production gate; current bytea local/test not compliance | NAC-022: Production storage bypasses JVM artifact body under approved authorized URL/streaming contract and resource limits; measure pool/CPU/RAM; bytea dev/test not compliance. | NOT_VERIFIED |
| NFR-023 | credential/token security/expiry/revocation/rate limits | existing identity plus offline policy, SecureStore | NAC-023: Test credential/OTP/session controls per current identity design, SecureStore, token expiry/revocation/rate limit; offline lease policy separate. | NOT_VERIFIED |
| NFR-024 | cross-account isolation UI/repo/backup | A→B access, restore ownership, query tests | NAC-024: Switch A→B and attempt UI/query/restore/export of A; no cross-owner read/write; same-account return per approved policy. | NOT_VERIFIED |
| NFR-025 | audited admin actor/action/time/object, no secrets | learning release audit same transaction | NAC-025: Admin write/publish success audited atomically with actor/action/time/object, no secrets; failed transaction never claims successful publish. | NOT_VERIFIED |
| NFR-026 | account/data deletion, local-only recovery disclosure | explicit privacy/retention policy and confirmation | NAC-026: Test explicit deletion confirmation, approved local and server deletion scope, offline pending/error recovery and disclosure of local-only data. | NOT_VERIFIED |
| NFR-027 | Android/iOS and store/rights release checks | real device UAT and production readiness | NAC-027: Run Android/iOS UAT, rights check, store policy review and deployment release checklist; no public rollout until all applicable gates. | NOT_VERIFIED |
Numerical objectives are preserved, not claimed as measured. Performance methodology (sample size, hardware, build, cold/warm, percentile, network state) requires approval; do not silently reinterpret <200 ms flashcard as Search P95. NFR-014 storage goal differs from existing package cap. NFR-021 compatibility and NFR-022 production artifact delivery are open production concerns, not satisfied by current v1/bytea local/test. No release until rights, actual device and applicable production gates verified.

## 9. Policy decisions and readiness gates
| Gate | Definition of ready / blocker |
|---|---|
| G-CORE | Approved scope, existing catalog/identity contracts, local data model and session/resume/error behavior; offline auth decision required for offline acceptance |
| G-MEDIA | Exact approved asset/revision, rights, playback behavior and device fixture |
| G-STROKE | Valid stroke schema/asset, approved matcher/tolerances and known correct/incorrect fixtures; independent mode remains Should |
| G-QUIZ | Approved rubric/normalization/distractor/denominator and learned-set rules; separate from checkpoint extension |
| G-MEM | FSRS library/version, identity granularity, rating/enrollment, retention/steps, due ordering, clocks and event transaction policy approved; no guessed defaults |
| G-ASSESS | Scope/assessment rubric, eligibility/coverage/timeout (if applicable), held-out policy; no official exam claim |
| G-SCOPE | Explicit PO decision on added/promoted functionality; prior Must remains |
| G-FUTURE | Outside core; needs separate future authorization and validated capability |
Cross-cutting: do not implement dependent feature where policy is BLOCKED; design and bounded technical spikes permitted, not final behavior. No final database migration or API freeze before SDD review.

| Decision | Baseline conflict/risk | Recommendation (not approval) | Dependent task |
|---|---|---|---|
| GAP-01 | OPEN-02 plan TBD vs configurable 14-day goal and review-first | retain 14-day option as exposure, propose 10/20/36 pace with time budget; approve rule/default separately; no mandatory completion target | 09C |
| GAP-02 | S1 p14 one word recognition card proposal vs semantic sense/direction in 09A.03 | initially one required recognition direction per eligible curated target; approve per-word vs per-sense identity; optional second only justified, no four-card default | 09E/M |
| GAP-03 | S1 049–056 quiz + M16 immediate feedback vs independent held-out assessment | keep existing practice quiz immediate feedback; separate checkpoint extension with end feedback | 09K/L |
| GAP-04 | FR046 Should vs research independent handwriting as core evidence | preserve Should; request promotion if product requires independent writing mastery; otherwise report unknown | 09I/N |
| GAP-05 | FR014 Should, FR017 Could/M22 Later vs notebook proposed P0 | approve minimal bookmark/save separately or retain later; no silent full personal deck MVP | 09E/R |
| GAP-06 | S1 core flashcard/quiz/trace vs new curriculum, grammar, dialogue, Pinyin foundation | approve narrow guided-learning vertical slice as new scope; avoid giant all-epics implementation | 09B/D/G/J |
| GAP-07 | S1 mastery threshold TBD vs research multi-skill evidence | FR071 basic learned vs recall Must; no numeric mastery before threshold/pilot; rich evidence proposal | 09L/N |
| GAP-08 | Offline expiry/re-auth/deletion unresolved OPEN-01; current package learner/admin protected vs guest-download proposal | keep protected download and guest public lookup; define expiration/grace/return/logout/deletion; do not promise offline revocation | 09A.06/07/R |
| GAP-09 | Catalog v1 strict manifest, no minAppVersion; 32 MiB bytea local/test vs NFR014/021/022 | new negotiated version/companion, production object storage/signature; benchmark size; no runtime expansion | 09R |
| GAP-10 | HSK edition not verified; project 504/300/828 counts not official coverage | syllabus crosswalk and editorial source rights before label | 09B/T |
| GAP-11 | FSRS version/params/rating mapping/same-day and time anomaly policy open | approve tested TS library/version and vectors, explicit opportunities, no auto quiz rating; retention 0.90 only candidate | 09M |
| GAP-12 | NFR015 backup vs FR095/096 Should; local-only and account deletion | define MVP recovery minimum, export/restore priority, owner-bound integrity and retention, no cloud sync | 09A.06/R |
| GAP-13 | S1 Admin vocabulary workflows vs new lesson authoring & reviewer responsibility | approve authoring and editorial checks; not silently introduce new RBAC roles or duplicate catalog | 09D/S |
| GAP-14 | Original UI/API draft selects max revision; implementation uses level order/explicit release; old package API differs; JPA vs actual JDBC | use current implemented contracts, update screen/SDD at 09A.07; no legacy schema or API rewrite | 09A.07/S |
In 09A.06 group decisions into scope, security/privacy, curriculum/content, memory/pacing/assessment, compatibility and recovery. Record decision ID, approved value, approver, date, affected FR/BR/NFR/AC and version. No automatic acceptance based on CI.

## 10. Quality assurance and release criteria
- Baseline trace: each FR-018–069 has AC positive/negative IDs, priority, UC, screen candidate, epic, owner, INV and readiness gate. All 27 NFR have NAC identifiers; all 16 BR have BAC identifiers. Dependencies outside 52 are references, not claim of full 130-FR trace.
- Developer review: every implementation slice validates applicable rules and contract/schema, unit/integration tests, negative and race/failure cases, code format and exact SHA CI. QA independently tests findings and acceptance against actual fixtures; not rely on green CI alone.
- Backend BE-09 acceptance: approved educational content definition/validation, revision and dependency integrity, rights authorization and audit, deterministic package contract and synthetic fixtures, no learner-state API. Backend acceptance does not certify local FSRS or device learning.
- Mobile acceptance: actual Android and iOS core flows offline, crash/retry/account switch, exact FSRS library vectors, quiz ambiguity, audio/stroke matching, update/rollback, accessibility and measured NFR. Real HSK1 eligibility and actual data rights required, not assumed from prior coverage report.
- Educational QA: language reviewer verifies content/readings/answers, objectives, licensed assets and assessment independence; exploratory pilot from 09A.01 only if approved, no efficacy claim before evidence.
- Prior Task08/08B gate remains independent: last documented a2c22b2 FULL 101 measurements scoped targets met, overall warm/merge HOLD, 12 failed rows, independent QA and real-data gates open. No source changes, CI rerun or merge in this task; no release approval.
- Acceptance record per test: requirement IDs, AC/NAC/BAC ID, version/SHA and content digest, preconditions, steps, expected/actual, evidence/log/fixture, environment, status NOT_RUN/PASS/FAIL/BLOCKED_POLICY/NOT_APPLICABLE (with justification), finding ID, reviewer/date. No PASS for design-only work.

## 11. Change control and sign-off
| Review | Required before | Status |
|---|---|---|
| PO: confirm scope/priorities and GAP decisions | Freeze Learning SRS v1.0 and affected implementation | PENDING |
| Educational/content reviewer | Authoring/rubric and syllabus/rights acceptance | PENDING |
| Security/privacy reviewer | Offline entitlement, local isolation, deletion/export, package distribution | PENDING |
| Tech Lead / system designer | Physical SDD, contracts, feasibility, test gates | PENDING |
| Independent QA | Feature-group retest and release acceptance | PENDING |
Do not fabricate approvals. Draft change record: v0.1 — original 52 FR and 27 NFR preserved, shared behavior + acceptance trace, 16 candidate BR and 14 gap decisions, baseline dependencies retained. 09A.06 scope/ownership next; 09A.07 physical SDD; 09A.08 detailed backlog, AC/DoD and test plan. Individual feature-specific policies must be approved before dependent implementation even if overall scope is signed.

## 12. Self-review
Document generation checks sequential unique FR-018–069, priority counts 33/14/5, 52 positive + 52 negative AC IDs, sequential NFR-001–027, 16 BR with BAC IDs, 14 GAP rows and preserved source traces. Behavioral specifications derived from 09A.04 and 09A.03; exact values unresolved are explicitly policy-gated. No new FR IDs, no actual test execution, no invented coverage or learning efficacy. This is a reviewable SRS draft rather than signed baseline or code authorization.
