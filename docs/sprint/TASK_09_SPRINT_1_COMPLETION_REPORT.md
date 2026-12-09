# DEC-WF-05 — Sprint 1 Experimental Candidate Completion Report (Hardening Batch S1-TL-01 → S1-TL-03)

- **Date**: 2026-12-09
- **Authorization**: PO `DEC-WF-05` + Tech Lead Sprint 1 review (`#issuecomment-7549428505`)
- **Branch**: `feature/task09-sprint1-learning-definitions`
- **Previous Review SHA**: `7625f5d5d8fd6366743e121ad7ec097539a1d566`
- **Status**: `READY_FOR_TECH_LEAD_REVIEW` (all release gates remain `HOLD`; `Candidate` remains `OFF`; `Learning Runtime` remains `false`; Sprint 2 NOT started; zero merges/deploys)

---

## 1. Tech Lead Findings Resolution (`S1-TL-01` → `S1-TL-03` + Mailpit Diagnostics)

| Finding | Root Cause in `7625f5d` | Fix Applied (Java + PostgreSQL `V32`) | Verification Evidence |
|---|---|---|---|
| **S1-TL-01 (HIGH)** Exact media/content binding & zero caller trust | `AudioLinkageServiceImpl`, `CharacterOccurrenceServiceImpl`, and `QuizRubricServiceImpl` selected arbitrary assets by ID without checking `word_revision_media` / `character_revision_media` / `word_character_links`, trusted caller-supplied `bytesIntegrityVerified` / `strokePayloadValid` / `payloadStrokeCount`, and did not separate snapshot vs live eligibility. | Added strictly additive `V32__learning_definitions_hardening.sql` composite FKs linking `learning_rubric_revisions` (`AUDIO_TO_HANZI`) and `learning_audio_links` to `word_revision_media` / `character_revision_media`, and `learning_character_occurrences` to `word_character_links` + `character_revision_media`. Added fail-closed `MediaContentVerifier` port + `LocalMediaContentVerifier` (real SHA-256 + byte length + HanziWriter JSON `"strokes"` parsing; zero caller trust). Separated immutable `snapshotEligibilityStatus` from live-recomputed `liveEligibilityStatus`. | `LearningDefinitionsPostgresIntegrationTest`: rejects wrong-word audio (Java + direct SQL FK), wrong reading, wrong-character stroke asset, `word_character_links` mismatch (Java + direct SQL FK), same-hash restricted asset; verifies live post-revocation & deleted-bytes flip to `UNAVAILABLE_REVOKED` / `BLOCKED_CORRUPT_STROKE`. |
| **S1-TL-02 (HIGH)** Card/rubric exact pins & compatibility | `JdbcCardDefinitionPolicyRepository` ignored `target_revision_no` and question kind; `V31` FK allowed cross-target/revision rubrics and non-primary target cards; `recordEditorialCompatibility` did not verify card target, effective old revision, or semantic equivalence; `createIncompatibleSemanticVersion` trusted caller `priorTargetRevisionNo`. | Added `V32` DB constraints: `learning_card_definitions(target_id, target_is_primary)` FK to `learning_targets(id, is_primary)` (`is_primary=true` only); `learning_card_versions(rubric_id, rubric_revision_no, target_id, target_revision_no, rubric_question_kind='HANZI_TO_MEANING')` composite FK; `learning_quiz_templates(rubric_id, rubric_revision_no, question_kind)` composite FK; `learning_compatibility_decisions` card-target FKs + `guard_learning_compatibility_decision()` `BEFORE INSERT` trigger enforcing effective `old_target_revision_no` and `new_target_revision_no`. Enforced semantic equivalence (rejecting editorial reuse when `senseGlossVi` or `canonicalReading` changed) and forbade prior rubric reuse on `INCOMPATIBLE_NEW_VERSION`. | `LearningDefinitionsPostgresIntegrationTest`: rejects non-primary target card (Java + direct SQL FK), non-recognition rubric, wrong rubric target/revision (direct SQL FK), template kind mismatch (direct SQL FK), editorial reuse across changed meaning, forged `priorTargetRevisionNo` (Java + direct SQL trigger). |
| **S1-TL-03 (HIGH)** Shared contracts (`09M.01`, `09G.01`, `09K.01`) & handoff text accuracy | `CardPolicyDomainRules` accepted incomplete raw JSON (`{"fuzz":false}`); `PinyinNormalizer` regex accepted arbitrary syllables (`xyz1`) without explicit notation mode; `QuizRubricDomainRules` lacked target answer/cue verification and used raw JSON strings with blacklist; prior report erroneously stated FSRS-5/19 weights, wrong enum names, and character target table. | Replaced raw policy JSON with typed bounded `Fsrs6PolicyDocument` (exact 21 finite FSRS-6 weights, `w20 > 0`, explicit `weightsId`, `enableFuzz`, `enableShortTerm`, bounded `learningStepsMinutes`/`relearningStepsMinutes`, `maximumIntervalDays`, `UTC_CALENDAR_DAY`; pure-Java canonical serialization). Upgraded `PinyinNormalizer` (`PINYIN_CORE_V1`) with pinned ~411 standard Hanyu Pinyin syllable inventory, explicit `NotationMode` (`MARKED`/`NUMBERED`), GB/T 16159 tone-carrier rules, bounded marked segmentation, and `UNSUPPORTED_FORM` for erhua/`ê`/syllabic nasals (zero M1 typed-answer learner feature). Replaced raw template JSON with typed `StimulusContract` + `DistractorPolicy` verifying target answer/cue compatibility and rejecting answer leaks and HTML/executable payloads. Corrected all handoff text below. | `LearningDefinitionsDomainTest` (all 09G.01 golden vectors incl. `xyz1`/`bong1`/`xīān`/`shǔi`/`huār`/`ê`/`m̀`, FSRS-6 21-weight bounds, typed quiz contracts & leaks) + `LearningDefinitionsPostgresIntegrationTest`. |
| **`IdentityMailpitTest` diagnostics** | Failed locally under default `3000ms` `mail.smtp.timeout` (`application-test.yml`). | Ran standalone with `-Dspring.mail.properties.mail.debug=true`: captured exact `SMTPTransport.openServer` → `java.net.SocketTimeoutException: Read timed out` waiting for Mailpit v1.33.1 `220` greeting on Windows Docker Desktop NAT. Re-ran with `-Dspring.mail.properties.mail.smtp.timeout=15000` (zero code changes to `identity` or `application-test.yml`): **PASSED 1/1**, confirming environmental Windows Docker Desktop SMTP latency, NOT a Sprint 1 regression. | Full `mvn -B verify "-DargLine=-Dspring.mail.properties.mail.smtp.timeout=15000"`: **235/235 PASS, 0 Failures, 0 Errors, 0 Skipped**. |

---

## 2. Schema & Architecture Summary (Accurate to Actual Code)

- **Migrations**: Strictly additive `V31__learning_definitions_foundation.sql` (untouched) + `V32__learning_definitions_hardening.sql` (strictly additive; zero edits to `V1–V30` or `V31`).
- **Targets (`09E.02`)**: Word-scoped `learning_targets(id, word_id, target_code, is_primary)` + immutable `learning_target_revisions(target_id, revision_no, word_id, word_revision_no, sense_gloss_vi, canonical_reading, ...)` (no character target table).
- **Quiz Rubrics & Templates (`09K.02`)**: Exact four M1 single-select enum kinds: `HANZI_TO_MEANING`, `MEANING_TO_HANZI`, `HANZI_TO_PINYIN`, `AUDIO_TO_HANZI`; typed `StimulusContract` + `DistractorPolicy`; `AUDIO_TO_HANZI` composite-FK-bound to `word_revision_media(word_id, revision_no, asset_id, 'AUDIO')`.
- **Card Definitions & Review Policy (`09M.02`)**: Primary-target-only `RECOGNIZE_MEANING` cards pinned to exact `(target_id, target_revision_no, rubric_id, rubric_revision_no, 'HANZI_TO_MEANING')`; immutable `FSRS-6` (`ts-fsrs@5.4.2`, retention `0.90`, 21-weight `Fsrs6PolicyDocument`); compatibility decisions (`COMPATIBLE_EDITORIAL_REUSE`, `INCOMPATIBLE_NEW_VERSION`) guarded by FK + trigger. Zero backend FSRS execution or learner state.
- **Character Occurrences (`09F.01`) & Audio Linkage (`09H.01`)**: `learning_character_occurrences` composite-FK-bound to `word_character_links` + `character_revision_media`; `learning_audio_links` composite-FK-bound to `word_revision_media` (`LEXICAL`/`CONTEXTUAL_SURFACE`) or `character_revision_media` (`CHARACTER_REFERENCE`); authoritative `LocalMediaContentVerifier` + separate snapshot vs live eligibility.

---

## 3. 15/15 Acceptance Criteria Traceability (Candidate Evidence — Not Independent QA Sign-Off)

| Task | AC ID | Candidate Verification Evidence (Synthetic Fixtures + PG 17) |
|---|---|---|
| `09E.02` | `09E.02-AC01..03` | `LearningDefinitionsPostgresIntegrationTest` + `V31`/`V32`: unique `(word_id, target_code)`, one primary target per word, immutable target revisions, exact `word_revisions` composite FK. |
| `09K.02` | `09K.02-AC01..03` | `LearningDefinitionsDomainTest` + `LearningDefinitionsPostgresIntegrationTest` + `V31`/`V32`: 4 actual M1 single-select kinds, `PINYIN_CORE_V1` golden vectors, target answer/cue validation, typed `StimulusContract`/`DistractorPolicy`, exact `word_revision_media` FK + live audio bytes verification. |
| `09M.02` | `09M.02-AC01..03` | `LearningDefinitionsDomainTest` + `LearningDefinitionsPostgresIntegrationTest` + `V31`/`V32`: primary-target-only card FK, exact `(target_id, target_revision_no, 'HANZI_TO_MEANING')` rubric FK, typed 21-weight `FSRS-6` policy, semantic-equivalence & trigger-guarded compatibility decisions. |
| `09F.01` | `09F.01-AC01..03` | `LearningDefinitionsDomainTest` + `LearningDefinitionsPostgresIntegrationTest` + `V31`/`V32`: supplementary Unicode `U+20000+` codepoint indexing, `word_character_links` + `character_revision_media` FKs, authoritative HanziWriter JSON stroke verification + live eligibility. |
| `09H.01` | `09H.01-AC01..03` | `LearningDefinitionsDomainTest` + `LearningDefinitionsPostgresIntegrationTest` + `V31`/`V32`: exact `word_revision_media`/`character_revision_media` association, exact reading verification, per-asset rights isolation under shared SHA-256, snapshot vs live revocation/corruption detection. |

---

## 4. Consolidated Test Results

| Suite | Command | Total | Passed | Failed | Errors | Skipped | Exit Code |
|---|---|---:|---:|---:|---:|---:|---:|
| Full Backend `mvn verify` (incl. ArchUnit 15/15, Flyway V1→V32 & V30→V32, Sprint 1 unit/integration/SQL negatives, `IdentityMailpitTest`, `MvpBenchmarkPlanTest`, JAR repackage) | `mvn -B verify "-DargLine=-Dspring.mail.properties.mail.smtp.timeout=15000"` | 235 | 235 | 0 | 0 | 0 | `0` |
| Python Consolidated Evaluator & Registers | `python -m unittest discover -s scripts/r505_consolidated -v` | 49 | 49 | 0 | 0 | 0 | `0` |
| Ruff Lint & Format | `ruff check` & `ruff format --check` on `scripts/r505_consolidated` | 7 files | 7 files | 0 | 0 | 0 | `0` |
| Remote GitHub Actions Exact-Head CI | `NOT_RUN` (`gh` CLI unavailable locally) | — | — | — | — | — | `NOT_RUN` |

---

## 5. Remaining Blockers & Boundaries

- **Unchanged Release Blockers (`HOLD`)**: `CI-EXACT-HEAD` (needs remote GitHub Actions verification on pushed SHA), `OP-06` (3 missing benchmark diagnostics), `OP-CLEAN-CHECKOUT` (Operator machine Steps A/C/D), `OP-03` (real HSK1 rights), `BE-DESIGN-01..08` (0/8 signed), `QA09-01..12` (0/12 Independent QA).
- **Boundaries Preserved**: Zero edits to `V1–V30` or `V31`; zero edits to protected registers or CI workflows; zero learner-progress / backend FSRS execution / publication APIs; `Candidate=OFF`; `Learning Runtime=false`; no merge; no deploy; Sprint 2 NOT started.
