# 09A.04 — Business Requirements Analysis
Date: 2026-12-06 | Status: ANALYSIS COMPLETE — BASELINE RECOVERED — CHANGE CONTROL / PO REVIEW REQUIRED
Design branch docs/task09-pedagogical-foundation; predecessor 9e6fec90048884adcb764ce014f6fc6feb954bf6. Documentation only.

## 1. Source register and authority
- S1: Hanzi_Master_System_Design_v0.3.docx (27/11/2026, recovered from user's library, all 21 pages/664 parsed lines inspected). pp. 5–11 FR, pp. 12–13 NFR, p.14 FSRS, pp.19–21 gates/open decisions. 130 FR / 27 NFR; 81 Must, 34 Should, 8 Could, 7 TBD overall. This is original requirements baseline, not finalized physical schema. Do not commit the original private document to public repo without permission.
- S2: SCREEN_API_MAPPING.md v0.1 (27/11/2026), retrieved from library, inspected section 1 and M01–M25. Screen/API mapping is draft, not final endpoint or priority authority. M10, M11–M18 and M19–M25 are relevant. Where current implementation differs (catalog ranking, package routes, JDBC), current approved implementation/ADR wins; record variance rather than replay old API draft.
- S3: TASK_09A_01_PEDAGOGICAL_FOUNDATION.md PED-01–12; S4: TASK_09A_02_COMPETITOR_RESEARCH.md CR-01–14; S5: TASK_09A_03_LEARNING_DOMAIN_MODEL.md INV-01–26 and D09-01–10. All three are research/design candidates, not signed requirements.
- S6: BACKEND_FIRST.md, ARCHITECTURE DECISIONS, current catalog/identity/media/offline release contracts; PO decisions Task 08B (32 MiB local/test, 500 MiB future expanded ceiling, all-or-nothing media, disabled merge only after gate). Latest project decisions supersede older proposed stack JPA (actual JDBC) and public package download proposal (current protected local/test route).
- Source precedence: explicit approved PO decisions > approved implementation/ADR with change record > original baseline requirements > draft UI/API/DB mapping > research proposals. Do not erase earlier FR IDs or mark Must as done merely by designing. A later conversation preference for configurable 14-day exposure target does not settle OPEN-02 (start/date/budget/backlog/completion). Full baseline analysis scoped to FR-018–069 + explicit adjacent dependencies; not claiming complete RTM for all 130.

## 2. Business problem, actors and scope
Goal: turn available catalog content into a reliable learning experience which measures knowledge independently of activity completion, retains progress offline, and supports learning through a safe content release. Learner is authenticated, Guest can look up/play public audio/watch stroke demo but cannot create learning state; Admin manages content and is not automatically Learner or entitled to inspect personal learning records. Content Reviewer/rights operator are logical responsibilities, not newly authorized roles; initially use approved admin permission and audit, maker-checker separation requires PO decision. Mobile personal data SQLite owner-scoped; Backend authoritative for curated content, media, publication and account only; Python pipeline prepares and validates licensed assets. No server progress sync or mandatory online lesson calls. Android+iOS and Admin Web in product MVP, backend-first development sequence unchanged. No AI speech score, social/leaderboard or real HSK2 commitment.

Outcomes: eligible downloaded content supports offline core; each review applied once; measurable independent recall/skill evidence; manageable study workload; consistent catalog revision, lesson and assessment. Pilot educational effectiveness remains unproven.

## 3. Baseline RTM — exact 52 FR from S1 pp.6–8
Must=33, Should=14, Could=5. Priority is original v0.3, not sprint priority. B=Backend curated content/eligibility/contract only; M=Mobile/local runtime; B+M=both, never server learner state; Future=deferred. M screen references from S2; missing mapping stated rather than invented. Acceptance and Epic allocation are proposals, no tests run; ALL rows status ANALYZED_NOT_IMPLEMENTED for learning workflow, even if underlying catalog/media components exist. FR titles preserved in Vietnamese.
### Flashcard
| FR | Priority v0.3 | Original requirement | Screen (draft) | Epic | Owner | Proposed acceptance / business rule | INV trace |
|---|---|---|---|---|---|---|---|
| FR-018 | Must | Bắt đầu phiên học Flashcard | M11/M12 | 09D/K/M | M | Learner + installed eligible scope; persist pinned session, no eligible item explains why | INV-04/20/21 |
| FR-019 | Must | Lật mặt trước và mặt sau | M12 | 09K/M | M | Reveal persisted before rating; flip repeatedly does not mutate schedule; distinguish self-rated recall vs scored answer | INV-09/10 |
| FR-020 | Must | Chuyển sang từ tiếp theo hoặc từ trước | M12 | 09D/K | M | Cursor persists; already rated item read-only; returning never duplicates review | INV-11/21 |
| FR-021 | Must | Phát âm từ vựng trong Flashcard | M12 | 09G/H | B+M | Resolve pinned approved default audio; replay does not rate; missing asset explicit | INV-17/24 |
| FR-022 | Must | Đánh giá mức nhớ bằng Again, Hard, Good, Easy | M12 | 09M | M | Valid rating only in review opportunity; exact semantics and policy approval before implementation | INV-09/10/12 |
| FR-023 | Must | Lưu tiến độ sau mỗi lần đánh giá | M12 | 09M/R | M | Review event, state and receipt atomic; crash/double tap cannot duplicate | INV-11/12 |
| FR-024 | Must | Xem kết quả sau khi hoàn thành buổi học | M13 | 09N/Q | M | Read-only summary, distinct words vs review counts; no extra rating | INV-10/16 |
| FR-025 | Should | Đảo ngẫu nhiên thứ tự Flashcard | M12 | 09K | M | Seed/order persisted; never shuffle away due/learning policy; resume exact sequence | INV-21 |
| FR-026 | Should | Tùy chỉnh nội dung hiển thị ở mỗi mặt | M12 | 09K/M | M | Display preference must not change assessed cue or semantic identity silently | INV-19 |
| FR-027 | Could | Tự động phát Flashcard | Chưa có mapping core | 09D/K | M | Later; presentation only, no automatic completion or rating | INV-10 |

### Pronunciation
| FR | Priority v0.3 | Original requirement | Screen (draft) | Epic | Owner | Proposed acceptance / business rule | INV trace |
|---|---|---|---|---|---|---|---|
| FR-028 | Must | Phát audio tiếng Trung của từng từ | M07/M09/M12 | 09G/H | B+M | Exact word revision and approved audio, not unrelated reading | INV-05/17/24 |
| FR-029 | Must | Phát lại audio nhiều lần | M07/M12 | 09H | M | Replay allowed in learning; assessment replay policy pinned; no extra review | INV-10/24 |
| FR-030 | Must | Phát audio offline | M12 | 09H/R | B+M | Authorized downloaded audio plays without network; corrupt/missing file reported | INV-17/18/24 |
| FR-031 | Should | Điều chỉnh tốc độ phát âm | M12 | 09H | M | Slow mode labeled; playback respects objective and does not invent pronunciation | INV-24 |
| FR-032 | Should | Tự động phát âm khi mở Flashcard mới | M12 | 09H | M | Opt-in setting; no autoplay during a prompt if it reveals assessed answer | INV-09 |
| FR-033 | Could | Lựa chọn giọng nam hoặc giọng nữ nếu có | Chưa có mapping core | 09H | B+M | Later; only licensed, verified voice metadata; absence not fabricated | INV-17 |
| FR-034 | Could | Ghi âm phát âm của người học | Chưa có mapping core | 09G/H | M | Later; explicit microphone consent and retention policy; self-recording not mastery | INV-24 |
| FR-035 | Could | Chấm điểm phát âm của người học | Ngoài MVP | 09G/H/L | Future | No score until validated speech-assessment approach; no paid ASR commitment | INV-24 |

### Writing
| FR | Priority v0.3 | Original requirement | Screen (draft) | Epic | Owner | Proposed acceptance / business rule | INV trace |
|---|---|---|---|---|---|---|---|
| FR-036 | Must | Hiển thị hướng dẫn thứ tự nét chữ bằng animation | M09/M10 | 09F/I | B+M | Guest demo permitted; exact approved stroke JSON and revision | INV-04/17 |
| FR-037 | Must | Phát lại animation viết chữ | M10 | 09I | M | Replay resets demonstration cursor only, no learning evidence | INV-08 |
| FR-038 | Must | Hiển thị số lượng nét của chữ Hán | M09/M10 | 09F/I | B+M | Use reviewed metadata matching stroke asset; missing data explicit | INV-17 |
| FR-039 | Must | Luyện viết bằng ngón tay trên màn hình | M10 | 09I | M | Learner TRACE with eligible stroke content; guest only demo | INV-08/20 |
| FR-040 | Must | Kiểm tra thứ tự và hình dạng nét viết | M10 | 09I | B+M | Approved matcher and tolerances, per-stroke feedback; not full linguistic scoring | INV-08 |
| FR-041 | Must | Hiển thị gợi ý khi người dùng viết sai | M10 | 09I | M | Record assistance before next attempt; no unaided credit | INV-08/09 |
| FR-042 | Must | Xóa và viết lại chữ Hán | M10 | 09I | M | Clear canvas, preserve mistake history as policy; restart does not create mastery | INV-08/09 |
| FR-043 | Must | Luyện viết từng chữ trong từ nhiều âm tiết | M10 | 09F/I | B+M | Ordered pinned character occurrences (including repeats), not dedup character list | INV-04/06 |
| FR-044 | Should | Điều chỉnh tốc độ animation | M10 | 09I | M | Accessible speed/reduce-motion; no effect on score | INV-08 |
| FR-045 | Should | Hiển thị bộ thủ bằng màu khác | M10 | 09F/I | B+M | Verified radical data, no inferred decomposition or color-only accessibility | INV-05 |
| FR-046 | Should | Kiểm tra viết chữ không nhìn mẫu | M10 | 09I/L | B+M | No template reveal; independent writing evidence; proposed promotion requires PO | INV-08/09 |
| FR-047 | Should | Lưu thống kê số lần viết sai | M10/M19 | 09I/Q | M | Count attempts/errors by character occurrence and policy, not overwrite on restart | INV-08/16 |
| FR-048 | Should | Đề xuất luyện lại những chữ thường xuyên viết sai | M10 | 09I/O | M | Derived from error events; no auto FSRS rating | INV-10/16 |

### Quiz & Assessment
| FR | Priority v0.3 | Original requirement | Screen (draft) | Epic | Owner | Proposed acceptance / business rule | INV trace |
|---|---|---|---|---|---|---|---|
| FR-049 | Must | Kiểm tra chữ Hán → nghĩa tiếng Việt | M15/M16 | 09E/K/L | B+M | Objective-specific accepted meaning; unique valid distractors, no ambiguous polysemy | INV-05/07 |
| FR-050 | Must | Kiểm tra nghĩa tiếng Việt → chữ Hán | M15/M16 | 09E/K/L | B+M | Context resolves multiple accepted translations; choice vs typed production distinguished | INV-05/07 |
| FR-051 | Must | Kiểm tra chữ Hán → Pinyin | M15/M16 | 09G/K/L | B+M | Rubric pins reading context and tone representation, not search normalizer | INV-05/07 |
| FR-052 | Must | Nghe audio và chọn chữ Hán | M15/M16 | 09H/K/L | B+M | Eligible audio, no leaked transcript; homophone ambiguity resolved or excluded | INV-07/24 |
| FR-053 | Must | Tạo bài kiểm tra từ các từ đã học | M15 | 09K/L | M | Use per-owner learned set and selected scope; insufficient pool yields explicit alternative | INV-07/20/21 |
| FR-054 | Must | Chấm điểm và hiển thị đáp án | M16/M17 | 09K/L | M | Pinned rubric and denominator; normal quiz immediate feedback; assessment end feedback proposal | INV-09/22 |
| FR-055 | Must | Lưu lịch sử bài kiểm tra | M16–M18 | 09L/Q | M | Persist attempt, answers, score version and status; no silent FSRS mutation | INV-10/20 |
| FR-056 | Must | Xem lại các câu trả lời sai | M17/M18 | 09L/O | M | Read exact historical prompt/rubric; retired content handled under rights policy | INV-04/20 |
| FR-057 | Should | Kiểm tra bằng cách nhập chữ Hán | M16 | 09E/K | B+M | NFC and explicit rubric; no arbitrary fuzzy acceptance | INV-05/07 |
| FR-058 | Should | Kiểm tra bằng cách nhìn hình ảnh | M16 | 09K | B+M | Image approved and unambiguous; missing image means unavailable | INV-17/24 |
| FR-059 | Could | Kiểm tra giới hạn thời gian | M16 | 09L | M | Later; monotonic elapsed time and accessibility policy; no fake result on pause | INV-13 |
| FR-060 | Should | Thi thử toàn bộ từ vựng theo cấp độ | M15 | 09L | B+M | Level scope coverage, not official exam certification; no protected mock corpus | INV-22/25 |

### FSRS
| FR | Priority v0.3 | Original requirement | Screen (draft) | Epic | Owner | Proposed acceptance / business rule | INV trace |
|---|---|---|---|---|---|---|---|
| FR-061 | Must | Tạo lịch ôn tập cho từng từ đã học | M12/M14 | 09M | B+M | One word-level recognition card proposed in baseline; semantic objective extension pending approval | INV-01/19 |
| FR-062 | Must | Tính toán thời điểm ôn tiếp theo | M12/M14 | 09M | M | Pinned library, valid rating/time, deterministic reference vectors | INV-11/13 |
| FR-063 | Must | Hiển thị danh sách từ đến hạn ôn hôm nay | M01/M14 | 09C/M | M | Due boundary and local date policy explicit; blocked items reported, no loss | INV-14/17/20 |
| FR-064 | Must | Tính lịch ôn bằng FSRS theo đánh giá và trạng thái thẻ | M12/M14 | 09M | M | FSRS version and parameters approved; atomic update per opportunity | INV-11/12/13 |
| FR-065 | Must | Đưa từ bị quên trở lại hàng đợi học | M12/M14 | 09M | M | Again triggers approved relearning policy; no duplicate queue entry | INV-11/12 |
| FR-066 | Must | Lưu lịch sử các lần ôn tập | M12/M13/M14 | 09M/Q | M | Immutable normal-operation log with rating, time, algorithm and card semantic version | INV-11/19/20 |
| FR-067 | Should | Ưu tiên những từ thường xuyên trả lời sai | M14 | 09O | M | Explainable targeted queue; no automatic fake reviews, preserve due rules | INV-10/16 |
| FR-068 | Should | Ôn tập riêng theo chủ đề | M14 | 09C/M | M | Filter pinned topic scope; one card state per owner+card version across topics | INV-01/20 |
| FR-069 | Must | Sử dụng FSRS ngay trong MVP; lưu phiên bản thuật toán | M12/M14 | 09M | M | Version pin, reference vectors and migration policy; no fixed 1–3–7–14 scheduler | INV-11/19 |

## 4. Dependencies outside FR-018–069 (retain original priority)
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

## 5. Use cases and alternate flows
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

## 6. New business requirements derived from PED/CR/INV (change requests, not FR-131+ yet)
| ID | Candidate requirement | Research trace | Proposed scope / owner | Verification proposal |
|---|---|---|---|---|
| BR09-01 | Versioned curriculum, units, lessons and observable objectives; DAG prerequisites, independent checks | PED01/12; CR01/12; INV01–04/25 | Proposed core B content/M runtime | reject cycle, missing objective/ref; official syllabus label only verified |
| BR09-02 | Separate immutable learning release and catalog dependencies; review, publication and audit | PED12; CR01/11/12; INV04/17–19 | Proposed core B | changed lesson never mutates sealed catalog; stale/revoked dependencies block |
| BR09-03 | Stable curated lexical sense and contextual reading, not raw Hanzi as key | PED03/04/12; CR03/05; INV01/05/19 | Proposed core B | polysemy, pronunciation and semantic updates explicit; no automatic gloss split |
| BR09-04 | Structured Pinyin/tones foundation including lexical/surface tone and confusable sound | PED04; CR05; INV05/24 | Proposed core B+M | reviewed contrast with valid accepted answers; no fabricated audio/score |
| BR09-05 | Verified character components/confusable groups and distinguish trace vs independent writing | PED05; CR06; INV06/08 | Proposed core content + optional advanced writing (FR046 Should) | trace not independent evidence; verify source components |
| BR09-06 | Authored graded dialogue/passage, grammar and token links | PED01/04/12; CR08; INV05/06/24 | Proposed minimal context core, broader reading later B+M | NFC codepoint span correctness, pinned senses, review language/media |
| BR09-07 | Deterministic templates, approved variants/rubrics and explicit error categories | PED02/08/10; CR09; INV07/09/21 | Proposed core B+M | seed reproducible; duplicate/correct distractor rejected; no LLM |
| BR09-08 | Distinct teaching, guided/free practice, scheduled review and assessment; track assistance | PED02/06/10; CR04; INV08–12/22 | Core safety for existing FR + expanded modes proposal B+M | non-review zero scheduling updates; replay cannot gain independent credit |
| BR09-09 | Configurable time-budget plan, review-first, missed-day replan | PED07; CR02; INV14 | TBD until OPEN-02 PO, M | due workload pauses new, replan history retained |
| BR09-10 | Sense-specific local notebook and explicit card enrollment | PED12; CR07; INV15/20 | Later baseline FR014 Should,017 Could; MVP promotion request M | repeat save idempotent, enrollment separate |
| BR09-11 | Objective-specific evidence, independent checkpoint/transfer and delayed retention, transparent unknown | PED03/08–10; CR10; INV08/09/16/22 | FR071 Must basic distinction; rich assessment/mastery extension candidate B+M | no FSRS/XP=mastery; held-out first attempt and policy version |
| BR09-12 | Card semantic identity/version, compatible state migration, receipt and scheduler fencing | PED06/12; CR03/14; INV11–13/19 | Core integrity + granularity extension decision B+M | exactly once; stale state conflicts, incompatible state not copied |
| BR09-13 | Verified learning content install, dependency closure, core offline, rights & account policy | PED11/12; CR11/12; INV17–20 | Core safety FR118/103–106/111; new learning format candidate B+M | atomic failure rollback, access expiry policy and no online dependency |
| BR09-14 | Accessible prompts and optional reminders/goals without punitive constraints | PED07/11; CR13; INV23/24 | Accessibility baseline NFR013; reminders Should; achievement Could M | support larger text, contrast, replay policy; no XP effect |
| BR09-15 | Owner-isolated local history, deletion and explicit export/restore policy | PED12; CR14; INV20/26 | Isolation/deletion Must; backup Should; M + identity B | wrong owner backup rejected; no progress upload; atomic restore |
| BR09-16 | Content and pedagogical QA, review provenance and pilot before efficacy claims | PED01–12; CR01–14; INV03/07/22/25 | Proposed acceptance process across 09T | technical checks and linguistic reviewer distinct; exploratory pilot not certification |
This grouping covers PED-01–12, CR-01–14 and references INV-01–26 across RTM/use cases/BR. No new approved FR ID allocated. Validate full SRS trace in 09A.05; any promotion/change needs PO record.

## 7. Decision tables (business rule proposals)
### BR-A — authorize learning action
| Account/session | Eligible content | Action | Outcome |
|---|---|---|---|
| Guest | Public | lookup/audio/demo | Allow, zero personal state |
| Guest | Any | flashcard/trace/quiz/review | Require authentication |
| Learner online valid | installed eligible | core learning | Allow local |
| Learner offline valid per approved policy | installed eligible | core learning | Allow local; cannot know server revocation in real time |
| Learner expired/unknown offline permission | any | core learning | Block/prompt re-auth; preserve progress; policy not finalized |
| Learner valid | missing/corrupt/restricted | learning needing asset | Unavailable; no score or rating |
| Admin without learner entitlement | eligible | personal learning or other account state | Deny unless authorized as Learner for own state |
Current 08B package download authenticated USER/ADMIN; original guest-download proposal conditional on license, do not widen it.

### BR-B — attempt, review and evidence
| Mode / event | FSRS mutation | evidence |
|---|---|---|
| Introduction or flip preview | none | exposure |
| Guided practice/hint/revealed answer | none | assisted practice |
| Free practice independent answer | none in MVP | practice result tagged |
| Scheduled recall + eligible rating | exactly one | review evidence with rating/assistance provenance |
| Same review ID & identical payload | return receipt, none additional | no duplicate |
| Same ID changed payload / stale opportunity | conflict | no new accepted evidence |
| Standard practice quiz (M16) | none | answer correctness, immediate feedback |
| Independent checkpoint (extension) | none | first attempt, held-out, feedback after end |
| Unvalidated speaking self-practice | none | unscored |
Do not equate self-rated flashcard answer flip with objective correctness; distinguish reveal-before-recall (assisted) from recall-then-reveal (valid self-rating under policy). Exact mapping Again/Hard/Good/Easy and skipped/hinted reviews in OPEN-03. No automatic quiz rating in baseline unless approved.

### BR-C — publication and updates
| Condition | New download | Existing session/history |
|---|---|---|
| Sealed active content, approved rights, verified dependency | eligible | session pins generation |
| Draft/unreviewed/invalid/missing dependency | deny | no substitution |
| Any included asset not offline-cleared | deny all package | follow offline authorization policy; cannot remotely recall downloaded bytes |
| Compatible editorial correction approved | new release/package | preserve semantic card and history |
| Incompatible meaning/cue/rubric | new semantic version | retain old history, no silent copy |
| Failed verification/install | no activation | preserve previous eligible generation and personal state |
32 MiB local/test compressed+expanded includes manifest; future 500 MiB design ceiling not runtime. v1 strict schema unchanged; v2 or companion package decision deferred. Atomic install, signed production manifest and retention separate gates.

## 8. NFR trace (all 27 identified; proposed verification, no measured new results)
| NFR | Original baseline target/requirement | Task 09 implication / owner |
|---|---|---|
| 001 | startup <3s on reference device | Mobile cold launch timing protocol, Samsung A05 candidate; iOS device TBD |
| 002 | flashcard transition <200ms | Mobile local transition timing with real data; distinguish backend search P95 |
| 003 | local audio start <500ms | Mobile offline playback benchmark |
| 004 | offline core after valid login/package | M airplane-mode introduction/review/quiz/trace; auth policy gate |
| 005 | no loss of saved progress on shutdown | SQLite crash/restart and atomic review test |
| 006 | unique vocab identity | reuse catalog stable IDs; duplicate notebook/card/refs rejected |
| 007 | audio matches Hanzi/Pinyin | B reviewer + media QA, contextual reading validated |
| 008 | at least 10,000 words | B/M synthetic packages, realistic card counts, device memory/time; no assumed 50K learning performance |
| 009 | separated business modules | domain boundaries, ArchUnit/module tests |
| 010 | one-hand usability | mobile task completion UX test |
| 011 | Android/iOS Expo compatibility | native builds and device tests |
| 012 | local per-account progress, no MVP sync | network audit verifies no learner-state uploads |
| 013 | font size and contrast | accessibility and writing/quiz controls; independent scoring not misrepresented |
| 014 | HSK1 resources target under 100 MB excluding runtime | device storage measurement; distinct from 32 MiB ZIP runtime limit |
| 015 | backup and restore mechanism | policy, owner-bound atomic restore; FR095/096 Should priority vs release NFR clarify |
| 016 | licenses before distribution | provenance and rights per text/asset incl learning extensions |
| 017 | HTTPS, secrets server, admin auth, public rights | use approved security contracts, verify guards |
| 018 | immutable package, checksum/schema/size/safe paths | verifier and staged installation |
| 019 | failure retains old version/progress | corruption, network interruption, semantic compatibility |
| 020 | health/logging/no secrets/PG backup/restore | BE10/11 operational gate; no personal state in logs |
| 021 | versioned API, schema/min_app_version, reject unsupported | package v1 gap: min app version absent; negotiate version in SDD, no silent mutation |
| 022 | files directly from object storage, limits/pool | production gate; current bytea local/test not compliance |
| 023 | credential/token security/expiry/revocation/rate limits | existing identity plus offline policy, SecureStore |
| 024 | cross-account isolation UI/repo/backup | A→B access, restore ownership, query tests |
| 025 | audited admin actor/action/time/object, no secrets | learning release audit same transaction |
| 026 | account/data deletion, local-only recovery disclosure | explicit privacy/retention policy and confirmation |
| 027 | Android/iOS and store/rights release checks | real device UAT and production readiness |
Numerical thresholds copied from S1 as targets, not benchmark results. Define test protocol/device/percentile before claiming pass. No change to prior search NFR 200ms or release gate.

## 9. Gap analysis / PO decisions (not approved by this document)
| ID | Baseline vs proposal / risk | Recommended decision | Blocks |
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
All decisions remain pending except already explicitly agreed architecture/08B policies. No downgrade of original Must. BR extensions require PO approval and resource tradeoffs.

## 10. Acceptance sequencing and handoff
Stage A: preserve 33 Must and applicable cross-cutting Must/NFR; clarify OPEN-01–04, minimal vertical slice of one level and eligible content. Backend-first work limited to approved curated definitions, validation, release, contracts and synthetic tests; Mobile runtime acceptance later. Stage B: implement supported Should after core or approved promotion. Stage C: Could/future and advanced adaptive/ASR, cloud sync excluded. Original 7 TBD must not be coded as final policy until approved. Technical QA separate from linguistic reviewer/pilot. No assumption all 52 FR need 52 backend endpoints. 09A.05 creates Learning SRS with approved baseline and pending changes, formal FR/NFR/BR/UC/AC trace, scope fences and unresolved decisions; 09A.06 PO approval/ownership; 09A.07 physical SDD, 09A.08 backlog, AC/DoD. Full SRS recovered now, but source documents not copied into public repo. Source references by title/page and exact FR identifiers.

## 11. CI / safety snapshot and self-review
Existing integration HEAD a2c22b28cd17826fa5d71565a3f5b8c2d0386509: Project CI 4/4 and offline CI 3/3 previously verified; latest Search run 47568400372 9/9 required jobs successful, optional mapping comparison skipped. Gate log job 145851971502: FULL, pool5, 101 rows, scopedVerdict=SCOPED_WARM_TARGETS_MET, warmVerdict=HOLD, baselineOk=true, controlsOk=false, failedRows=12, mergeVerdict=HOLD. This is log evidence, not direct artifact reconciliation or full release acceptance. Independent QA and real data gates open. No modify/push integration branch, no merge. 
Self-review: all 52 scoped IDs unique, counts 33 Must/14 Should/5 Could verified, all 27 NFR enumerated, 16 candidate BR, 14 use cases, 14 gaps, adjacent dependencies retained; every source priority preserved. RTM acceptance proposals not executed, no invented FR links or claimed feature implementation. 09A.04 analysis complete; scope/requirements baseline approval still pending. 
