# 09A.01 — Research & Pedagogical Foundation
Date: 2026-12-06 | Status: RESEARCH CANDIDATE — PO / educational review pending
Baseline: a2c22b28cd17826fa5d71565a3f5b8c2d0386509. Docs-only branch; no source, database, feature flag or release changes.

## 1. Objective and boundaries
Lao Ban Learning targets Vietnamese-speaking beginners learning standard Mandarin, initially simplified characters. Its aim is durable, usable language knowledge rather than lesson completion, XP or number of words displayed. HSK1 catalog fixture/target: 504 words, 300 unique Han characters, 828 occurrences. These are project data counts, not an assertion of official exam syllabus coverage. Existing Backend First and Architecture Decisions identify BE-09 / FR-018–069 as applicable and local-only learning state. Full individual FR traceability, syllabus crosswalk and licensing are pending 09A.04–05; do not invent FR mappings.

Backend provides curated, versioned, rights-cleared instructional content and deterministic data contracts. Mobile owns offline sessions, account-isolated attempts, progress, FSRS, assessment results and local analytics. No MVP progress synchronization, mandatory internet during downloaded lessons, speech-recognition cloud service, new queue/cache or LLM dependency. Guest dictionary remains available; learning requires account according to existing policy. Offline auth lifetime and content rights remain open production gates.

## 2. Evidence register
Research is a focused literature review of accessible reviews, abstracts, official documentation and standards announcements, not a systematic review or experimental validation of this application. Strength labels are qualitative judgments of applicability, not formal GRADE scores.

| ID | Evidence and source | Implication / limit |
|---|---|---|
| E01 | Dunlosky et al. (2013), Improving Students' Learning With Effective Learning Techniques, https://doi.org/10.1177/1529100612453266 | Strong broad evidence for distributed practice and self-testing; interleaving is context-dependent. Use recall across sessions rather than passive repetition; no universal optimum number of words/day. |
| E02 | Cepeda et al. (2006), distributed practice meta-analysis, 317 experiments, https://pubmed.ncbi.nlm.nih.gov/16719566/ | Optimal gaps depend on retention horizon. Separate new learning from long-term retention; do not hard-code a single calendar interval for everyone. |
| E03 | Karpicke & Roediger (2008), retrieval and foreign vocabulary, https://doi.org/10.1126/science.1152408 | Repeated recall matters beyond initial success. Lab task is not complete language proficiency. |
| E04 | Improving second language vocabulary learning and retention by leveraging memory enhancement techniques, https://doi.org/10.1177/13621688211053525 | Study with Turkish learners of English supports spacing/retrieval in L2; transfer to Vietnamese-Mandarin requires local pilot. |
| E05 | Receptive and productive word retrieval study, https://doi.org/10.20806/KATEJOURNAL.30.0_139 | Small study (18 learners, pseudowords) supports distinguishing meaning recall from form recall; do not equate recognition with production. |
| E06 | Nation (2007), The Four Strands, https://doi.org/10.2167/illt039.0 | Balance meaning-focused input, output, deliberate language study and fluency. Framework, not a proven mandatory 25% quota for each session. |
| E07 | Acquisition of Chinese characters: character properties and learner differences, https://pmc.ncbi.nlm.nih.gov/articles/PMC4550700/ | Radical awareness and visual complexity matter; teach components and contrast confusable shapes, avoid invented etymologies. |
| E08 | Measuring Orthographic Knowledge of L2 Chinese Learners in Vietnam Using a Handwriting Task, https://pmc.ncbi.nlm.nih.gov/articles/PMC8890491/ | Directly relevant Vietnamese L1 preliminary evidence; assess independent character production, not tracing alone. |
| E09 | Explicit instruction and high variability phonetic training for Mandarin tone production, https://doi.org/10.1111/modl.12619 ; natural meaningful tone training, https://pubmed.ncbi.nlm.nih.gov/31413927/ | Start with explicit tones, later varied voices and contexts where licensed data exist. Perception does not establish production. Existing one-voice recordings may limit generalization. |
| E10 | Anki FSRS technical documentation, https://faqs.ankiweb.net/what-spaced-repetition-algorithm | Scheduling uses difficulty/stability/retrievability; desired retention trades reviews for recall. Implementation documentation, not proof of language competence. Version and params to validate in 09M. |
| E11 | MOE GF0025-2021 announcement, https://www.moe.gov.cn/jyb_xwfb/gzdt_gzdt/s5987/202103/t20210329_523304.html ; official HSK syllabus scope https://www.chinesetest.cn/HSK ; HSK3.0 announced launch 2026-12-13 https://old.chinesetest.cn/gonewcontent.do?flag=kdnew&id=51336883 | Version syllabus separately from catalog; crosswalk task/topic/vocabulary/grammar/characters and official exam edition. As of Dec 6 launch date is future; no automatic syllabus equivalence or guarantee of exam readiness. |

## 3. Pedagogical principles and requirements (proposal)
- PED-01: Each lesson has measurable can-do objective, prerequisites and a short contextual input/output activity. Every objective has an assessment independent of the teaching prompt.
- PED-02: First show form, pronunciation, meaning and context in small coherent batches. Ask for recall before revealing answer; feedback after a response, then retry after intervening items. No grading of hinted answers as independent success.
- PED-03: Distinguish receptive (Hanzi→meaning, audio→meaning) and productive (meaning/context→word, pinyin, character production) knowledge; no aggregate percent conceals weak dimensions. Do not create every possible direction for every word; choose by objective and media eligibility.
- PED-04: Teach pinyin/tone, syllable contrasts, neutral tone and contextual tone changes explicitly. Separate lexical reading from surface pronunciation and contextual accepted answers. Vietnamese tone categories are not interchangeable with Mandarin. No speech score without validated assessment. Optional listen-and-repeat/self-recording is not a mastery signal.
- PED-05: Teach semantic/phonetic components and radicals accurately; contrast confusable forms after initial introduction. Animation/tracing is guided practice; independent handwriting or character recall is different evidence. Hanzi Writer stroke feedback is not a comprehensive handwriting or linguistic accuracy score.
- PED-06: Separate session pedagogy from spaced review. Use FSRS for eligible card reviews only; never update the same card multiple times for one attempt, never treat aided recognition as unaided production, preserve rating semantics Again/Hard/Good/Easy. Incorrect recall cannot become Hard just to avoid a lapse. Objective score-to-rating policy, same-day steps and version pin remain open.
- PED-07: Schedule due reviews before new introductions subject to learner time budget; defer new items on backlog and allow pause/replan without deleting history. Avoid strict streak penalties and artificial progression gates. Practice may be interleaved after acquisition, not random mixing of unknown content.
- PED-08: Provide explanatory feedback (correct answer, why, useful contrast); categorize errors by meaning, orthography, pinyin, tone, grammar, listening and hint usage. Repeated mistakes select focused practice; no diagnosis of learner ability from one error.
- PED-09: Distinguish exposure, independent recall, delayed retention, and transfer. Mastery is a transparent per-objective/skill evidence policy, not an FSRS R value or a single MCQ score. Do not promise HSK certification.
- PED-10: Assessment uses unassisted first attempts, disjoint held-out prompt variants, balanced coverage, accepted answers with context and scoring rubric, no repeated exposure leakage. Feedback after checkpoint rather than during assessment. No arbitrary pass percentage fixed in this research stage.
- PED-11: Accessible UI: text size/contrast, audio replay and slow mode clearly labeled, captions in teaching mode, no audio-only assessment when required accommodation changes measured skill. No compulsory microphone; no false claims about speaking proficiency.
- PED-12: Curated, pinned, published content only; all-or-nothing media rights retained. Missing media must block affected exercise or use an explicitly designed alternate objective, never pretend audio/handwriting is assessed. Stable concept and sense identity; content revision and learning-card version tracked separately. Semantic change requires explicit compatibility/reset decision, not silent state reuse.

## 4. Proposed learning unit model (not schema)
CurriculumVersion → Level → Unit → Lesson → LearningObjective → ActivityTemplate / QuestionVariant.
LearningObjective references pinned word sense, contextual character reading, syllable/tone contrast, grammar point or communicative skill. A word can have several senses and objectives. Lesson order is pedagogical, not dictionary alphabetical order. Prerequisites acyclic, content references pinned to eligible publication. LearningCardDefinition has stable identity and direction, stimulus/answer contract and semantic version; local card state and review log reference it. Lesson progression and scheduler due-state are independent. No migrations, final API shape or new canonical entity IDs in this task.

## 5. Illustrative lesson design
Objective: understand and use a simple greeting/thanks exchange. Input: 你好 / 谢谢 / 不客气; Vietnamese gloss, verified audio, contextual mini-dialogue. Teach tones/neutral tone and relevant character components only as useful. Guided recognition → hide meaning and recall → audio identification → cued production (type or self-say, distinct evaluation) → choose suitable response in novel situation → feedback and delayed review. For 你好, lexical nǐ hǎo vs contextual third-tone sandhi; content curator supplies accepted variants per objective. Example is newly authored illustration, not approved catalog lesson. Do not infer a license or presence of sentence audio.

Four strands at curriculum level: listening/reading for meaning; output through sentence formation and guided oral practice; deliberate sound/form/meaning study; fluency via familiar dialogue, repeated reading and listening. Review balance weekly rather than hard-coded 25% for each day. Real conversational practice and automated validated pronunciation assessment are future work.

## 6. Pacing and FSRS
14-day plan is a configurable exposure goal from previous product discussion, not proof of mastery: 504/14 = 36 new words per day before review. A 10/20/36 new-word daily quota requires 51/26/14 days respectively to introduce all 504 if no pause; review time and contextual learning extend the course. Proposal: gentle 10, standard 20, intensive 36, selectable 15–60 min study budget; pilot calibrates, not a compulsory default change. Prioritize due items, include new words only if estimated remaining budget permits, surface missed-day backlog, maintain account-local state. Keep 14-day target as optional intensive plan and ask PO to approve beginner default at 09C. Desired retention 0.90 is a candidate for simulation, not a validated target. Review workload depends on card granularity, lapses, steps, retention and learner performance. Prefer tested library pinned at implementation; deterministic clock and reference vectors, review transaction idempotence, timezone/DST and offline clock rollback tests; preserve review history across compatible updates. No model training or server scheduler in MVP.

## 7. Learning quality measurements and pilot
Technical correctness ≠ learning effectiveness. Proposed opt-in small formative pilot (e.g. 12–20 Vietnamese adult beginners, feasible recruitment permitting; not statistically powered proof): baseline test, 7–14-day comparable exposure, immediate posttest, 7-day delayed test and optional 30-day retention. Counterbalance comparable word sets or compare equal study-time variants; held-out prompts and no hints for outcome tests; record attrition, denominators and exposure. No user data uploads by default; consent, anonymization and manual aggregate export only if approved. Measure per-skill unaided first-attempt accuracy, delayed retention by cohort and learned item, transfer to unseen contexts, review burden/minutes, coverage, completion and error categories. Include false positives/ambiguous answers, audio accuracy, stroke quality, and accessibility in content review. No manufactured results, no launch efficacy claim from small pilot. Define sample size and acceptance threshold with PO/educational reviewer before a confirmatory experiment.

## 8. Epic 09 roadmap (candidate, not final backlog)
| Group | Feature families | MVP owner / phase |
|---|---|---|
| 09A | research, product comparison, domain, SRS, SDD, requirement trace, acceptance | design before code |
| 09B | curriculum version, competency objectives, prerequisites, topics, coverage, taxonomy | backend content |
| 09C | plan templates, pacing policies, onboarding, review backlog, replan | backend templates; mobile execution |
| 09D | units/lessons, sequencing, objectives, draft/review/publish, context dialogue | backend content + mobile runtime |
| 09E | word senses, usage, examples, collocations, receptive/productive objective links | backend content + mobile practice |
| 09F | characters, components, contextual reading, confusables, radicals | backend curated content + mobile practice |
| 09G | pinyin, initials/finals, tone, sandhi, contrast sets | backend content + mobile listening/typing |
| 09H | listening assets, comprehension questions, replay policy, diverse voice metadata | backend content + mobile; media expansion licensed |
| 09I | stroke model, guided tracing, independent writing, error feedback | backend data + mobile runtime |
| 09J | grammar patterns, sentence ordering, contextual output, accepted variants | backend curated data + mobile scoring |
| 09K | question bank, deterministic generation, distractors, validation, scoring contracts | backend content and contracts; mobile engine |
| 09L | diagnostic/checkpoint/transfer/assessment blueprint, held-out variants | backend content; mobile assessment |
| 09M | FSRS card identity, direction, version, scheduling inputs and review rating | backend contracts; mobile FSRS |
| 09N | multidimensional mastery evidence and progression policy | mobile, content policy contract |
| 09O | difficulty tags, targeted error practice, adaptive plan | basic local rules MVP; ML later |
| 09P | motivation, goals, streaks, XP, ethical reminders | mobile optional/basic, no server leaderboards MVP |
| 09Q | learning analytics, delayed-retention and workload measures | local only MVP |
| 09R | learning version compatibility, offline manifest extension, migration/install | backend content + mobile offline |
| 09S | API contracts, auth, validation, package integration, seed/synthetic test data | backend |
| 09T | content QA, independent technical QA, real-data UAT, pilot | staged gates |

## 9. Next steps and DoD
09A.02 compare products by objective coverage, pedagogical patterns, offline and licensing constraints, not copying screens. 09A.03 domain glossary and invariants. 09A.04 reopen full SRS and trace FR-018–069 individually; gap analysis against PED rules. 09A.05 Learning SRS. 09A.06 MVP decisions and ownership. 09A.07 SDD including local storage, content publication/compatibility, risk and security. 09A.08 detailed backlog, AC, DoD and test strategy, developer self-review per subtask and independent QA per feature group.

Research review: evidence and product hypotheses clearly distinguished, no claim of completed efficacy study, no assumed official HSK coverage, offline boundary preserved. Candidate acceptance: PO approves pedagogical principles and pacing direction; educational reviewer verifies Mandarin examples and objectives; sources and limitations documented. Full FR trace and official syllabus alignment pending; Task 09 implementation not authorized by this document alone. Search benchmark/QA retest still separate; no develop merge or production activation.
