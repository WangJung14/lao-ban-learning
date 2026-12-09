# 09K.01 — Core Quiz & Rubric Policy
Date: 2026-12-07 | Version 0.1 | **POLICY CANDIDATE — DESIGN REVIEW READY; PO / LINGUISTIC / TECHNICAL APPROVAL PENDING**
Repository WangJung14/lao-ban-learning; design predecessor 9ea099172b51aa24370e1f8ff6aee7122cc8696f; integration source pin a2c22b28cd17826fa5d71565a3f5b8c2d0386509. Documentation only. Last known 09S.01 integration gate HOLD; no CI rerun, live DB, real HSK data validation or production rights review here. No source/runtime/schema/migration changes, no develop merge. Request to continue task is not approval of DEC09-02/03/10/11 or new behavior. 09K.02 and 09K.04 remain gated.

## 1. Baseline, trace and exclusions
Directly reopened [09A.05 Learning SRS](TASK_09A_05_LEARNING_SRS.md) FR049–056, AC-049–056 pairs, SR03–09, G-QUIZ, BAC07/08/11; [09A.03 Domain Model](TASK_09A_03_LEARNING_DOMAIN_MODEL.md) INV07/09/10/20/21/22/24; [09A.06 Scope](TASK_09A_06_MVP_SCOPE_RESPONSIBILITY_MATRIX.md) DEC09-03; [09A.07 SDD](TASK_09A_07_LEARNING_SYSTEM_DESIGN_DOCUMENT.md) §4–10, SDD-T04/07; [09A.08 Backlog](TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md) 09K.01 AC01–03 and 09K.02; [09E.01](TASK_09E_01_LEXICAL_TARGET_IDENTITY_PRIMARY_SENSE_POLICY.md) primary selection, exact pins, ambiguity, compatibility; [09G.01](TASK_09G_01_PINYIN_READING_NORMALIZATION_CONTRACT.md) candidate PINYIN_CORE_V1. Do not freeze or claim review of incomplete Pinyin inventory. 09G.01 joined marked segmentation uniqueness still unverified; prefer explicit reviewed token arrays for authoring and canonical display validation; no parser ambiguity accepted by expected answer. 
FR049 Hanzi→Vietnamese meaning; FR050 Vietnamese meaning→Hanzi; FR051 Hanzi→Pinyin; FR052 audio→Hanzi, all single-select baseline practice choices. FR053 owner learned pool; FR054 scoring + immediate feedback; FR055 persistent history; FR056 historical wrong answers (adjacent runtime obligations). FR057 typed Hanzi and FR058 image Should, FR059 timed Could, FR060 level mock Should stay later. No free production, ASR, LLM scoring, server attempts, auto FSRS, public learner content, mandatory M2. M2 independent checkpoint is conditional, not an M1 release gate unless PO approves new scope. Examples and vectors original synthetic policy candidates, not linguistic gold, actual imported rows or official syllabus. No external research claims made; prior pedagogy docs remain source.

## 2. Responsibilities and domain contract
Backend: approved target/readings/rubrics, typed question templates and exact cue-specific option eligibility, editorial review evidence, versioned content closure/package; validation errors bounded and audited. Data Pipeline proposes candidates only. Mobile: owner authentication and eligibility, local learned evidence, deterministic generation from installed approved content, attempt transaction, feedback, history. Admin Web later consumes frozen APIs; no personal state. Educational reviewer confirms language and cue/distractor judgments; QA independently verifies constraints. No automatically approved semantics from generated text, search similarity or same POS. Existing ADMIN authorization + audited reviewer duty subject to DEC09-13, no new RBAC.
Candidate logical objects (09S.02 owns actual schema, types and canonical digest):
| Object | Required semantic fields |
|---|---|
| QuizTemplateRevision | stable templateId/rev; kind enum; generator/policy version; exact target/reading/rubric refs; cue ref/render profile; approved option-set or bounded cue-compatible pool ref; allowed option counts; feedback ref; review digest |
| RubricRevision | rubricId/rev, exact assessed target/sense/role/context, response kind, normalizationVersion, finite accepted equivalents, explicitly approved canonical display representative, feedback/reason codes, semantic anchor digest |
| OptionDefinition | optionRef/rev, exact target/reading or reviewed text ref, typed canonical answer key and visible render key, role in approved cue; provenance/evidence and rights |
| CueCompatibilityApproval | cue/template/rubric exact rev/digest, candidate option exact ref/rev, verdict CORRECT/INCORRECT_IN_CONTEXT/UNRESOLVED, reviewer/evidence; approved compatible set constraints and renderer version |
| ApprovedOptionBundle | exact ordered-independent set of one correct and N-1 distractors, cue/rubric/render refs, review digest, eligibility; optional smaller bundle independently approved |
| QuizPolicy | learned-set evidence policy, request limits, allowed kinds/mix/size, selection/generator/scoring/feedback versions, fallback/assistance/denominator rules |
| QuestionInstance (local) | owner/session/instance IDs, ordinal, generation, target/template/rubric refs and versions, exact cue/options order/IDs + approved bundle/compatibility digest, stimulus asset pin, score version and prompt fingerprint |
| Attempt/Receipt (local) | stable command ID, owner/session/instance/attempt ordinal, optionId, disposition, assistance facts, pinned policy, payload hash, result and immutable receipt; no server user state |
| QuizResult (local projection) | planned and requested counts, mutually exclusive first-pass partitions, retry counts, status, score policy/version and kind breakdown; derived from facts |
M1 can use minimal reviewed option bundles per target/kind without M2 activity/variant/lesson entities. This refines 09A.07 §3.1, not mandatory new tables: 09K.02 decides typed bounded schema/revision representation with 09S.02. Content approval tied to exact cue/rubric/options/policy digest, not mutable names. Never use current Catalog latest or ES search to grade historical content. IDs opaque stable; exact release/generation pin; no raw arbitrary executable payload. Compatibility changes to meaning/cue/accepted answers require 09E.01 semantic review, no retroactive score change. Rubric may list multiple valid equivalents for evaluation but M1 displayed option set must have exactly one correct representative. No typed-input feature promoted.

## 3. Four core question kinds
| Kind (candidate enum) | Cue | Answer options / correct rule | Skill and constraints |
|---|---|---|---|
| HANZI_TO_MEANING | reviewed Hanzi and optional necessary context, target highlighted if phrase | Vietnamese meaning options; exactly one judged correct for sense/cue, others explicitly incorrect | written receptive meaning recognition, not free recall |
| MEANING_TO_HANZI | reviewed Vietnamese meaning and optional context, no displayed target Hanzi | reviewed Hanzi forms, exactly one eligible representative, no alternate valid form as distractor | recognition of written form, not unaided writing or typed production |
| HANZI_TO_PINYIN | Hanzi and necessary context + explicit reading role | uniform reviewed Pinyin display; exact ordered base/tone keys, 09G.01 pinned policy | orthographic reading recognition, not speech accuracy; lexical role default proposal, surface only with explicit approved objective |
| AUDIO_TO_HANZI | verified exact audio with replay control, reviewed context if authorized without revealing answer | Hanzi options judged acoustically/contextually distinct; same pronunciation candidates excluded unless approved contextual cue genuinely resolves | listening-to-written-form recognition, not general listening comprehension or speech score |
Original examples: 会 in 我会游泳 means ability (context must not show translation that reveals answer); bare 会 with two correct meanings blocked. Vietnamese 'đẹp' with 好看 and 漂亮 blocked without disambiguation; do not infer unique translation. 你好 lexical [ni:3,hao:3] vs surface [ni:2,hao:3] explicit role; distinct keys, not blanket equivalence. Audio shi4 with 是 and 事 blocked; recording alone cannot resolve homophones. These are synthetic examples only; actual cue wording and every incorrect option must be approved in context. Audio filename, alt/accessibility label, transcript, metadata or autoplay cannot disclose answer; use neutral accessible playback control. No unlicensed alternative audio. If verified required audio missing/corrupt, question unavailable; separate approved other-kind practice does not fulfill FR052.
 
## 4. Rubric normalization and ambiguity rules
| Dimension | Candidate comparison / judgment |
|---|---|
| Vietnamese meaning | NFC, explicit reviewed whitespace/case equivalence if approved; preserve accents and đ; finite equivalent forms/semantic judgments, no accent strip, fuzzy synonyms, stemming, translation model or automatic lowercasing of unrelated scripts |
| Hanzi | exact reviewed NFC visible form and approved form equivalents; no automatic simplified↔traditional equivalence or OpenCC-based grading; alternative forms that are valid for cue cannot be distractors |
| Pinyin | 09G.01 ordered syllable keys + tone and ü preserved; explicit role and approved variants; uniform display; no SearchNormalizer |
| Audio | exact asset ID/row version, reading/context pin and verified bytes; approved acoustic equivalence judgment, compare relevant reviewed pronunciation variants, not merely file SHA or text |
| Visible display | validate collision across normalized visible labels and presentation/accessibility; no duplicate visible answer even with different IDs; uniform renderer |
| Semantic cue | reviewer considers all accepted interpretations of cue, polysemy, homophones, synonymous Vietnamese/Chinese forms and ambiguity in combined context; primary sense is not universal answer truth |
Two layers of approval: syntactic/canonical validation deterministic; semantic correctness requires exact reviewed evidence. Automated collision checks can prove some invalid sets, never prove all remaining wrong. Default **closed reviewed option bundles** for M1. Pipeline may propose candidates by POS, topic, length, confusion sets or related readings, but none becomes eligible by heuristic alone. Optional dynamic assembly only if approved per-cue compatibility judgments and explicit reviewed group constraints/renderer ensure entire set remains unambiguous; otherwise closed bundle only. Reuse approval only same exact cue/rubric/option refs and policy. Avoid combinatorial manual review: author small sets per target and kind; reuse reviewed candidates only with exact cue evidence; assess actual workload later; no assumption all 504×4 items available. 
Reject if correct representative absent, >1 valid displayed option, duplicate canonical key/visible form, equivalent distractor, unresolved judgment, unsupported normalization or mismatch in context/reading, stale pin/review digest, unequal formatting or leaked answer, restricted content. Explicit alternatives may be approved via different cue/template, not rewrite during runtime. Whole package rights all-or-nothing; per-session selection is separate from package validation. If actual eligible scope lacks required kind coverage, report coverage gaps; do not use fallback to certify all FRs.
 
## 5. Learned pool and eligibility (proposal)
Define L(owner,generation,scope,learnedPolicyVersion) as distinct eligible **current compatible target** with durable, committed local learning evidence for that owner. Candidate qualifying evidence: approved completed introduction exposure receipt for exact target/compatible semantic namespace, or accepted scheduled review event under approved 09M policy. Implementation must map introduction receipt to actual M1 flashcard workflow in 09D.02/D.03/N.01; ordinary opening/flipping alone, catalog lookup, save notebook, enrollment without exposure, practice retry, history replay and mere time elapsed do NOT qualify. No invented mastery or first-attempt correctness from introduction. If actual introduction event absent, block policy until defined; do not require quiz completion to qualify for initial quiz. Explicit user-facing label 'đã học' means exposure/review under this policy, not mastered. No new forced mode or scheduling event. 
Pool intersection: owner active/eligible offline entitlement; selected level/topic; installed exact generation and catalog dependency; reviewed current primary target/card compatibility; qualifying owner evidence; valid template/rubric and required asset. Dedup by stable word ID within initial one-level M1, not by topic. Incompatible new meaning/semantic version needs new qualifying evidence; old compatible evidence reused only approved anchor equivalence. Retired/restricted unavailable in new sessions. Per-kind eligible targets separate. Default distractors also from same owner's learned compatible targets and selected scope when target-backed; reviewed alternative spelling/tone contrast or curated text option may not be a separate word, but must derive from approved closed bundle, must not test unlearned knowledge and requires explicit policy allowance (pending). Conservative implementation option: restrict to learned target-backed choices except reviewed contrast types, no silently broad dictionary pool. Do not treat a correct Pinyin tone contrast as newly learned word or enrollment. Guest cannot generate learner quiz.
Report learned distinct words, selected scope count, eligible target/kind count, candidate bundle count, blocked reason counts, actual planned count. Fixed scope coverage distinct from session size; no hidden dropping. All counts owner-local, no personal telemetry. Need explicit PO approval for learned predicate and distractor scope before 09K.04.

## 6. Distractor selection, fallback and deterministic generation
Candidate UX defaults (not approved): 10 questions, four options, maximum 50 questions/session; user selects single kind or mixed four core kinds. No mandatory minimum session length beyond one valid item; minimum two options only if explicitly approved two-option bundle (candidate default fallback three options, two optional separate approval); never one correct-only option. Mixed kind allocation candidate round-robin across selected kinds with fixed start order per seeded rank, one target per session by default to reduce cue exposure; do not claim equal balance if constrained. Request count and mix not promise. If insufficient, report actual feasible counts and propose shorter/smaller approved same-kind bundle or alternative kind/scope. Require user confirmation before start for changed plan, persist actual accepted plan. No unreviewed duplicate, fill with unlearned items, silently reduce option count, broaden topic, replace listening with text and credit listening, random retry until success or fake item. If no valid plan -> NO_ELIGIBLE_QUIZ. Fallback priority: safe same-kind approved alternate cue/bundle with requested size → approved smaller bundle (explicit consent) → shorter same-kind or adjusted mixed plan (explicit consent) → explicit alternative kind/scope or no quiz. No hidden fallback inside scored session. If availability changes after plan, revalidate at start or block. During session pause or mark unavailable under approved policy; no replacing scored item at same ordinal.
Pure planner inputs: installed generation digest, canonical sorted target/template/bundle candidate snapshot (eligible learned set version), selected scope/kinds, requested counts, generator/policy/renderer version and random seed. Candidate reproducibility algorithm for review: SHA-256 domain-separated rank of canonical UTF-8 length-prefixed seed + purpose + stable exact ref; order lexicographic unsigned digest, then canonical stable ref as collision tie-break. Distinct purpose for kind order, target order, bundle selection, option shuffle; no DB row order, locale collation, Math.random or iteration-order reliance. Seed 128-bit candidate random once per session, not secret and not security proof. Exact byte framing/seed format and Java/TS/Python vectors 09S.02; do not claim runnable implementation. Plan fingerprint canonicalizes full selected exact cue/options/versions/order, excludes randomly generated session/instance IDs and timestamps. Same input snapshot+seed → same logical plan; unique persisted instance ID assigned once. Persist seed, generator/policy version, pool digest, accepted actual plan + options, exact generation and cursor; resume uses stored snapshot, never regenerate from seed alone after updates. No random reseeding on resume. 
Bounded feasibility: candidate max 50 requested, 4 selected kinds, 4 default options, 10k scoped words per current fixture limit, bounded templates/bundles/options per target and diagnostics (exact limits in 09S.02). Precompute eligible closed bundles indexed by target/kind; no Cartesian combinations or exponential backtracking on device. Proposed greedy round-robin matching may underfill despite a feasible assignment; use deterministic bounded bipartite matching of requested kind slots to eligible distinct words (edges only validated bundle existence), stable ranked augmenting order, stop at approved resource cap; for fixed slot demands this checks feasibility within bounds, not claims optimal pedagogy. Mixed adjusted plan generated only after user consent, no guarantee largest mix if capped. If resource limit reached report GENERATION_LIMIT, not false zero candidates or full coverage. Benchmark memory/CPU on low-end Android/iOS later (09T.06). No dependency on ES, internet or remote generator.
 
## 7. Practice session, answer and feedback policy
Candidate states: CREATED → ACTIVE ↔ PAUSED → COMPLETED/ABORTED, CREATED→ABORTED. Terminal never reopened. Within instance: PRESENTED; first-pass outcome CORRECT/INCORRECT/ASSISTED_UNSCORED/SKIPPED/UNAVAILABLE, or UNANSWERED while open/at abort. Retry is separate attempt/phase, never changes first-pass outcome. Replay eligible audio before answer allowed for baseline listening recognition; not answer reveal, record count only if approved, no single-listen or unaided production claim. Core M1 no hint/reveal feature added by this policy; if separately approved assistance exists, persist event before answer, mark assisted/unscored; normal post-answer feedback does not invalidate already committed first result. Correct/incorrect derived from option ID belonging to exact stored instance, never arbitrary client-provided grade. A bad option ID, stale command or malformed input is an invalid command; no scored attempt or wrong count. Invalid authored option/rubric or expired rights blocks content, not learner error. No arbitrary text input in core.
Immediate feedback **after durable commit**: result, selected answer, reviewed correct representative and short explanation, optional reviewed error category, eligible audio only after answer as applicable. Categories: CHOICE_MISMATCH, TONE_CONTRAST (same bases and order, differing tone), SYLLABLE_CONTRAST (base/order differs), REVIEWED_SENSE_CONTRAST, REVIEWED_HOMOPHONE_OR_FORM_CONTRAST only if approved context; otherwise generic mismatch. These describe option differences, not diagnose learner mental cause. No answer leak via UI labels before commit. If content rights later change, mask restricted historical fields, preserve permitted factual result. Feedback text comes from pinned reviewed content, not LLM hallucination. Retry wrong question can be offered as separate practice; no overwrite, no new independent evidence for revealed item, no automatically scheduled review. History review read-only.
Atomic local transaction (09K.04/09L.02/09D.02): owner/session/entitlement+epoch fence → lookup command receipt after authorization → verify same payload or conflict → check instance state/expected session version/option ID/pinned policy → derive score and assistance → insert attempt + first-pass disposition if eligible + receipt + cursor/result invalidation in one SQLite commit → return committed feedback. Unique owner/command, owner/session/instance/attempt ordinal and one first-pass decision; rapid competing commands one winner; stale loser conflict, not retry as new attempt. Same ID+payload returns original receipt even after state advances (owner/current access check first); changed payload rejected. Failed save no UI advance; crash before commit no partial writes, after commit retrieve receipt. History/score projection rebuildable. No FSRS table writes, no review opportunity/rating creation from ordinary quiz. Separate 09M explicit review command only. If entitlement becomes uncertain, pause/deny before mutation, preserve state. Never claim instantaneous offline server revocation.
 
## 8. Score and denominator contract
Candidate first-pass partition for a committed plan of P actual question instances: C=correct, W=incorrect, A=assisted/unscored, S=skipped, U=unavailable, N=unanswered. Each instance exactly one first-pass disposition at summary time; C+W+A+S+U+N=P. Retry attempts R separate (not part of P). First valid eligible unassisted response commits C or W; assistance/reveal before first response leads A (cannot later become scored within same instance); skip leads S; unavailable before score U after explicit terminal decision; temporary errors pause without prematurely classifying U; abort keeps N. If content unavailable after committed score keep factual C/W and mask content. No score from invalid commands. 
Accuracy = C/(C+W) if C+W>0, otherwise null/not assessed. Scored coverage = (C+W)/P if P>0; also display raw count C/P labelled correct of planned (not accuracy or mastery) and all gap partitions, requested vs actual count. P=0 means no session/no score. Do not show 100% as full success when only 1 of 10 scored. Completed session requires N=0 and explicit terminal transition; completed-with-gaps projection if A+S+U>0; ABORTED retained even if last response committed before explicit abort, define terminal CAS race (one terminal transition wins). Active/paused summaries preliminary. Display rounding candidate one decimal, store exact integer counts and policy version, aggregate by summed counts, never average percentages without denominator. No arbitrary pass threshold, XP, proficiency or inferred mastery. Per-kind partition counts reconcile to totals; choice recognition not typed production. 
Synthetic arithmetic vectors (checked in authoring, not runtime):
| P | C | W | A | S | U | N | Accuracy | Scored coverage | Status example |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
|10|8|2|0|0|0|0|80%|100%|completed|
|10|4|2|1|1|1|1|66.7%|60%|partial/aborted|
|5|0|0|1|2|2|0|null|0%|completed with gaps|
|10|1|0|0|9|0|0|100% of 1 scored|10%|completed with gaps|
For first wrong then retry correct: P=1,C=0,W=1,R=1, accuracy 0%, retry success recorded; do not turn first score into 100%. For selected correct first then repeated tap, R=0 and one receipt. No score threshold or reward decision implied.

## 9. M1 practice vs conditional M2 checkpoint
| Aspect | M1 PRACTICE_QUIZ | Candidate M2 CHECKPOINT |
|---|---|---|
| Pool | approved learned items; practice variants | independently approved held-out variants/blueprint |
| Feedback | immediately after committed response | end only after approved completion; no hints/reveal |
| Evidence | first-pass choice performance and separate retries | first eligible unaided attempt per approved objective/variant, no cue exposure |
| Leakage | no answer before response | semantic prompt fingerprint disjoint from training/exposure, IDs alone insufficient |
| Incomplete | explicit partition/status, no mastery claim | separately approved abort/invalid evidence rules; no independent credit from assisted/revealed item |
| FSRS | zero scheduler writes | zero scheduler writes |
M2 not implemented or required by M1. Conditional blueprint 09L.01/K.03/L.03: fingerprint reviewed target/semantic cue/demand/answer equivalence, independent of cosmetic wording, option order, IDs or file hashes; human review of semantic overlap. Historical exposure from any relevant teaching/practice/feedback generation; unavailable history/uncertain independence -> block or label not independent; cannot guarantee secure exam on owner-controlled offline device with answer keys. Do not promise official HSK certification or efficacy. No timer scope promotion, no arbitrary pass threshold. 
Cross-feature evidence: quiz result may later inform local recommendations under approved 09N/O rules, not create a review rating, not set FSRS stability/due, not equal mastery. Wrong-answer history points to historical rubric/variant; use exact generation if eligible, else permitted metadata only. Retention/backup/delete rights follow 09R, not invented here.

## 10. Policy rules and typed failure taxonomy
| Rule | Requirement candidate |
|---|---|
| QP01 | exact owner, entitlement, generation and selected scope required |
| QP02 | learned set from committed approved evidence, dedup, no mastery inference |
| QP03 | four typed single-select kinds only; exact reviewed target/rubric |
| QP04 | one correct representative; no other valid option under cue |
| QP05 | canonical/display uniqueness and semantic approval independently required |
| QP06 | exact context/reading/asset pins; no wrong modality or answer leak |
| QP07 | closed approved option bundles by default; no automatic heuristic approval |
| QP08 | deterministic bounded plan and explicit fallback consent |
| QP09 | persist exact instance order/options/version; no latest content substitution |
| QP10 | atomic idempotent attempt, receipt, owner fence and feedback after commit |
| QP11 | first-pass partition + explicit denominators, retries separate |
| QP12 | zero FSRS mutation, checkpoint conditional and isolated |
Proposed issue codes (09S.02 final taxonomy): OWNER_NOT_AUTHORIZED, ENTITLEMENT_INVALID, GENERATION_INELIGIBLE, LEARNED_POOL_EMPTY, OUT_OF_SCOPE, TARGET_NOT_COMPATIBLE, STALE_PIN, MISSING_RUBRIC, AMBIGUOUS_CUE, DUPLICATE_VISIBLE_OPTION, DUPLICATE_CANONICAL_OPTION, EQUIVALENT_DISTRACTOR, HOMOPHONE_COLLISION, UNREVIEWED_OPTION, ANSWER_LEAK, UNSUPPORTED_POLICY, MEDIA_UNAVAILABLE, RIGHTS_BLOCKED, INSUFFICIENT_OPTIONS, INSUFFICIENT_QUESTIONS, MIX_SHORTAGE, GENERATION_LIMIT, FALLBACK_CONFIRMATION_REQUIRED, NO_ELIGIBLE_QUIZ, INVALID_OPTION_ID, STALE_SESSION, IDEMPOTENCY_CONFLICT, CHECKPOINT_EXPOSURE_CONFLICT. Separate design/content blocking errors, invalid command, retryable storage failure, wrong answer. Bounded diagnostics, no correct answers leaked before permitted feedback, no personal details in remote logs. 
Data sizes/number of bundles and normalization limits are proposals; use 09G.01 pending bounds and V30 local/test 32 MiB compressed/expanded exact policy; do not relax package budget or claim all words/4 kinds fit. No remote learner API; Java/Python validator and TS runtime share exact versions and golden fixtures. 

## 11. Acceptance vectors — synthetic design only
83 cases; 30 AC01 collision/ambiguity; 22 AC02 pool/fallback/determinism; 31 AC03 feedback/scoring/history/assessment isolation. All NOT_RUN/BLOCKED_POLICY pending approvals and implementation. Each row expected behavior, not proof. Original AC-049–056 pairs remain authoritative; task tests augment. 
| ID | 09K.01 AC | Trace | Given | Expected |
|---|---|---|---|---|
| QZ001 | AC01 | FR049 | Bare 会; choices ability and future modality | BLOCKED_CONTENT: two valid senses; primary selection cannot invalidate the other |
| QZ002 | AC01 | FR049 | 我会游泳, target 会 highlighted, reviewed ability rubric, choices ability/eat/book/drink | One correct choice; review non-revealing cue and every distractor |
| QZ003 | AC01 | FR049 | Two Vietnamese options 'cảm ơn' and 'Cảm ơn' | Reject normalized display collision |
| QZ004 | AC01 | FR049 | Two different texts 'cảm ơn' and 'bày tỏ lời cảm tạ', both acceptable in cue | Reject semantic collision even if exact normalized strings differ |
| QZ005 | AC01 | FR049 | Vietnamese ma/má/mà strings | Do not remove Vietnamese tone marks or conflate them |
| QZ006 | AC01 | FR049 | Distractor gloss copied from ambiguous raw meaningVi, no reviewed cue judgment | Reject unreviewed candidate; no heuristic approval |
| QZ007 | AC01 | FR050 | Cue 'đẹp', options 好看 and 漂亮 | Block unless separately reviewed context distinguishes answers; no false-negative |
| QZ008 | AC01 | FR050 | Simplified/traditional equivalents for same intended word displayed as separate choices | Reject semantic duplicates unless script-specific objective explicitly approved; not M1 default |
| QZ009 | AC01 | FR050 | Two different IDs render same Hanzi | Reject visible collision, no wordId-only uniqueness |
| QZ010 | AC01 | FR050 | One answer shown as Hanzi plus matching translation while others only Hanzi | Reject inconsistent presentation/answer leak |
| QZ011 | AC01 | FR051 | Lexical 你好 rubric [ni:3,hao:3], option ni2 hao3 | Valid wrong for explicit lexical objective; not generic speech error |
| QZ012 | AC01 | FR051 | Surface context 你好, approved [ni:2,hao:3] | Correct under surface rubric only |
| QZ013 | AC01 | FR051 | Options lǜ and lv4 in approved distinct notation inputs | Reject canonical duplicate even if displays differ; require uniform display notation |
| QZ014 | AC01 | FR051 | Options lǜ vs lù | Distinct canonical sequences; can be distractors only with cue-specific approval |
| QZ015 | AC01 | FR051 | Options nǐ hǎo vs ni3hao3 | Reject normalized duplicate |
| QZ016 | AC01 | FR051 | Option missing numeral in NUMBERED profile | Invalid authored option; block template, not learner failure |
| QZ017 | AC01 | FR051 | Option has ambiguous joined MARKED segmentation | Block until reviewed explicit segmentation; no expected-answer guided parse |
| QZ018 | AC01 | FR051 | 谁 accepted variants shei2 and shui2, both displayed as options | Reject two correct options; choose one representative and exclude all accepted variants from distractors |
| QZ019 | AC01 | FR051 | Bare 行 with multiple valid readings; reviewer picked xing2 primary | Block unless cue or rubric resolves all valid alternatives |
| QZ020 | AC01 | FR052 | Audio shi4; options 是 and 事 | Reject indistinguishable homophones |
| QZ021 | AC01 | FR052 | Reviewed contextual audio cue uniquely distinguishes one homophone without transcript | Eligible only exact approved context/asset and option-set judgment; no automatic expansion |
| QZ022 | AC01 | FR052 | Audio asset points at wrong word revision/reading | BLOCKED_CONTENT; no unrelated substitute audio |
| QZ023 | AC01 | FR052 | Required audio has no cleared offline grant or corrupt bytes | Unavailable; no grade; no rights fallback |
| QZ024 | AC01 | FR052 | Filename/accessibility label or visible transcript contains answer before response | Reject presentation leak; neutral audio control label |
| QZ025 | AC01 | FR052 | Same hash assets have different grants | Per-association rights; denied asset not approved by dedup |
| QZ026 | AC01 | FR049–052 | Distractors all distinct UUIDs but two semantically equivalent under cue | Reject via approved cue compatibility, not ID uniqueness |
| QZ027 | AC01 | FR049–052 | Option-level approvals bound to old rubric revision | Stale; no reuse without exact reapproval |
| QZ028 | AC01 | FR049–052 | Choice set satisfies pairwise exclusions but combined options reveal answer by formatting | Require complete-set validation and approved uniform renderer; reject leak |
| QZ029 | AC01 | FR049–052 | Template contains executable JS, arbitrary regex or dynamic evaluator | Reject unknown typed kind/payload; no arbitrary code |
| QZ030 | AC01 | FR049–052 | Approved target and all four distinct options, no semantic collision | Eligible candidate; final exact review/rights/closure still required |
| QZ031 | AC02 | FR053 | Guest opens learned quiz | Denied; no session/attempt created |
| QZ032 | AC02 | FR053 | Owner A learned W1, owner B learned W2 | A session targets and default distractor pool contain only A eligible learned targets |
| QZ033 | AC02 | FR053 | Word merely searched or bookmarked | Not learned under proposed policy |
| QZ034 | AC02 | FR053 | Owner enrolled card but has no committed intro/review evidence | Not learned under proposed policy |
| QZ035 | AC02 | FR053 | Owner has eligible completed first introduction exposure receipt | Eligible learned-set candidate; not proof of mastery |
| QZ036 | AC02 | FR053 | Owner only replayed answer/history or completed quiz retry | No first introduction evidence fabricated |
| QZ037 | AC02 | FR053 | Previously learned target retired or incompatible new primary version | Exclude current eligible pool until new approved learning evidence; retain history |
| QZ038 | AC02 | FR053 | Same learned word appears in two selected topics | Distinct word once in pool; no extra question weight |
| QZ039 | AC02 | FR053 | Only two usable distractors for requested four options | Offer explicitly approved three-choice fallback if available and consented; else unavailable |
| QZ040 | AC02 | FR053 | One valid correct option and no safe distractor | No quiz item; no one-option score |
| QZ041 | AC02 | FR053 | No approved safe same-kind alternate but other kind valid | Offer kind change explicitly; no substitution counted as original skill |
| QZ042 | AC02 | FR053 | Requested 10 questions, only 6 distinct eligible candidates | Offer shorter 6-question session before start or cancel; record requested/actual |
| QZ043 | AC02 | FR053 | Requested mixed kinds, one kind has zero eligible candidate | Show shortage by kind; explicit consent to adjusted mix or cancel |
| QZ044 | AC02 | FR053 | Learned pool empty | Explain learn first; no quiz or score |
| QZ045 | AC02 | FR053 | Distractor is unlearned but otherwise approved | Exclude under default conservative policy; no broad fallback |
| QZ046 | AC02 | FR053 | Learned target in different level/selected topic excluded | No out-of-scope expansion without new explicit selection |
| QZ047 | AC02 | FR053 | Same canonical pool inputs in different DB row order | Same sorted pool digest, deterministic plan and option order |
| QZ048 | AC02 | FR053 | Same seed, generator, policy and pool snapshot | Same plan fingerprint; actual separate session IDs need not match |
| QZ049 | AC02 | FR053 | Generation/approved bundle changed | New snapshot and plan; in-flight existing session never regenerated from latest |
| QZ050 | AC02 | FR053 | Candidate enumeration reaches approved bound | GENERATION_LIMIT; no silently truncated full coverage or unbounded retry |
| QZ051 | AC02 | FR053 | Duplicate option set or equivalent prompt repeats across word variants | Dedup by approved fingerprint; shortage reported |
| QZ052 | AC02 | FR053 | Content becomes ineligible after planning before start commit | Revalidate, return blocked/new explicit plan; no partial session |
| QZ053 | AC03 | FR054 | Practice first valid response correct | Commit once then immediate feedback; C=1,W=0 |
| QZ054 | AC03 | FR054 | First wrong, retry correct | W=1 first-attempt score unchanged, retry success separate |
| QZ055 | AC03 | FR054 | Learner reveals answer before first response | Assisted/unscored disposition; no independent credit |
| QZ056 | AC03 | FR054 | Learner chooses Skip before scoring | Skipped, not incorrect; item terminal for first-pass scoring |
| QZ057 | AC03 | FR054 | Unknown option ID from another question | Reject invalid command, no attempt or denominator mutation |
| QZ058 | AC03 | FR054 | Missing audio during item before response | Block item or pause; on terminal unavailable disposition no wrong count |
| QZ059 | AC03 | FR054 | First score committed, audio later revoked | Preserve original score fact, mask restricted historical content |
| QZ060 | AC03 | FR054 | Zero scored out of five planned | Score null/not available, not 0% or 100%; coverage 0/5 |
| QZ061 | AC03 | FR054 | 10 planned: 4 correct,2 wrong,1 assisted,1 skipped,1 unavailable,1 unanswered | Accuracy 4/6; scored coverage 6/10; partial/aborted; partitions sum 10 |
| QZ062 | AC03 | FR054 | 10 planned, all terminal but 2 skipped and 1 unavailable | Completed with gaps; no claim all scored or full mastery |
| QZ063 | AC03 | FR054 | Wrong response and immediate feedback before durable commit | Forbidden; retry same command after failed save |
| QZ064 | AC03 | FR055 | Same attempt command ID/payload retried after commit | Original immutable receipt; one attempt and score |
| QZ065 | AC03 | FR055 | Same command ID different option | Conflict; no new attempt |
| QZ066 | AC03 | FR055 | Two rapid different submissions for same first-pass instance | One accepted first response, other stale conflict; no overwrite |
| QZ067 | AC03 | FR055 | Crash before commit of attempt/cursor/receipt | All rolled back; resume last committed state |
| QZ068 | AC03 | FR055 | Crash after commit before UI displays feedback | Resume committed result; retry receipt; no duplicate |
| QZ069 | AC03 | FR055 | Account switch with stale callback | Owner/epoch fence; no A history visible/writable to B |
| QZ070 | AC03 | FR055 | App restart or package update after partial session | Persisted generation/options/rubric/cursor preserved if eligible; no regenerate |
| QZ071 | AC03 | FR055 | Abort with unanswered questions | ABORTED with partitioned counts; cannot reopen terminal session |
| QZ072 | AC03 | FR056 | Review wrong answer after compatible content update | Historical exact prompt/rubric, no regrading using latest |
| QZ073 | AC03 | FR056 | Historical wrong-answer asset no longer authorized | Show permitted minimal metadata/unavailable; no restricted text/audio leak |
| QZ074 | AC03 | FR056 | Opening wrong-answer review or replay audio | Read only; no new scored attempt or review event |
| QZ075 | AC03 | BAC08 | Practice Quiz completed with all correct | Zero review_events/card_states mutations; evidence is choice recognition only |
| QZ076 | AC03 | BAC08 | Learner performs explicit scheduled review after quiz | Separate approved opportunity and event; no auto-rating or reusing quiz attempt |
| QZ077 | AC03 | BAC08/11 | M2 checkpoint selected without approval | BLOCKED_POLICY; M1 practice remains independent |
| QZ078 | AC03 | BAC11 | Approved checkpoint variant fingerprint overlaps training or historical exposure | Reject pool or block assessment; renaming variant ID not sufficient |
| QZ079 | AC03 | BAC11 | Approved checkpoint shows correct answer before end | Violation; no independent checkpoint credit; no M1 immediate feedback reuse |
| QZ080 | AC03 | BAC11 | Checkpoint abort or assistance/reveal | Partial/invalid for independent evidence per future approved policy, no FSRS |
| QZ081 | AC03 | INV20/21 | Offline entitlement expires or owner fence changes during attempt | Pause/deny before mutation; original receipt not exposed to unauthorized owner |
| QZ082 | AC03 | INV09 | Ordinary audio replay before answering audio-choice item | Record replay count if approved; not answer reveal and not unaided single-listen proof |
| QZ083 | AC03 | SR08 | Correct choice guessed; no evidence of free production | Choice result only; no fluency/mastery guarantee |
Future executable fixtures: canonical input JSON including Unicode and exact cue/option refs; synthetic reviewed bundles with explicit positive/negative compatibility labels; planner golden seeds/pool permutations, shortage and resource limits; SQLite crash/retry and owner epoch tests; native audio/entitlement and offline install tests; independent content review of actual cue semantics; no fabricated benchmark or corpus rights. Validate all four FR types on real eligible data before claiming full coverage.

## 12. Decisions, trace, AC/DoD and handoff
| Proposal | Recommendation | Pending gate |
|---|---|---|
| K01-D01 | M1 four single-select kinds, no typed/ASR | DEC09-03 PO scope |
| K01-D02 | exact contextual rubric, one correct option, closed approved bundles | language reviewer, 09G.01 inventory |
| K01-D03 | learned = committed approved intro/review exposure, not mastery | DEC09-02/03, D/N/M event policy |
| K01-D04 | learned same-scope distractors, explicit reviewed contrast exception | PO/reviewer |
| K01-D05 | 10 questions/4 options default candidate; explicit shorter/approved alternate fallback | PO UX and resource policy |
| K01-D06 | deterministic seeded planner, exact snapshot, bounded matching | TL/09S.02 parity and device evidence |
| K01-D07 | first-pass accuracy + scored coverage and gap partitions; retry separate | PO/QA denominator and assistance policy |
| K01-D08 | immediate feedback after commit, no auto FSRS; conditional held-out M2 | DEC09-03/07/11 |
| Original requirement | Acceptance anchors | Planned implementing/evidence tasks |
|---|---|---|
| FR049 | AC-049-01/02 | 09K.02/K.04/T.01/T.03 |
| FR050 | AC-050-01/02 | 09K.02/K.04/T.01/T.03 |
| FR051 | AC-051-01/02 | 09G.01/K.02/K.04/T.03 |
| FR052 | AC-052-01/02 | 09H.01/H.03/K.02/K.04/T.03 |
| FR053 | AC-053-01/02 | 09D.02/D.03/K.04/N.01/T.03; learned evidence policy dependency must be resolved without runtime cycle |
| FR054 | AC-054-01/02 | 09L.02/T.03; conditional 09L.03/T.04 |
| FR055 | AC-055-01/02 | 09L.02/Q.01/R.09/T.03 |
| FR056 | AC-056-01/02 | 09L.02/Q.01/R.10/T.03 |
Dependency refinement: 09N.01 currently depends on L.02 and D.03; do not make 09K.04 depend on N.01 implementation and create cycle. Define minimal committed intro/review evidence predicate in shared contract and implement source event in 09D.02/D.03/M.04 as applicable; K.04 can consume repository contract with fixtures, full M1 flow verified after source events exist. TL must update backlog dependencies/DoR explicitly before implementation; no silent rewrite. 09S.02 freeze schemas, canonicalization, approved option sets, generator/digest vectors, score/evidence events and bounded limits; 09K.02 implements typed persistence; 09K.04 local generator; 09L.02 scoring/history; 09M.01 receives zero-auto-rating boundary and distinct card workload; R.01 companion needs template/rubric/option/review evidence closure; T.01/T.03 independent QA. 
| AC | Design evidence | Status |
|---|---|---|
| 09K.01-AC01 | §3–4, QZ collision/ambiguity cases | DESIGN_SPECIFIED, qualified language approval pending |
| 09K.01-AC02 | §5–6, bounded planner, fallback and pool cases | DESIGN_SPECIFIED, PO/TL policy pending |
| 09K.01-AC03 | §7–9, first-pass partitions, history, isolation cases | DESIGN_SPECIFIED, runtime NOT_RUN |
Task-specific DoD not yet satisfied: Rubric, learned-set and denominator expected results approved before implementation; language reviewer not assigned, actual dataset not inspected, no executable engine, no CI rerun. Static self-review: 83 unique design cases, 12 rules, 8 proposals, four score partition examples, all 3 task AC and 8 FR pairs traced; structural checks only. No new policy defaults approved, no migration or merge. Next design task 09M.01 — FSRS Library & Scheduling Policy Spike; separately resolve G-INTEGRATION HOLD before dependent code. Verdict POLICY DESIGN COMPLETE FOR REVIEW — NOT IMPLEMENTATION AUTHORIZATION.
