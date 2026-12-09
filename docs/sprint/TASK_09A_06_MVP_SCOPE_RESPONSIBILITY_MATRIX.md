# 09A.06 — MVP Scope & Responsibility Matrix

> **2026-12-07 PO update:** [Approved scope addendum](TASK_09_PO_SCOPE_APPROVAL_ADDENDUM.md) records all 14 product decisions and CR09-01 phase allocation. Older pending PO labels below are historical where superseded; original FR priorities and technical gate requirements remain. DEC09-12 encrypted local backup approved; optional M1+ matching/choice cloze, M2 contextual exercises, advanced essay deferred. No runtime authorization.
Date: 2026-12-06 | Revision 0.1 | **PROPOSED SCOPE — PO APPROVAL PENDING**
Repository: Lao Ban Learning | Design branch docs/task09-pedagogical-foundation
Baseline Learning SRS v0.1: 8058dd4bf8af52c61b829ff3cfe58b6d8525c0a8 (blob c616a9b74926f02ad283d3f1f054f30b4618e5d3). Source: [Learning SRS](TASK_09A_05_LEARNING_SRS.md), [Business Analysis](TASK_09A_04_BUSINESS_REQUIREMENTS_ANALYSIS.md), [Domain Model](TASK_09A_03_LEARNING_DOMAIN_MODEL.md), [Pedagogy](TASK_09A_01_PEDAGOGICAL_FOUNDATION.md), [Competitor research](TASK_09A_02_COMPETITOR_RESEARCH.md), [Backend First](BACKEND_FIRST.md), [Architecture Decisions](../architecture/DECISIONS.md). All scope decisions below are recommendations, not signatures. Original FR IDs and priority unchanged; no code authorization or SRS v1.0 freeze.

## 1. Product goals and constraints
Vietnamese-first Mandarin for adult beginners, low-end Android and iOS, locally executed learning after authenticated eligible install. Core daily loop: choose or resume learning, recall, feedback, due review, progress; eventually guided context. Keep cost near current infrastructure: Java21 Spring Boot modular monolith/JDBC/Postgres, Supabase DB host only, Expo/SQLite, React Admin and Python pipeline. No new paid AI service, server scheduler, learner-state backend, mandatory online scoring, queue/cache or new ES cluster. Dictionary search remains separate. Do not alter V1–V30, existing feature flags or rights policy. One initial level, 504 project words/300 Han/828 occurrences are inventory, not certified HSK coverage or eligible production package. Guest public lookup/audio/DEMO only; protected learner interaction. Keep Android/iOS and Admin Web product MVP, backend-first sequence.

## 2. Scope and release strategy
M1 = Core Learning Foundation, all 33 baseline Must in FR018–069 plus all applicable cross-cutting Must and NFR; Flashcard, four quiz directions, audio/offline, guided writing, FSRS, history, isolation, recovery/integrity. M1+ = optional convenience Should only after core stability, not mandatory for release except explicitly approved promotions or NFR requirements. M2 = proposed Guided Learning Experience within intended product MVP, subject to PO approval: minimal versioned curriculum, reviewed language/sense/reading, contextual lesson, Pinyin and grammar, deterministic templates, held-out checkpoint, evidence-first progress, configurable review-first plan and educational package. M1 and M2 are implementation increments, not permission for two public launches. M2 cannot replace baseline obligations. If M2 approved for MVP, its agreed acceptance is part of product MVP release. Later = deferred from proposed MVP; preserve original priorities. Recovery and independent writing promotion explicitly tracked; no silent changes.
Distinguish backend acceptance, mobile integration, internal alpha, real-data acceptance and production. A passing backend does not pass device flows. Content pilot is not full curriculum, no promises of dates/learning efficacy. Prior Task08/08B: last documented a2c22b2 FULL 101 rows scoped warm MET, overall warm/merge HOLD (12 failed rows), independent QA/real-data gates open. No new CI check in this task; no merge.

## 3. Baseline 52-FR disposition matrix
Generated from pinned SRS headings. B = backend content/contract, M = mobile runtime, Future = deferred. M1 preserves 33 Must; seven Should optional M1+, FR046 proposed M2 promotion, six other Should later, five Could later. These are scope proposals, not changes to the original priority. All AC IDs point to SRS v0.1; all tests NOT_RUN.
| Original ID | Capability | Original priority | Proposed delivery | SRS owner | Epic | AC and readiness |
|---|---|---|---|---|---|---|
| FR-018 | Bắt đầu phiên học Flashcard | Must | M1 — baseline | M | 09D/K/M | AC-018-01/02; G-CORE |
| FR-019 | Lật mặt trước và mặt sau | Must | M1 — baseline | M | 09K/M | AC-019-01/02; G-CORE |
| FR-020 | Chuyển sang từ tiếp theo hoặc từ trước | Must | M1 — baseline | M | 09D/K | AC-020-01/02; G-CORE |
| FR-021 | Phát âm từ vựng trong Flashcard | Must | M1 — baseline | B+M | 09G/H | AC-021-01/02; G-MEDIA |
| FR-022 | Đánh giá mức nhớ bằng Again, Hard, Good, Easy | Must | M1 — baseline | M | 09M | AC-022-01/02; G-MEM |
| FR-023 | Lưu tiến độ sau mỗi lần đánh giá | Must | M1 — baseline | M | 09M/R | AC-023-01/02; G-MEM |
| FR-024 | Xem kết quả sau khi hoàn thành buổi học | Must | M1 — baseline | M | 09N/Q | AC-024-01/02; G-CORE |
| FR-025 | Đảo ngẫu nhiên thứ tự Flashcard | Should | M1+ — optional after core | M | 09K | AC-025-01/02; G-CORE |
| FR-026 | Tùy chỉnh nội dung hiển thị ở mỗi mặt | Should | Later — retain Should | M | 09K/M | AC-026-01/02; G-MEM |
| FR-027 | Tự động phát Flashcard | Could | Later — excluded | M | 09D/K | AC-027-01/02; G-CORE |
| FR-028 | Phát audio tiếng Trung của từng từ | Must | M1 — baseline | B+M | 09G/H | AC-028-01/02; G-MEDIA |
| FR-029 | Phát lại audio nhiều lần | Must | M1 — baseline | M | 09H | AC-029-01/02; G-MEDIA |
| FR-030 | Phát audio offline | Must | M1 — baseline | B+M | 09H/R | AC-030-01/02; G-MEDIA |
| FR-031 | Điều chỉnh tốc độ phát âm | Should | M1+ — optional after core | M | 09H | AC-031-01/02; G-MEDIA |
| FR-032 | Tự động phát âm khi mở Flashcard mới | Should | M1+ — optional after core | M | 09H | AC-032-01/02; G-MEDIA |
| FR-033 | Lựa chọn giọng nam hoặc giọng nữ nếu có | Could | Later — excluded | B+M | 09H | AC-033-01/02; G-MEDIA |
| FR-034 | Ghi âm phát âm của người học | Could | Later — excluded | M | 09G/H | AC-034-01/02; G-FUTURE |
| FR-035 | Chấm điểm phát âm của người học | Could | Later — excluded | Future | 09G/H/L | AC-035-01/02; G-FUTURE |
| FR-036 | Hiển thị hướng dẫn thứ tự nét chữ bằng animation | Must | M1 — baseline | B+M | 09F/I | AC-036-01/02; G-STROKE |
| FR-037 | Phát lại animation viết chữ | Must | M1 — baseline | M | 09I | AC-037-01/02; G-STROKE |
| FR-038 | Hiển thị số lượng nét của chữ Hán | Must | M1 — baseline | B+M | 09F/I | AC-038-01/02; G-STROKE |
| FR-039 | Luyện viết bằng ngón tay trên màn hình | Must | M1 — baseline | M | 09I | AC-039-01/02; G-STROKE |
| FR-040 | Kiểm tra thứ tự và hình dạng nét viết | Must | M1 — baseline | B+M | 09I | AC-040-01/02; G-STROKE |
| FR-041 | Hiển thị gợi ý khi người dùng viết sai | Must | M1 — baseline | M | 09I | AC-041-01/02; G-STROKE |
| FR-042 | Xóa và viết lại chữ Hán | Must | M1 — baseline | M | 09I | AC-042-01/02; G-STROKE |
| FR-043 | Luyện viết từng chữ trong từ nhiều âm tiết | Must | M1 — baseline | B+M | 09F/I | AC-043-01/02; G-STROKE |
| FR-044 | Điều chỉnh tốc độ animation | Should | M1+ — optional after core | M | 09I | AC-044-01/02; G-STROKE |
| FR-045 | Hiển thị bộ thủ bằng màu khác | Should | Later — retain Should | B+M | 09F/I | AC-045-01/02; G-STROKE |
| FR-046 | Kiểm tra viết chữ không nhìn mẫu | Should | M2 — promotion proposed | B+M | 09I/L | AC-046-01/02; G-SCOPE |
| FR-047 | Lưu thống kê số lần viết sai | Should | M1+ — optional after core | M | 09I/Q | AC-047-01/02; G-STROKE |
| FR-048 | Đề xuất luyện lại những chữ thường xuyên viết sai | Should | Later — retain Should | M | 09I/O | AC-048-01/02; G-STROKE |
| FR-049 | Kiểm tra chữ Hán → nghĩa tiếng Việt | Must | M1 — baseline | B+M | 09E/K/L | AC-049-01/02; G-QUIZ |
| FR-050 | Kiểm tra nghĩa tiếng Việt → chữ Hán | Must | M1 — baseline | B+M | 09E/K/L | AC-050-01/02; G-QUIZ |
| FR-051 | Kiểm tra chữ Hán → Pinyin | Must | M1 — baseline | B+M | 09G/K/L | AC-051-01/02; G-QUIZ |
| FR-052 | Nghe audio và chọn chữ Hán | Must | M1 — baseline | B+M | 09H/K/L | AC-052-01/02; G-QUIZ |
| FR-053 | Tạo bài kiểm tra từ các từ đã học | Must | M1 — baseline | M | 09K/L | AC-053-01/02; G-QUIZ |
| FR-054 | Chấm điểm và hiển thị đáp án | Must | M1 — baseline | M | 09K/L | AC-054-01/02; G-QUIZ |
| FR-055 | Lưu lịch sử bài kiểm tra | Must | M1 — baseline | M | 09L/Q | AC-055-01/02; G-QUIZ |
| FR-056 | Xem lại các câu trả lời sai | Must | M1 — baseline | M | 09L/O | AC-056-01/02; G-QUIZ |
| FR-057 | Kiểm tra bằng cách nhập chữ Hán | Should | Later — retain Should | B+M | 09E/K | AC-057-01/02; G-QUIZ |
| FR-058 | Kiểm tra bằng cách nhìn hình ảnh | Should | Later — retain Should | B+M | 09K | AC-058-01/02; G-QUIZ |
| FR-059 | Kiểm tra giới hạn thời gian | Could | Later — excluded | M | 09L | AC-059-01/02; G-ASSESS |
| FR-060 | Thi thử toàn bộ từ vựng theo cấp độ | Should | Later — retain Should | B+M | 09L | AC-060-01/02; G-ASSESS |
| FR-061 | Tạo lịch ôn tập cho từng từ đã học | Must | M1 — baseline | B+M | 09M | AC-061-01/02; G-MEM |
| FR-062 | Tính toán thời điểm ôn tiếp theo | Must | M1 — baseline | M | 09M | AC-062-01/02; G-MEM |
| FR-063 | Hiển thị danh sách từ đến hạn ôn hôm nay | Must | M1 — baseline | M | 09C/M | AC-063-01/02; G-MEM |
| FR-064 | Tính lịch ôn bằng FSRS theo đánh giá và trạng thái thẻ | Must | M1 — baseline | M | 09M | AC-064-01/02; G-MEM |
| FR-065 | Đưa từ bị quên trở lại hàng đợi học | Must | M1 — baseline | M | 09M | AC-065-01/02; G-MEM |
| FR-066 | Lưu lịch sử các lần ôn tập | Must | M1 — baseline | M | 09M/Q | AC-066-01/02; G-MEM |
| FR-067 | Ưu tiên những từ thường xuyên trả lời sai | Should | M1+ — optional after core | M | 09O | AC-067-01/02; G-CORE |
| FR-068 | Ôn tập riêng theo chủ đề | Should | M1+ — optional after core | M | 09C/M | AC-068-01/02; G-CORE |
| FR-069 | Sử dụng FSRS ngay trong MVP; lưu phiên bản thuật toán | Must | M1 — baseline | M | 09M | AC-069-01/02; G-MEM |
Adjacent FR: all applicable Must (001/002/006,009–013,070/071/073,087–093,099–106/109–112,113–130 as applicable) remain product obligations; use SRS §7, not a claim of complete 130-FR RTM. Seven TBD FR003–005/007/008/072/083 only after plan approval. FR095/096 recovery promotion proposed under NFR015; FR014/017 optional/minimal notebook only; no full personal decks. FR098 sync remains outside MVP. Should settings/related/backup/resource management retain priority; scope reconciliation before SRS freeze. Existing admin scope not cut because learning backend comes first.

## 4. New BR scope and constraints
Sixteen BR09 candidates preserved; existing integrity overlaps required regardless of whether extensions approved. B backend, M mobile, A Admin Web, P pipeline, E linguistic/content review, Q independent QA, TL tech lead, Ops release operator, PO owner. BAC identifiers from SRS.
| BR09 | Proposed increment | Minimum included behavior | Excluded / limit | Implementing roles | Gap |
|---|---|---|---|---|---|
| BR09-01 | M2 | One level, ordered units/lessons, observable objectives, prerequisite DAG; recommend rather than hard-lock | No entire HSK1 syllabus claim or branching curriculum editor | B/A/M | GAP-06/10 |
| BR09-02 | M2 | Independent immutable educational snapshot referencing exact catalog seal; draft, validate, publish, retire/rollback with audit | No separate service or reindex for lesson edit; no new content rights inferred | B/A/P | GAP-09/13 |
| BR09-03 | M2 + M1 integrity | Reuse stable word/revision; curated primary sense and reading for learning targets, separate when explicitly approved | No automated splitting of all meaningVi strings or comprehensive sense dictionary | B/P/E | GAP-02/06 |
| BR09-04 | M2 | Short foundation module: initials/finals, tones, lexical vs contextual reading, reviewed contrast exercises | No validated speaking score or multi-voice corpus commitment | B/M/P/E | GAP-06 |
| BR09-05 | M2 + M1 integrity | Reviewed components/confusable examples; trace vs unaided distinction; promote FR046 only if PO agrees | No invented etymology or unrestricted handwriting recognition | B/M/P/E | GAP-04 |
| BR09-06 | M2 | Small original reviewed contextual dialogues, basic grammar, pinned token spans; eligible audio where required | Large graded-reading library, video, open conversation later | B/M/P/E | GAP-06 |
| BR09-07 | M1 integrity + M2 extension | Four baseline quiz forms with deterministic generation and reviewed answers; reusable template/rubric contract | No LLM generation or generic scripting engine | B/M/E | GAP-03/06 |
| BR09-08 | M1 integrity + M2 extension | Baseline review/practice separation; candidate guided lesson modes and separate end-feedback checkpoint | No automatic quiz rating; no forced scope expansion | B/M | GAP-03 |
| BR09-09 | M2 | Configurable word goal/time budget, due-first and missed-day replan; 14-day intensive option | No ML planner, mandatory deadline or claims of mastery | M/B policy contract | GAP-01 |
| BR09-10 | M1+ optional | Minimal save reviewed sense to one local notebook, dedupe, explicit enrollment only when installed/eligible | No custom decks/imports/notes editor or automatic cross-level enrollment | M/B refs | GAP-05 |
| BR09-11 | M1 basic + M2 | Baseline learned/reviewed/history metrics with explicit unknown; M2 objective evidence and small held-out checkpoint | No numeric global mastery, adaptive placement certification, unvalidated skill claims | M/B/E | GAP-03/07 |
| BR09-12 | M1 integrity | One required recognition card per eligible word target (primary curated sense), stable card contract and approved semantic compatibility; local atomic review | No four-direction expansion; second direction only later justified; actual library/ratings pending | B/M | GAP-02/11 |
| BR09-13 | M1 safety + M2 package | Verified catalog installation and approved offline entitlement; companion learning package candidate and atomic combined activation | No silent v1 mutation or production bytea expansion | B/M/P | GAP-08/09 |
| BR09-14 | M1 safety + M1+ optional | Accessible learning controls, honest metrics, optional simple local reminder after core | No streak penalty, XP impact, leaderboard or push service | M | GAP-07 |
| BR09-15 | M1 safety + proposed recovery minimum | Owner isolation, logout, deletion scope/disclosure; recommend user-initiated protected local backup/restore before public release to satisfy NFR015 | No cloud sync or cross-owner restore; cryptographic/recovery policy before implementation | M/B identity | GAP-08/12 |
| BR09-16 | M1/M2 quality | Technical QA + linguistic review, traceable source/rights/rubric; pilot only after approval | No efficacy guarantee or invented review/qualification | Q/E/PO | GAP-10/13 |

## 5. Twenty-Epic scope and delivery matrix
These are product workstreams, not twenty backend modules. Every feature's backend part must have approved contracts and synthetic fixtures; actual mobile acceptance later. Dependencies are by milestone in §9; detailed subtasks/estimates not fixed until 09A.08.
| Epic | Workstream | Increment | MVP minimum | Excluded / deferred | Responsible roles (logical) | Trace |
|---|---|---|---|---|---|---|
| 09A | Research & Design | Design | SRS, scope, approved ADRs, SDD, trace/test plan | No production code before applicable gates | TL | PO approval / QA consult |
| 09B | Curriculum & Competency | M2; catalog prerequisite M1 | Single level edition, objective/prerequisite graph, syllabus crosswalk | No entire multi-level program, no certified coverage without evidence | B/P/E; M read; A edit | BAC01; GAP10 |
| 09C | Learning Plan | M1 due list; M2 plan | Due count and scope; optional review-first budget, configurable target/replan | Advanced optimization and server planner | M; B policy only | FR063; BAC09 |
| 09D | Lesson Content | M1 flashcard; M2 lessons | Pinned flashcard sessions; minimal ordered guided lessons and validated release | No complex lesson-builder or branching pathways | B/A content; M runtime; E | FR018–024; BAC01/02 |
| 09E | Vocabulary | M1; M2 sense/context | Pinned word/reading, reviewed target and quiz; minimal explicit sense links | Full dictionary sense rewrite or auto-split; notebook optional | B/P/E; M/A | FR049/050/061; BAC03/10 |
| 09F | Characters | M1 stroke inputs; M2 components | Existing 300-character target, ordered occurrences; reviewed components/confusables | No full etymology/character corpus | B/P/E; M/A | FR036/038/043; BAC05 |
| 09G | Pinyin & Tone | M1 quiz; M2 foundation | Correct reading/rubric, short sound/tones module | ASR or phonetic model training | B/P/E; M | FR021/028/051; BAC04 |
| 09H | Listening | M1; M2 dialogue | Offline verified audio, replay, audio-to-Hanzi; contextual listening if licensed | Multi-voice/video library | B/P/E; M | FR028–030/052; BAC04/06 |
| 09I | Handwriting | M1 TRACE; M2 proposed FR046 | DEMO, guided trace, hint/reset, repeated characters; independent writing proposed | No free-form OCR or broad proficiency score | M; B/P assets | FR036–043; FR046 proposal |
| 09J | Grammar & Sentences | M2 | Small reviewed patterns, context, sentence/response templates | Large grammar library or open-ended AI tutor | B/A/P/E; M | BAC06/07 |
| 09K | Exercise Engine | M1; M2 templates | Four baseline quiz directions, deterministic instances, valid distractors; contextual variants | No general-purpose DSL or LLM | B definition; M scoring; E | FR049–054; BAC07/08 |
| 09L | Assessment | M1 practice quiz; M2 checkpoint | Feedback/history, bounded held-out objective checkpoint | Timed exam/placement/full mock tests later | M; B/E rubrics | FR054–056; BAC11 |
| 09M | FSRS | M1 | One required eligible target per word, local scheduler/event, policy version and reference vectors | No server scheduler, training, sync or duplicate card explosion | M; B contract | FR022/023/061–069; BAC12 |
| 09N | Mastery | M1 basic; M2 evidence | Distinct learned/reviewed and history; skill evidence with unknown | No unsupported mastery threshold or certification | M; B/E policy | FR071; BAC11 |
| 09O | Adaptive Learning | M1+ optional; M2 budget | Weak-item practice if available; simple due-first workload rules | ML personalization and complexity scoring later | M | FR067; BAC09 |
| 09P | Motivation | M1 safety; M1+ optional | Accessible progress and optional local reminder; no streak coercion | Achievements/leaderboard/push monetization later | M | NFR013; BAC14 |
| 09Q | Learning Analytics | M1 | Local summary/daily history, correct/incorrect denominators; optional writing/weak stats | Remote event collection or dashboard for other learners | M | FR024/055/056/066/070/071/073 |
| 09R | Offline & Versioning | M1; M2 package | Staging and activation, compatibility, owner isolation, proposed protected local recovery; companion learning format | Production streaming/signature gates remain; no cloud sync | B/P; M install; A ops | NFR015/018–022/024/026; BAC13/15 |
| 09S | API & Integration | M1 prerequisite; M2 content | Reuse current catalog/media/identity, contracts and approved educational authoring/read/publish | No learner-state API or duplicate catalog | B; A/M consumers; P fixtures | FR122–130; BAC02/13 |
| 09T | Acceptance | M1 and M2 | Independent technical QA, rights, editorial review, device UAT, exploratory pilot only if approved | No fabricated PASS, no public distribution before gates | Q/E; TL; PO | All applicable AC/NAC/BAC |

## 6. Component responsibility and interfaces
| Concern | Backend / PostgreSQL | Mobile / SQLite | Admin Web | Pipeline / editorial |
|---|---|---|---|---|
| Stable knowledge | Existing catalog IDs/revisions, eligible media, sense targets if approved | Installed immutable copy and resolved reference | Manage drafts via API | Validate/source/curate |
| Curriculum and lesson | Approved versioned definitions, closure/DAG validation | Execute ordered lessons and recommend next item | Draft/review/publish UI after backend | Reviewed language, syllabus coverage |
| Questions | Approved templates/variants/rubrics and content validation | Seeded instance generation, scoring, hints, attempts, history | Manage approved content | Validate ambiguous forms/homophones |
| FSRS | Card identity, version and review-policy definition only | Card enrollment, state, scheduling, events, receipts; sole runtime writer | No access to personal reviews | Golden fixture preparation |
| Learning plan/mastery | Optional reusable content policy definitions, no user-specific plan | Due-first daily plan, owner evidence/projections and local statistics | No learner analytics dashboard | Pedagogical rubric review |
| Audio and writing | Pinned approved metadata, hashes, rights | Playback, Hanzi Writer integration/matcher and attempts | Asset preview/curation controls | Audio/stroke validation |
| Publication/package | Atomic seal, dependency and live distribution eligibility; build approved artifacts | Stage/verify/install activation, preserve personal state | Admin release controls | Input validation; independent verifier |
| Identity/privacy | Account and token security, delete/revoke server data per policy | SecureStore, offline lease enforcement, isolation, logout, local deletion/recovery | Admin authorization only | Never ingest personal logs |
| Monitoring | Redacted operational logs/health/metrics | Local debugging without secrets or cross-owner exposure | Operational status only | Synthetic evidence, no real private data in repo |
No learner-state POST endpoint, server-side quiz scoring, server scheduled review, direct Supabase SDK, automatic upload of attempts, sync, remote personal dashboard or duplicate truth. B handles content and authorization, not learning decisions per learner. A never directly queries PG. P never silently publishes or approves rights; it can prepare and validate input, admin release transaction applies policy. Mobile uses verified content, not latest online search result for assessment. Answer keys in installed content not tamper-proof/high-stakes exam security; no certification.

## 7. RACI — accountable decisions vs execution
Logical functions, not claim of staffed departments. PO=user; TL/design and developer roles may be same person/assistant workflow; Q independent tester(s) separate from implementing review, actual assignment/recruitment pending. E Mandarin/content reviewer and rights evidence reviewer may overlap but require appropriate competence/evidence; do not claim available. Ops deployment responsibility not assigned to an individual. R=executes, A=single accountable owner, C=consulted, I=informed, –=not involved. A/R may be same logical role. PO approves scope/release only after required reviewer evidence; cannot waive rights or security constraints without valid change.
| Deliverable | PO | TL | B Dev | M Dev | Admin Dev | P | E | Q | Ops |
|---|---|---|---|---|---|---|---|---|---|
| SRS scope/sign-off | A | R | C | C | C | C | C | C | I |
| SDD and contract design | C | A/R | R | C | C | C | C | C | C |
| Backend content model/API | I | A | R | C | C | C | C | C | I |
| Language and syllabus review | C | C | C | C | I | R | A/R | C | I |
| Rights evidence and release eligibility | I | C | R | I | C | R | A | C | C |
| Mobile session/FSRS/quiz/state | I | A | C | R | – | C | C | C | I |
| Admin authoring UI | I | A | C | C | R | C | C | C | I |
| Pipeline preparation/verification | I | A | C | I | I | R | C | C | I |
| Privacy/offline entitlement design | C | A | R | R | C | I | C | C | C |
| Device NFR & recovery engineering | I | A | C | R | – | C | I | C | C |
| Developer self-review/CI | I | A | R | R | R | R | C | I | C |
| Independent technical acceptance report | I | C | C | C | C | C | C | A/R | I |
| Educational acceptance report | I | C | C | C | C | R | A/R | C | I |
| Production readiness and runbook | C | C | R | R | R | C | C | C | A/R |
| Final go/no-go | A | R | C | C | C | C | C | C | R |
QA cannot approve its own code fixes on behalf of independent QA, and TL self-review is not independent acceptance. Reviewer unavailable → BLOCKED, no substitute fake signatures. Technical release gate remains distinct from efficacy pilot.

## 8. Proposed PO decision register — 14 gaps
All entries PENDING_PO, approved value/date/approver blank. Trace uses SRS AC-xxx shorthand for pair -01/-02; BAC and NAC preserved. D09 open details not resolved by scope-level recommendation. PO may approve selected directions, reject or amend; no automatic approval from silence. Implementation readiness separate from scope approval.
| Decision | Source gap | Recommended scope/policy | Remaining feature-specific approval / validation | Affected trace | Blocks |
|---|---|---|---|---|---|
| DEC09-01 | GAP-01 / D09-04 | M2 learning plan: preserve configurable 14-day exposure option (36/day for 504), recommend 20/day beginner preset, 10/20/36 presets, review first within time budget; no automatic new items when overloaded. User may replan; no lost history. | PO approves default and scope; 09C decides time estimates, day boundary, new vs learned and override. Existing 14-day preference not changed until approval. | FR003–005/007/008/072/083; BR09-09; AC-063; BAC-09 | 09C |
| DEC09-02 | GAP-02 / D09-02 | M1 one required recognition card per eligible word, tied to one explicitly reviewed primary sense/reading and semantic version. Ambiguous target blocks eligibility with coverage report; never conflate different senses or drop silently. M2 may add justified sense-specific definitions; no default second scheduled card. | PO approves granularity; editorial review and 09M workload/compatibility decision before card creation. Report distinct eligible words, cards, unresolved targets separately. | FR061/069; BR09-03/12; AC-061; BAC-03/12 | 09E/M |
| DEC09-03 | GAP-03 / D09-06 | Retain four practice quiz types and immediate feedback; recommend M2 small held-out checkpoint with no hints and feedback after completion; never auto-rate FSRS. | Define independent variant pool, accepted answer, denominators, score/abort policy and disjointness tests in 09K/L. | FR049–056; BR09-07/08/11; BAC-07/08/11 | 09K/L |
| DEC09-04 | GAP-04 / D09-06 | Recommend promoting FR046 (independent writing) into M2 only; keep original Should until approved. TRACE remains M1; if promotion rejected, independent-writing capability not assessed. | Approve promotion and matcher tolerances, assisted vs unaided rubric; independent trace does not equal full handwriting skill. | FR046; BR09-05/11; AC-046; BAC-05 | 09I/N |
| DEC09-05 | GAP-05 | Recommend optional M1+ single notebook bookmark for eligible sense, dedupe, explicitly enroll; no custom decks/notes/imports or automatic review enrollment. Preserve FR014 Should and FR017 Could unless explicitly changed. | PO chooses optional scope; no dependency of core learning on notebook. Define local ownership and uninstalled target handling. | FR014/017; BR09-10; BAC-10 | 09E/R |
| DEC09-06 | GAP-06 / D09-02/08 | Approve proposed M2 narrow guided slice: one level, short foundation + greeting/introduction and daily-life lessons, small reviewed grammar/context examples. Illustrative pilot scope 3 units × 3 lessons, not 504-word full curriculum or final acceptance quota; expand only after reviewed pilot. | PO approves added authoring/learning scope; 09B/D/G/J defines exact content count, objectives and coverage; do not advertise course completeness from pilot. | BR09-01/03/04/06/07/08; BAC-01/03/04/06/07/08 | 09B/D/G/J |
| DEC09-07 | GAP-07 / D09-06 | M1 show distinct exposed/learned/reviewed counts with approved definitions and quiz history; M2 per-objective evidence (unknown, assisted, independent, delayed where measured). No arbitrary percentage threshold or hard prerequisite lock. | PO approves evidence-first UX; 09L/N defines exact learned/retained thresholds, rubric and transfer/delay protocol; if unknown label explicitly. | FR071/070/073; BR09-11/14; BAC-11/14 | 09L/N |
| DEC09-08 | GAP-08 / D09-07 | Recommend initial 7-day maximum offline entitlement from last successful online authorization, bounded by stricter distribution expiry, no extra grace, no renewal by device clock. Initial login/download online; logout immediately locks owner state, account switch isolates; expired/uncertain time blocks protected learning and prompts reconnect while public lookup remains eligible. No claim of instant offline revocation. | Security threat model and PO approval required: signed owner/device-bound local entitlement candidate, SecureStore, rollback/reboot behavior, offline first launch, deletion/reauth and rights constraints. Rooted/tampered device or copied bytes cannot be guaranteed revocable; do not implement arbitrary crypto or policy before review. | FR117–121; NFR004/023/024/026; BR09-13/15; BAC-13/15 | 09A.07/R |
| DEC09-09 | GAP-09 / D09-03/09 | Recommend independently versioned companion learning package with exact catalog release/digest dependency and min-app/schema compatibility; preserve v1. M1 uses catalog package as approved. Stage/verify/activate closure atomically; fail retains old eligible version. Existing 32 MiB cap applies to local/test delivery; propose same conservative total expanded budget across installed dependency set until device measurements justify adjustment. Future 500 MiB expanded is design ceiling only. | PO approves format direction, not schema; 09R chooses per-artifact and closure/staging limits, signatures, negotiated compatibility, production storage/retention. No bypass via splitting. Additional total budget is proposal, not existing policy. | FR103–106/111; NFR014/018–022; BR09-02/13; BAC-02/13 | 09A.07/R |
| DEC09-10 | GAP-10 / D09-01 | Treat 504 words/300 Han/828 occurrences as project inventory. Verify official syllabus edition and coverage crosswalk before labeling; report coverage and missing/extra items by source. All text/media need independent distribution rights. | PO/content reviewer selects syllabus and licensed sources; no official HSK coverage claim, no public real data until cleared. | NFR006/007/016/027; BR09-01/16; BAC-01/16 | 09B/T |
| DEC09-11 | GAP-11 / D09-05/10 | Use maintained TS FSRS library candidate on device; pin version and parameter set after spike. Desired retention 0.90 simulation candidate; four explicit ratings; Again for failed recall, Hard not substitute for failed recall; no quiz auto-rating. Atomic event+receipt, version fence, explicit clock anomaly handling. | 09M compares library, license, golden vectors, same-day steps, rating eligibility, due ordering, timezone, clock rollback, upgrade and workload. No hard-coded production parameters yet. | FR022/023/061–069; NFR005; BR09-12; BAC-12 | 09M |
| DEC09-12 | GAP-12 / D09-07/09 | Recommend protected user-initiated local export/restore as public MVP recovery minimum (NFR015), retaining original FR095/096 Should until explicit promotion. No server progress backup/sync. Owner-bound restore, integrity/schema checks, atomic transaction, explicit replacement confirmation; delete local learning data only on approved owner request, logout is lock not deletion. | Approve priority and recovery UX, portability/key recovery, encryption/integrity and retention; threat model before backup format. If recovery deferred, NFR015 release exception needs explicit change, not silent PASS. Explain device-loss limitation. | FR095/096/098/121; NFR015/024/026; BR09-15; BAC-15 | 09A.06/07/R |
| DEC09-13 | GAP-13 / D09-08 | Extend current admin authoring only for approved M2 definitions; local/test backend admin API + validated import first, Admin Web screens later. Reuse existing RBAC/audit; content reviewer and rights operator logical duties. Require review evidence before publication; no new roles or maker-checker workflow without approval. | PO agrees authoring scope and reviewer availability; TL specifies review/approval and permissions; no license assumed from catalog grant. | FR122–130; NFR025; BR09-02/16; BAC-02/16 | 09D/S/T |
| DEC09-14 | GAP-14 | Keep Java21/Spring Boot/JDBC/PostgreSQL and current catalog/media/identity routes; reconcile screen mapping with actual implementation and package eligibility. No duplicate dictionary or legacy API rewrite. | Existing architecture remains binding; SDD documents exact versions, contracts, variance and compatibility; no new personal state endpoints. | NFR009/012/021; BR09-02/13 | 09A.07/S |
Record per decision: ID, proposal revision, actual approved value, approver, date, affected IDs, rationale, test obligations, superseded version. On approval create change record and revise SRS; do not relabel v0.1 as approved by this commit.

## 9. Delivery sequence and gates
| Gate | Work and prerequisite | Evidence before exit |
|---|---|---|
| D0 Scope | 09A.06 PO decisions, original priorities preserved | signed scope/change record, remaining policies explicitly blocked |
| D1 Design | 09A.07 SDD, contract/schema candidate, threat model, dependency and test strategy; 09A.08 backlog/AC/DoD | design review; relevant G-CORE/G-MEDIA/G-STROKE/G-QUIZ/G-MEM/G-ASSESS/G-SCOPE gates; no unapproved migration |
| B1 Content foundation | Prior 08/08B integration gate for dependent implementation/merge; stable catalog/identity/media contracts; synthetic fixture | exact head project CI and approved QA, pinned identity and rights tests; no personal state endpoints |
| B2 Learning definitions | Approved M1 card/rubric contracts; M2 if approved curriculum/sense/context/template definitions and independent release | referential/graph/ambiguity/rights/compatibility tests, sample reviewed content; no whole syllabus claim |
| B3 Distribution | B1/B2; negotiated package and dependency closure, authorized delivery local/test | deterministic package, independent verifier, stale/revocation/rollback tests and budget; backend acceptance only |
| B4 Backend final | BE10/11 security/performance/ops and independent QA | applicable backend AC/NAC/BAC evidence, API freeze; no production assumption |
| M1 Runtime | approved contracts and Mobile technical spike; account partition, install, session, flashcard/review/quiz/trace, history | crash/concurrency/event vectors, airplane-mode, actual Android+iOS, baseline core FR and NFR |
| M2 Guided | approved M2 scope and B2/B3 contracts; use minimal lesson slice | reviewed content, independent checkpoint, plan/evidence behavior; no automatic mastery |
| Admin | backend contracts frozen; UI in separate implementation phase | authorized draft/validate/publish workflows, error/permissions; baseline admin obligations retained |
| Release | all approved MVP increments and cross-cutting Must/NFR, production identity/media/signature/storage, license and actual dataset, independent QA/UAT | explicit PO go/no-go, no hidden exception or disabled flag as proof of readiness |
M1 mobile and Admin can proceed in parallel once backend contract freeze and resources permit; M2 mobile depends on M1 and approved content, not on full story corpus. No schedule estimate or promise of automatic deployment. Development merge with flags off requires agreed merge gate, not public launch.

## 10. NFR responsibility and acceptance evidence
All original 27 NFR retained; no new pass status. SRS NAC contracts are authoritative proposal, not simplified replacement. Implementing roles listed; TL coordinates, Q verifies technical and E verifies linguistic/rights aspects. Ops release readiness when applicable. 
| NFR | Baseline target | Implementing roles | Evidence reference |
|---|---|---|---|
| NFR-001 | startup <3s on reference device | M | NAC-001 |
| NFR-002 | flashcard transition <200ms | M | NAC-002 |
| NFR-003 | local audio start <500ms | M | NAC-003 |
| NFR-004 | offline core after valid login/package | M+B | NAC-004 |
| NFR-005 | no loss of saved progress on shutdown | M | NAC-005 |
| NFR-006 | unique vocab identity | B+P+M | NAC-006 |
| NFR-007 | audio matches Hanzi/Pinyin | P+E+B+M | NAC-007 |
| NFR-008 | at least 10,000 words | B+M | NAC-008 |
| NFR-009 | separated business modules | TL+B+M | NAC-009 |
| NFR-010 | one-hand usability | M | NAC-010 |
| NFR-011 | Android/iOS Expo compatibility | M | NAC-011 |
| NFR-012 | local per-account progress, no MVP sync | M+B | NAC-012 |
| NFR-013 | font size and contrast | M | NAC-013 |
| NFR-014 | HSK1 resources target under 100 MB excluding runtime | M+B+P | NAC-014 |
| NFR-015 | backup and restore mechanism | M | NAC-015 |
| NFR-016 | licenses before distribution | E+P+B | NAC-016 |
| NFR-017 | HTTPS, secrets server, admin auth, public rights | B+M+Ops | NAC-017 |
| NFR-018 | immutable package, checksum/schema/size/safe paths | B+P+M | NAC-018 |
| NFR-019 | failure retains old version/progress | B+M | NAC-019 |
| NFR-020 | health/logging/no secrets/PG backup/restore | Ops+B | NAC-020 |
| NFR-021 | versioned API, schema/min_app_version, reject unsupported | B+M | NAC-021 |
| NFR-022 | files directly from object storage, limits/pool | Ops+B | NAC-022 |
| NFR-023 | credential/token security/expiry/revocation/rate limits | B+M | NAC-023 |
| NFR-024 | cross-account isolation UI/repo/backup | M+B | NAC-024 |
| NFR-025 | audited admin actor/action/time/object, no secrets | B+A | NAC-025 |
| NFR-026 | account/data deletion, local-only recovery disclosure | B+M | NAC-026 |
| NFR-027 | Android/iOS and store/rights release checks | M+Ops+E | NAC-027 |
Performance: named Android/iOS release builds, Samsung A05 candidate reference, iOS hardware TBD; agreed protocol before judging <3s start, <200ms transition, <500ms audio, 10k scale and <100MB installed HSK1 resources. Keep prior search NFR independent. 32 MiB local/test cap unchanged; expanded/staging/installed sizes separately measured; 500 MiB production design only. No unreviewed rights or HSK claims.

## 11. Cost, risk and change control
No infrastructure procurement authorized. Reuse existing stack and media pipeline, minimal curated data (no AI API), no extra Redis/ES cluster. Production object storage, bandwidth, devices, editorial and QA costs unknown; measure rather than assume zero. Main risks: ambiguity/homophones (reviewed rubrics); semantic card drift (explicit compatibility); excessive workload (one required card and simulation); licensing (block release); low memory and update failure (bounded staging/atomic install); local data loss/privacy (approved recovery and isolation); security expiry (threat model); scope growth (M1 first, M2 narrow, later review). Defer full grammar/library, AI/OCR, cloud sync, social, advanced adaptive, mock exam and multi-level content. No baseline Must removed; if conflict, formal change request with requirement impact and explicit approval. Independent QA per feature group and self-review per task retained.

## 12. Self-review and sign-off readiness
52 original FR, 104 AC references by pairs, 27 NFR, 16 candidate BR, 20 Epic groups, 14 decision proposals and 15 RACI deliverables. M1 baseline 33 Must; 14 Should remain 7 optional + 1 proposed promotion + 6 later; 5 Could later. All source priority labels preserved. No source code, migration, feature flag, CI rerun, paid hosting, real data upload or develop merge. Document only; no approved values or tested outcomes claimed. Need PO decision set and role/reviewer availability; SDD may explore options, dependent code blocked until respective policy approved. 09A.07 follows with physical ERD/contract design and risk analysis; 09A.08 with detailed backlog and test plan. Scope review candidate, not MVP complete.
