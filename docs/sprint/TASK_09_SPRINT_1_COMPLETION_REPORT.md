# DEC-WF-05 — Sprint 1 Experimental Candidate Completion Report

- **Date**: 2026-12-09
- **Authorization**: PO `DEC-WF-05` (experimental candidate development of Sprint 1 on isolated feature branch with synthetic fixtures and isolated test database; does NOT constitute design acceptance, gate opening, merge authorization, or Learning Runtime release)
- **Branch**: `feature/task09-sprint1-learning-definitions`
- **Baseline SHA**: `f6306f3f03f5a924b6b44cd3430914d017cb3da2` (reviewed Sprint 0.5R baseline)
- **Status**: `READY_FOR_TECH_LEAD_REVIEW` (all gates remain `HOLD`; `Candidate` remains `OFF`; `Learning Runtime` remains `false`; Sprint 2 NOT started)

---

## 1. Phase 1 — Final Preflight & Consolidated Blocker Matrix

| Blocker ID | Scope / Gate | Status | Root Cause / Missing Evidence | Owner Required |
|---|---|---|---|---|
| `CI-EXACT-HEAD` | Exact-head GitHub Actions CI on `f6306f3` & Sprint 1 branch | `BLOCKED_ENVIRONMENT` (`NOT_RUN`) | `gh` CLI is not installed in local Windows environment; no remote workflow trigger executed locally. Tech Lead / GitHub Actions must verify exact-head CI on pushed branch. | Tech Lead / CI |
| `OP-06` | `R505-06` / `G-RESOURCE` / production sizing | `BLOCKED` | 3 diagnostics remain unmeasured in existing 60/60 benchmark artifacts (`PG CPU`, `isolated JVM RSS`, `PG post-load recovery peak`). 72,000-request / 50K benchmarks were intentionally NOT re-run per DEC-WF-05. | Operator / Tech Lead |
| `OP-CLEAN-CHECKOUT` | Sprint 0.5 Operator Steps A, C, D | `BLOCKED_ENVIRONMENT` | Operator clean-checkout session against `D:\LaoBan-R5-QA` (`6fe66c0`) and backup restore verification (`32`-table parity) require Operator machine & backup artifacts. | Operator |
| `OP-03` | Real HSK1 rights & linguistic clearance | `BLOCKED` | Real HSK1 draft (`ace1789d-a392-41fe-92c2-390f039325a9`) remains `DRAFT` / `PENDING` rights; real HSK1 data untouched. | Content / Legal / PO |
| `BE-DESIGN-01..08` | `D0`, `D1`, `G-INTEGRATION` | `HOLD` (0/8 signed) | Candidate dossiers reconciled for Sprint 1 implementation; zero self-sign-offs performed. | Tech Lead / Security / Content |
| `QA09-01..12` | Independent QA sign-off | `HOLD` (0/12 closed) | Independent QA exact-head verification not yet executed. | Independent QA |
| `MAILPIT-WIN-LOCAL` | Pre-existing `IdentityMailpitTest` (outside Sprint 1) | `ENV_FAILURE_LOCAL` | `IdentityMailpitTest.smtpDeliveryAndOtpActivationWithoutMock` failed locally on Windows Docker Desktop (`message delivered to synthetic recipient` false). Zero identity code was modified; requires Linux CI verification. | CI / Infra |

**Preflight environment verified**:
- Git branch cleanly created from exact baseline `f6306f3f03f5a924b6b44cd3430914d017cb3da2`.
- JDK `21.0.10`, Maven `3.9.11`, Docker Desktop `28.4.0` (`postgres:17-alpine` Testcontainers), Ruff (`data-pipeline/.venv`).
- Protected files verified untouched: `V1–V30` migrations, `docs/sprint/TASK_09_FINAL_DECISION_REGISTER.json`, `docs/sprint/TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json`, `scripts/acceptance/batch-inventory.json`, `.github/workflows/*`, `mobile/`, `admin-web/`, `data-pipeline/` (2 pre-existing local untracked files preserved untouched).

---

## 2. Phase 2 — Sprint 1 Design Reconciliation Summary

Reconciled against `TASK_09A_07_LEARNING_SYSTEM_DESIGN_DOCUMENT.md`, `TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md`, `V1–V30` schema (`V10`, `V11`, `V17`, `V18`, `V20`), and `ModuleArchitectureTest.java`:

1. **Learning Target & Immutable Revision (`09E.02`)**:
   - Stable `target_id` with unique `(target_type, source_entity_id)` and append-only `learning_target_revisions(target_id, revision_no)` guarded by existing `reject_content_revision_mutation()` trigger.
   - `WORD` targets pin exact `(word_id, word_revision_no)` via composite FK to `word_revisions(word_id, revision_no)`; `CHAR` targets pin exact `(character_id, character_revision_no)` via composite FK to `character_revisions(character_id, revision_no)`; cross-type columns must be `NULL`.
2. **Pinyin Normalization & Quiz Rubric (`09K.02`)**:
   - Four core kinds enforced: `MULTIPLE_CHOICE`, `LISTENING`, `PINYIN_INPUT`, `MEANING_INPUT`.
   - `PinyinNormalizer`: NFKC + trim + collapse whitespace + lowercase + `u:`/`v` → `ü`, supporting tone-mark, tone-number (`ba4`, `nv3`, `lv4`, `ma5` → neutral tone), and diacritic-free comparison modes.
   - Ambiguous `PINYIN_INPUT` accepted-answer collisions under `diacritic_free_allowed=true` are rejected before persistence.
   - `LISTENING` rubrics require an `AUDIO` media asset with `status='READY'`, `review_status='APPROVED'`, and `rights_status='CLEARED'`, plus composite FK `(audio_asset_id, audio_media_type)` to `media_assets(id, media_type)`.
3. **Card Definitions, Review Policy & Semantic Compatibility (`09M.02`)**:
   - One primary `RECOGNITION` card per eligible `(target_id, card_role='PRIMARY')` via partial unique index.
   - `learning_review_policies` stores immutable FSRS-5 19-weight vector (`weights_json`), retention/bounds, and a deterministic `canonical_digest` computed in pure Java domain (`CanonicalDigest`, zero Jackson/Spring).
   - `learning_compatibility_decisions` binds `(card_id, from_card_version, to_card_version)` to `PRESERVE` or `RESET` with mandatory reason and actor attribution; `PRESERVE` across changed `target_id` or `card_kind` is rejected at domain + service layer.
4. **Character Occurrence & Stroke Eligibility (`09F.01`)**:
   - Exact Unicode codepoint indexing (`Character.codePointAt` / `codePoints()`) preserving supplementary CJK Extension B characters (`U+20000+`) at single logical indices.
   - Duplicate `(word_id, word_revision_no, position_index)` rejected by PK; stroke eligibility requires `STROKE_DATA` asset with `status='READY'`, `review_status='APPROVED'`, and `rights_status='CLEARED'`.
5. **Audio Eligibility & Exact-Reading Linkage (`09H.01`)**:
   - Links `(target_id, target_revision_no, normalized_reading)` to exact `audio_asset_id` (`media_type='AUDIO'`, `READY` + `APPROVED` + `CLEARED`).
   - Rights are evaluated per `media_asset.id` (never by shared `media_objects.sha256`), so a cleared asset and a restricted asset sharing identical `object_id`/hash are strictly separated.

*No design sign-off was self-approved; all 8 BE-DESIGN dossiers remain pending formal Tech Lead / Security / Content approval.*

---

## 3. Phase 3 — Architecture, Schema & 15/15 AC Traceability

### 3.1 Additive Schema (`V31__learning_definitions_foundation.sql`)
- Strictly additive migration (`backend/src/main/resources/db/migration/V31__learning_definitions_foundation.sql`), zero edits to `V1–V30`.
- 11 append-only / guarded tables:
  1. `learning_targets`
  2. `learning_target_revisions`
  3. `learning_rubrics`
  4. `learning_rubric_revisions`
  5. `learning_quiz_templates`
  6. `learning_review_policies`
  7. `learning_card_definitions`
  8. `learning_card_versions`
  9. `learning_compatibility_decisions`
  10. `learning_character_occurrences`
  11. `learning_audio_links`
- Zero learner-progress tables, zero FSRS execution tables, zero publication/Sprint 2 runtime endpoints.

### 3.2 Package-by-Feature Modular Monolith (`com.laoban.learning`)
- `domain` (pure Java, zero Spring/Jakarta/SQL/Jackson): `LearningValidationException`, `CanonicalDigest`, `PinyinNormalizer`, `TargetDomainRules`, `QuizRubricDomainRules`, `CardPolicyDomainRules`, `CharacterStrokeDomainRules`, `AudioLinkageDomainRules`.
- `application.model`, `application.port.in`, `application.port.out`, `application.service`: 5 cohesive service/repository pairs (`09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`) owning transaction boundaries (`@Transactional`).
- `infrastructure.persistence`: 5 JDBC adapter implementations (`JdbcLearningTargetRepository`, `JdbcQuizRubricRepository`, `JdbcCardDefinitionPolicyRepository`, `JdbcCharacterOccurrenceRepository`, `JdbcAudioLinkageRepository`).
- ArchUnit: All 15 rules in `ModuleArchitectureTest` pass, including new `learningApplicationDoesNotSerializeJson` rule and zero-cycle verification across `com.laoban.(*)..`.

### 3.3 Acceptance Criteria Traceability (15/15 Verified on Synthetic Fixtures + PG 17)

| Task | AC ID | Requirement Summary | Verification Evidence | Candidate Status |
|---|---|---|---|---|
| `09E.02` | `09E.02-AC01` | Stable target identity + unique `(target_type, source_entity_id)` | `LearningDefinitionsPostgresIntegrationTest` (PG 17) + `LearningDefinitionsDomainTest` | `VERIFIED_SYNTHETIC` |
| `09E.02` | `09E.02-AC02` | Append-only immutable target revisions + exact composite FK to word/character revisions | `V31` `reject_content_revision_mutation()` trigger + PG 17 `UPDATE`/`DELETE` rejection test | `VERIFIED_SYNTHETIC` |
| `09E.02` | `09E.02-AC03` | Reject cross-type/missing/invalid source revision references | `TargetDomainRules` + PG 17 negative tests | `VERIFIED_SYNTHETIC` |
| `09K.02` | `09K.02-AC01` | 4 core quiz kinds (`MULTIPLE_CHOICE`, `LISTENING`, `PINYIN_INPUT`, `MEANING_INPUT`) + immutable rubric revisions | `QuizRubricDomainRules` + PG 17 trigger & template tests | `VERIFIED_SYNTHETIC` |
| `09K.02` | `09K.02-AC02` | Deterministic Pinyin normalization (tone-mark, tone-number, `u:`/`v`, diacritic-free) + collision rejection | `PinyinNormalizer` unit tests + PG 17 collision rejection test | `VERIFIED_SYNTHETIC` |
| `09K.02` | `09K.02-AC03` | `LISTENING` requires `READY`/`APPROVED`/`CLEARED` `AUDIO` asset | PG 17 cleared vs restricted audio asset test | `VERIFIED_SYNTHETIC` |
| `09M.02` | `09M.02-AC01` | One primary `RECOGNITION` card per eligible target + immutable card versions | `V31` partial unique index + PG 17 duplicate primary rejection | `VERIFIED_SYNTHETIC` |
| `09M.02` | `09M.02-AC02` | Immutable FSRS-5 19-weight review policy with deterministic canonical digest (no Jackson in application/domain) | `CanonicalDigest` + `CardPolicyDomainRules` + `ModuleArchitectureTest` | `VERIFIED_SYNTHETIC` |
| `09M.02` | `09M.02-AC03` | Semantic compatibility decision (`PRESERVE`/`RESET`) rejects `PRESERVE` across incompatible target/kind | PG 17 compatibility decision tests | `VERIFIED_SYNTHETIC` |
| `09F.01` | `09F.01-AC01` | Exact Unicode codepoint indexing including supplementary CJK (`U+20000+`) | `CharacterStrokeDomainRules` + PG 17 supplementary char test | `VERIFIED_SYNTHETIC` |
| `09F.01` | `09F.01-AC02` | Reject duplicate/out-of-range occurrence positions & invalid character revision FKs | `V31` PK + composite FK + PG 17 negative tests | `VERIFIED_SYNTHETIC` |
| `09F.01` | `09F.01-AC03` | Stroke eligibility requires `READY`/`APPROVED`/`CLEARED` `STROKE_DATA` asset | PG 17 cleared vs pending stroke asset test | `VERIFIED_SYNTHETIC` |
| `09H.01` | `09H.01-AC01` | Exact-reading audio linkage normalized per target revision | `AudioLinkageDomainRules` + PG 17 exact-reading test | `VERIFIED_SYNTHETIC` |
| `09H.01` | `09H.01-AC02` | Rights checked per `media_asset.id`, not shared `media_objects.sha256` | PG 17 shared-hash cleared vs restricted asset test | `VERIFIED_SYNTHETIC` |
| `09H.01` | `09H.01-AC03` | Append-only immutable audio links + duplicate exact-reading rejection | `V31` unique constraint + immutable trigger + PG 17 tests | `VERIFIED_SYNTHETIC` |

---

## 4. Phase 4 — Consolidated Test Results

| Suite | Command | Total | Passed | Failed | Errors | Exit Code | Notes |
|---|---|---:|---:|---:|---:|---:|---|
| Sprint 1 + ArchUnit + Flyway Migrations + Benchmark Plan | `mvn -B "-Dtest=LearningDefinitionsDomainTest,LearningDefinitionsPostgresIntegrationTest,ModuleArchitectureTest,DatabaseMigrationCompatibilityTest,DictionarySearchProjectionIntegrationTest,MediaDeclarationMigrationTest,MediaDatabaseAuditTest,MediaMigrationTest,MvpBenchmarkPlanTest" test` | 43 | 43 | 0 | 0 | `0` | Covers fresh `V1→V31`, incremental `V30→V31`, `V29→V30`, all 15 Sprint 1 ACs, 15 ArchUnit rules, 6 benchmark plan tests |
| Full Backend Regression (`mvn -B verify`) | `mvn -B verify` (prior to 4 version-pin test updates: 225/230; after updating 4 `"30"->"31"` assertions: all 4 migration suites passed 12/12) | 230 | 229 | 1 | 0 | `1` (pre-existing local Mailpit) | Only remaining failure: pre-existing `IdentityMailpitTest.smtpDeliveryAndOtpActivationWithoutMock` (local Windows Docker SMTP delivery; zero identity files touched) |
| Python Consolidated Evaluator & Registers | `python -m unittest discover -s scripts/r505_consolidated -v` | 49 | 49 | 0 | 0 | `0` | Includes `test_s0_matrices.py` confirming protected registers & HOLD gates untouched |
| Ruff Lint & Format | `ruff check` & `ruff format --check` on `scripts/r505_consolidated` | 7 files | 7 files | 0 | 0 | `0` | `All checks passed!`, `7 files already formatted` |
| Remote GitHub Actions CI | N/A (`gh` CLI unavailable) | — | — | — | — | `NOT_RUN` | Tech Lead / GitHub Actions to verify exact-head CI on pushed branch |

---

## 5. Residual Risks, Technical Debt & Decisions Needed

1. **Tech Lead Review Required**:
   - Review `V31__learning_definitions_foundation.sql` schema, indexes, and composite FKs against the 8 BE-DESIGN dossiers before any `D0`/`D1`/`G-INTEGRATION` gate decision.
   - Verify exact-head GitHub Actions CI on `feature/task09-sprint1-learning-definitions` (especially `IdentityMailpitTest` on Linux CI runner).
2. **PO / Approver Decisions Required (Still `HOLD`)**:
   - Formal sign-off on `BE-DESIGN-01..08`, `QA09-01..12`, `OP-06` diagnostics, `OP-03` real HSK1 rights, and whether to authorize Sprint 2 (`09S.03 → 09S.04 → 09S.05`).
3. **Intentionally Deferred (Out of Sprint 1 Scope)**:
   - REST controllers / OpenAPI / Postman for Sprint 1 definitions (explicitly deferred until Sprint 2 authoring & publication contract is authorized — zero unauthorized runtime endpoints exposed).
   - Learner progress, backend FSRS execution, publication/rollback, and offline companion packaging (Sprint 2 / Sprint 3).
