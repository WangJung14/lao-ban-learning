# Task 09 Sprint 0.5 (WP3) — Eight BE-DESIGN Candidate Review Dossiers

Date: 2026-12-09 | **Branch:** `agent/sprint-0-5-design-acceptance` | **Overall Disposition:** `READY_FOR_REVIEW` / `BLOCKED_REVIEW` (Zero tasks `APPROVED` or `READY_TO_CODE`; all gates remain **`HOLD`**)

> [!IMPORTANT]
> This package consolidates the 8 `BE-DESIGN` tasks from `TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md` in exact dependency order without merging or renaming IDs. Every task preserves original SRS/SDD/Backlog traceability, lists assumptions, alternatives, rejected options, unresolved questions, freshly executed synthetic golden-fixture evidence (zero private/uncleared content), and exact required reviewers. **No technical approval, gate sign-off, or implementation authorization is inferred.**

## Executive Summary of the 8 BE-DESIGN Tasks

| Order | Task ID | Title | Dependencies | Current Status | Required Reviewers / Approvers |
|---:|---|---|---|---|---|
| 1 | `09S.01` | Integration baseline and schema/lock inventory | None (D0/D1 context) | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on live DB & all-writer graph) | Tech Lead + Backend + Independent QA |
| 2 | `09E.01` | Lexical target identity and primary-sense policy | `09S.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on Content + TL) | PO (approved DEC09-02) + Content Reviewer + Tech Lead |
| 3 | `09G.01` | Pinyin and reading normalization contract | `09E.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on linguistic review) | Content/Linguistic Reviewer + Tech Lead |
| 4 | `09K.01` | Core quiz and rubric policy | `09E.01`, `09G.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on Content + QA) | PO (approved DEC09-03) + Content Reviewer + Independent QA |
| 5 | `09M.01` | FSRS library and scheduling policy spike | `09E.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on TL/QA & native parity) | PO (approved DEC09-11) + Tech Lead + Independent QA |
| 6 | `09R.01` | Companion contract, trust and resource design spike | `09S.01`, `09E.01`, `09K.01`, `09M.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on TL + Security) | PO (approved DEC09-09) + Tech Lead + Security |
| 7 | `09S.02` | Freeze candidate core shared definitions contract | `09E.01`, `09G.01`, `09K.01`, `09M.01`, `09R.01` | `READY_FOR_REVIEW` (`BLOCKED_REVIEW` on D1 freeze & canonical digest) | Tech Lead + Security + Content + Independent QA |
| 8 | `09R.05` | Offline entitlement and native trust threat spike | `09R.01` | `BLOCKED_REVIEW` (host threat spike complete; native/device proof NOT_RUN) | Security + Tech Lead + PO (approved DEC09-08 3-day pilot) |

---

## 1. `09S.01` — Integration Baseline and Schema/Lock Inventory

- **Source deliverable**: [TASK_09S_01_INTEGRATION_BASELINE_SCHEMA_LOCK_INVENTORY.md](TASK_09S_01_INTEGRATION_BASELINE_SCHEMA_LOCK_INVENTORY.md), [TASK_09_D1_DATABASE_WRITER_LOCK_GRAPH_PUBLICATION_FENCE.md](TASK_09_D1_DATABASE_WRITER_LOCK_GRAPH_PUBLICATION_FENCE.md), [writer_inventory.py](../spikes/09S.01/d1-fence/writer_inventory.py), [CF06PostgresResearchTest.java](../spikes/09S.01/cf06/CF06PostgresResearchTest.java), [D1PublicationFenceTest.java](../spikes/09S.01/d1-fence/D1PublicationFenceTest.java), [R2LedgerTest.java](../spikes/09S.01/r2/R2LedgerTest.java).
- **Trace**: `NFR-009`, `NFR-021`, `SDD-T01`, `SDD-T02`, `DEC09-14`; Task AC `09S.01-AC01..03`.
- **Verified facts (Sprint 0.5 exact-head inspection)**:
  - Contiguous `V1`–`V30` migration chain verified directly on disk (`29` SQL files under `backend/src/main/resources/db/migration/` + Java `V27__backfill_dictionary_search_projection.java`, checksum `27002`); exact V10 filename confirmed as `V10__vocabulary_revision_details.sql` (adds `traditional`, `notes`, `part_of_speech`, `created_at`, `created_by` on `word_revisions`, creates `word_revision_examples`, enforces append-only triggers `word_revision_immutable` & `word_example_immutable`).
  - Existing key gaps confirmed: `release_words(release_id, word_id)` and `release_character_revisions(release_id, character_id)` lack declared triple `(release_id, entity_id, revision_no)` unique constraints; `catalog_release_seals(release_id)` lacks `(release_id, content_digest)` unique pair. Learning must use explicit closure validation under shared lock fence (no assumed composite FK).
  - Proposed common lock order: `identity_users (sorted UUID SHARE)` → `identity_sessions (SHARE)` → `curriculums (SHARE)` → `levels (UPDATE)` → `catalog_releases (UPDATE)` → `learning_release_drafts (UPDATE)` → `media_assets (sorted UUID UPDATE)`.
- **Assumptions**: Existing Catalog/Identity/Media/Offline `V1–V30` tables remain immutable; Learning uses additive migrations only after entry gates pass.
- **Alternatives & Rejected Options**:
  - *Rejected*: Mutating historical `V1–V30` migrations or creating a parallel canonical dictionary table.
  - *Rejected*: Relying on `REPEATABLE READ` preflight without `READ COMMITTED` lock-and-reread fence.
- **Unresolved Questions**:
  1. Complete cross-writer/FK/trigger deadlock proof across existing `ImportJobServiceImpl`, `DraftEdit`, `MediaAssetServiceImpl`, and `OfflinePackageServiceImpl` (`QA09-07`).
  2. Team-feasible scoped duty separation policy (4 distinct `ADMIN` duties vs 2–3 duties preserving editor ≠ reviewer).
  3. Authorized reconciliation strategy across PR #15 (`5f6b862`), PR #16 (`197aa38`), PR #23 (`6fe66c0`), and R5 (`QA09-08`).
- **Evidence**: Static migration tree (`V1`–`V30`, exact `V10__vocabulary_revision_details.sql`) verified directly on disk; `writer_inventory.py` intentionally pins PR #15 (`5f6b862`) and fails closed on newer heads (needs repinning at reconciliation); R1/R2 PG17 Testcontainers research suites historically passed (65 + 32 JUnit). Live DB introspection on reconciled final HEAD remains pending.
- **Reviewers**: Tech Lead (schema/lock graph), Security (duty policy & DB least privilege), Independent QA (`G-INTEGRATION`).
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` until TL/Security/QA sign-off).

---

## 2. `09E.01` — Lexical Target Identity and Primary-Sense Policy

- **Source deliverable**: [TASK_09E_01_LEXICAL_TARGET_IDENTITY_PRIMARY_SENSE_POLICY.md](TASK_09E_01_LEXICAL_TARGET_IDENTITY_PRIMARY_SENSE_POLICY.md).
- **Trace**: `FR-061`, `AC-061-01/02`, `BR09-03/12`, `BAC-03/12`, `INV-01/05/19`, `SDD-T03`, `DEC09-02/10`; Task AC `09E.01-AC01..03`.
- **Core contract**:
  - `targetId` is an opaque server-issued UUID bound immutably to `wordId` and exact `(wordId, wordRevision)` (never derived from Hanzi, Pinyin, gloss text, array index, or topic).
  - One reviewed primary target and one required recognition card per eligible word per release (`LT-P01`–`LT-P10`).
  - Ambiguous, missing, or unreviewed targets remain in the 504 denominator as explicit coverage blockers (never silently dropped).
  - Editorial-only corrections preserve `cardId + cardSemanticVersion` only with an explicit `CompatibilityDecision`; meaning/direction/rubric semantic changes create a new semantic version with old learner history preserved and zero automatic state copy.
- **Assumptions**: M1 targets one level (`HSK1` 504-word baseline); cross-level multi-sense scheduling is explicitly deferred to M2.
- **Alternatives & Rejected Options**:
  - *Rejected*: Keying cards by `wordId` alone or auto-splitting `meaningVi` on commas/semicolons/slashes.
  - *Rejected*: Creating 4 scheduled FSRS cards per word by default (violates `DEC09-02`).
- **Unresolved Questions**:
  1. Independent Content Reviewer + Tech Lead sign-off on `LT-P01`–`LT-P10` (`DEC09-02` remaining approval: `content + TL`).
  2. Real HSK1 word-level ambiguity & polysemy curation for all 504 words (`DEC09-10` remaining approval: `Content`).
- **Evidence**: Synthetic closure vectors executed via `node docs/spikes/09S.02/cf03/verify.mjs` (`closure=23`, `PASS`) and `node docs/spikes/09S.02/check-candidate.mjs` (`29/29`).
- **Reviewers**: Content/Linguistic Reviewer + Tech Lead.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on Content + TL sign-off).

---

## 3. `09G.01` — Pinyin and Reading Normalization Contract

- **Source deliverable**: [TASK_09G_01_PINYIN_READING_NORMALIZATION_CONTRACT.md](TASK_09G_01_PINYIN_READING_NORMALIZATION_CONTRACT.md), [pinyin-vectors.json](../spikes/09S.02/cf03/pinyin-vectors.json), [inventory.json](../spikes/09S.02/cf03/inventory.json), [reading.mjs](../spikes/09S.02/final/reading.mjs).
- **Trace**: `FR-051`, `FR-052`, `AC-051-01/02`, `BAC-04/07`, `INV-05/07`, `G-QUIZ`, `DEC09-02/03`; Task AC `09G.01-AC01..03`.
- **Core contract**:
  - Strictly separated from `SearchNormalizer` (which strips tones/diacritics for forgiving dictionary search).
  - Canonical key = ordered list of `{base, tone}` (`tone` ∈ `0..4`, `0` = explicit neutral, never unknown); preserves `ü` (`lǜ` ≠ `lù`, `nǚ` ≠ `nǔ`); standard orthographic `ju/qu/xu/yu` retained.
  - Explicit `MARKED` vs `NUMBERED` modes (`PN-P01`–`PN-P10`); NFC canonicalization; bounded lengths (128 codepoints / 512 UTF-8 bytes / 32 syllables / 64 variants); deterministic rejection of lone surrogates, bidi/zero-width chars, mixed notation, wrong vowel tone carrier, and ambiguous joined segmentation.
  - Distinct reading roles: `LEXICAL`, `CONTEXTUAL_SURFACE`, `CHARACTER_REFERENCE`.
  - D1 semantic fix retained: internal Erhua comparison key uses `#ERHUA` delimiter outside base alphabet so `e + suffix` never collides with independent `er` (407 bases + 406 suffix keys = 813 distinct keys).
- **Assumptions**: M1 `FR-051` is choice-based (canonical option validation at authoring/validation); typed Pinyin input is future M2+.
- **Alternatives & Rejected Options**:
  - *Rejected*: Reusing `SearchNormalizer`, edit-distance fuzzy matching, blanket NFKC, or longest-match segmentation.
  - *Rejected*: Appending literal `r` for attached Erhua comparison key (caused `e+r` vs `er` collision).
- **Unresolved Questions**:
  1. Qualified Mandarin/Vietnamese linguistic attestation of the 407 syllable inventory, 14 attached Erhua forms in raw HSK1, and 21 Vietnamese `meaning_vi` non-NFC strings (`QA09-10`).
  2. Approval of numeric keyboard aliases (`nv`/`lv`, `nu:`/`lu:`, `5 -> 0`) and joined-marked segmentation ambiguity UX.
- **Evidence**: 93 synthetic golden vectors documented in `TASK_09G_01`; fresh execution of `node docs/spikes/09S.02/cf03/verify.mjs` (`pinyin=30`, `inventory=407`, `PASS`).
- **Reviewers**: Content/Linguistic Reviewer + Tech Lead.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on linguistic attestation).

---

## 4. `09K.01` — Core Quiz and Rubric Policy

- **Source deliverable**: [TASK_09K_01_CORE_QUIZ_RUBRIC_POLICY.md](TASK_09K_01_CORE_QUIZ_RUBRIC_POLICY.md).
- **Trace**: `FR-049`–`FR-056`, `AC-049..056-01/02`, `BAC-07/08/11`, `INV-07/09/10/20/21/22/24`, `SDD-T04/T07`, `G-QUIZ`, `DEC09-03`, `CR09-01`; Task AC `09K.01-AC01..03`.
- **Core contract**:
  - Four M1 single-select kinds only: `HANZI_TO_MEANING`, `MEANING_TO_HANZI`, `HANZI_TO_PINYIN`, `AUDIO_TO_HANZI`.
  - Default **closed reviewed option bundles**; zero automatic distractor approval from heuristics or LLM; rejects equivalent gloss, homophone collision, duplicate visible/canonical option, or missing verified audio.
  - Explicit learned-pool predicate (`committed exposure/review evidence` for exact owner + compatible semantic namespace — ordinary lookup/flip does NOT qualify).
  - Exact score partition `C + W + A + S + U + N = P`, `Accuracy = C/(C+W)` (null when `C+W == 0`), `Scored coverage = (C+W)/P`; retries counted separately (`R`); **zero direct Quiz → FSRS writes**.
  - M1 immediate feedback after atomic SQLite commit; M2 held-out checkpoint & CR09-01 M1+/M2 modes strictly separated and conditional.
- **Assumptions**: M1 uses closed bundles (2–4 options per approved bundle; default 4, smaller only if explicitly reviewed & user-consented).
- **Alternatives & Rejected Options**:
  - *Rejected*: Auto-rating FSRS from quiz answers, silently shrinking option count without consent, substituting text for missing audio in `FR-052`, or promoting M1+ matching/cloze into M1.
- **Unresolved Questions**:
  1. Content Reviewer + QA sign-off on `DEC09-03` (`remainingApproval: content + QA`) and `DEC09-07` (`remainingApproval: QA`), including exact M1 introduction-exposure receipt rule (`09D.02/D.03/N.01`).
  2. Real HSK1 collision disposition across 10 pinyin groups (23 rows) and 29 Vietnamese gloss groups (58 rows) (`QA09-10`).
- **Evidence**: Arithmetic & policy vectors in `TASK_09K_01` §8; synthetic 4-kind template/option collision closure verified via `node docs/spikes/09S.02/cf03/verify.mjs` (`closure=23`, `PASS`) and `node docs/spikes/09S.02/check-candidate.mjs` (`29/29`).
- **Reviewers**: Content Reviewer + Independent QA + Tech Lead.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on Content + QA sign-off).

---

## 5. `09M.01` — FSRS Library and Scheduling Policy Spike

- **Source deliverable**: [TASK_09M_01_FSRS_LIBRARY_SCHEDULING_POLICY_SPIKE.md](TASK_09M_01_FSRS_LIBRARY_SCHEDULING_POLICY_SPIKE.md), [reference-model.mjs](../spikes/09M.01/reference-model.mjs), [results.json](../spikes/09M.01/results.json), [library-parity.mjs](../spikes/09M.01/library-parity.mjs), [cf04/](../spikes/09M.01/cf04/).
- **Trace**: `FR-022/023`, `FR-061`–`FR-069`, `NFR-005`, `BAC-12`, `SDD-T06`, `SPK-01`, `G-MEM`, `DEC09-01/02/11`; Task AC `09M.01-AC01..03`.
- **Core findings**:
  - PO approved `DEC09-11`: **FSRS-6**, **`ts-fsrs@5.4.2`**, **retention `0.90`** (MIT license, zero runtime deps, Node `>=20` compatible with mobile Node `>=22.13`; `v6.0.1` requires Node `>=24` and changes default scheduler to FSRS-7).
  - Independent V8 numerical model (`reference-model.mjs`) matched all 9 upstream FSRS-6 reference vectors (initial S/D/days/state, 13-rating interval history `[0,2,11,46,163,498,0,0,2,4,7,12,21]`, short/long memory S/D, `R(S)=0.9`).
  - 36-scenario 365-day simulation (504 & 10k words, 1 vs 2 cards/word, 10/20/36 words/day, retention 0.85/0.90/0.95 + missed-week) confirms 1 card/word at 20/day & 0.90 averages ~89.3 ratings/day (first 30d, peak 130), whereas 2 cards/word doubles burden (175.3 avg, peak 258).
  - Four explicit ratings (`Again`/`Hard`/`Good`/`Easy`); no auto-rating from Quiz/Trace/XP; snapshot restore (not `ts-fsrs` `rollback()`); no automatic v6 upgrade.
- **Assumptions**: `learningSteps = [1m, 10m]`, `relearningSteps = [10m]`, `fuzz = false`, `maxInterval = 36500d` are proposed candidates pending TL/QA sign-off.
- **Alternatives & Rejected Options**:
  - *Rejected*: Hand-rolled FSRS implementation for production, server-side FSRS scheduling, or immediate adoption of `ts-fsrs@6.0.1` (Node 24 / FSRS-7 divergence).
- **Unresolved Questions**:
  1. Tech Lead + QA approval of exact learning/relearning steps, fuzz policy, UTC vs local day boundary (`dateDiffInDays`), and clock rollback/jump handling (`DEC09-11` remaining approval: `TL`).
  2. Real Android/iOS Hermes runtime execution & SCA/lockfile audit of `ts-fsrs@5.4.2` (deferred to mobile phase `09R.08`/`09M.03`, tracked in WP5).
- **Evidence**: Fresh execution of `node docs/spikes/09M.01/reference-model.mjs` on Sprint 0.5 HEAD; historical CF04 host `ts-fsrs@5.4.2` CI verification (`TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md`). Zero production mobile code committed.
- **Reviewers**: Tech Lead + Independent QA.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on TL/QA policy sign-off; native Hermes proof `NOT_RUN`).

---

## 6. `09R.01` — Companion Contract, Trust and Resource Design Spike

- **Source deliverable**: [TASK_09R_01_COMPANION_CONTRACT_RESOURCE_DESIGN_SPIKE.md](TASK_09R_01_COMPANION_CONTRACT_RESOURCE_DESIGN_SPIKE.md), [TASK_09_D1_MANIFEST_NEGOTIATION_REVIEW_BINDING.md](TASK_09_D1_MANIFEST_NEGOTIATION_REVIEW_BINDING.md), [resource_spike.py](../spikes/09R.01/resource_spike.py), [cf07/](../spikes/09R.01/cf07/), [r3/](../spikes/09R.01/r3/).
- **Trace**: `BAC-02/13`, `NAC-008/014/016–019/021/022`, `SDD-T08/T09`, `SDD-ADR03/07`, `SPK-05`, `DEC09-08/09/12/14`; Task AC `09R.01-AC01..03`.
- **Core contract**:
  - Separate **Catalog v1** (strictly unchanged) and **Learning Companion V2** (`learning-manifest.json` + framed inner NDJSON records capped at 256 KiB per record).
  - Four strictly separate digests: `contentDigest`, `rightsDigest`, `manifestSha256`, `archiveSha256`; detached signed distribution descriptor binds both artifacts + activation sequence (anti-rollback).
  - Combined expanded local/test budget: **32 MiB** (`33,554,432` bytes) enforced at common security boundary (`QA09-02` R1 helper); 500 MiB is design ceiling only (no `bytea` expansion).
  - Resource probe (`resource_spike.py`, freshly re-verified): 504-word compact companion = `0.48 MiB` ZIP / `1.41 MiB` expanded (plus real HSK1 media `5.396 MiB` → well inside `32 MiB` proxy, though actual real HSK1 combined ZIP remains `BLOCKED` on rights); 10k companion = `28.05 MiB` expanded (exceeds 32 MiB combined with media — confirms `NFR-008` requires production streaming/partition architecture).
- **Assumptions**: M1 Companion carries zero new media files (references pinned Catalog media associations by exact asset ID/version/rights); production storage/signing (`NFR-022`) deferred to `09R.15` / BE10–11.
- **Alternatives & Rejected Options**:
  - *Rejected*: Mutating Catalog v1 manifest (`additionalProperties: false` breaks old clients) or deriving cards/rubrics locally from raw Catalog `meaningVi`.
  - *Rejected*: Splitting packages to bypass the 32 MiB cap or storing 500 MiB `bytea` blobs in PostgreSQL.
- **Unresolved Questions**:
  1. Tech Lead sign-off on `DEC09-09` (`remainingApproval: TL`), framing wire profile, and `epoch ms` vs `RFC3339` manifest timestamp alignment.
  2. Actual real HSK1 combined Catalog + Companion expanded bytes after rights clearance (`G-RESOURCE`).
  3. Full FSRS/quiz/learning encrypted backup schema (`DEC09-12` / `QA09-11`: R3 `LBLR3V01` covers narrow synthetic review events only).
- **Evidence**: Fresh exact-head runs: `python docs/spikes/09R.01/resource_spike.py` PASS; `docs/spikes/09R.01/cf07/test_cf07.py` **4/4 PASS**; `node docs/spikes/09R.01/cf07/test_framing.mjs` **5/5 PASS**; `node docs/spikes/09R.01/r3/verify.mjs` **19/19 PASS**; `python docs/spikes/09R.01/r3/restore_probe.py` **3/3 PASS** (`1,000` events).
- **Reviewers**: Tech Lead + Security + Independent QA.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on TL/Security sign-off).

---

## 7. `09S.02` — Freeze Candidate Core Shared Definitions Contract

- **Source deliverable**: [TASK_09S_02_SHARED_DEFINITIONS_CONTRACT.md](TASK_09S_02_SHARED_DEFINITIONS_CONTRACT.md), [TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md](TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md), [TASK_09_D1_CONTRACT_PARITY_AND_GATE_REVIEW.md](TASK_09_D1_CONTRACT_PARITY_AND_GATE_REVIEW.md), [learning-v2.openapi.json](../spikes/09S.02/d1-final/learning-v2.openapi.json) (`19` operations, `80` schemas after R2), [acceptance-matrix.json](../spikes/09S.02/d1-final/acceptance-matrix.json), [r1/bindings.mjs](../spikes/09S.02/r1/bindings.mjs).
- **Trace**: `BAC-03/07/12/13`, `NAC-009/021`, `D0/D1`, `DEC09-02/03/09/11`, `G-MEM`, `G-QUIZ`; Task AC `09S.02-AC01..03`.
- **Core contract**:
  - Self-contained OpenAPI 3.1 V2 candidate (`19` operations: admin authoring/review/validation/rights/publish/rollback/package, learner distribution/download, auth enrollment/entitlement/time); **zero** learner-state/progress/review/sync endpoints; existing `/api/v1` Catalog/Identity/Offline untouched.
  - Restricted canonical JSON profile: strict UTF-8, NFC, duplicate key rejection, safe signed integers (no floats/exponents/`-0`), UTF-16 key sort, max depth 32, max 256 KiB/record; explicit nullable CAS (`missing != null`).
  - Separates `validationReportDigest` (eligible report) from `validationDigest` (explicit reviewer approval) and `rightsDigest` (`{catalog, companion}` combined pin preserving Catalog v1 legacy digest).
- **Assumptions**: Candidate routes are unregistered until D1 + G-INTEGRATION entry gates pass.
- **Alternatives & Rejected Options**:
  - *Rejected*: Replacing Catalog v1 `rightsDigest` formula, trusting client-supplied review digests/actor IDs, or allowing arbitrary JSON floats in canonical signed payloads.
- **Unresolved Questions**:
  1. Final TL/Security sign-off on single-transaction canonical `validationReportDigest`/`validationDigest`/`rightsDigest` DB binding (`QA09-06`) and complete writer lock graph (`QA09-07`).
  2. Error status convention (`409` vs `426` for unsupported app version) and manifest timestamp format (`UTC ms` vs `RFC3339`).
  3. Full standard OpenAPI validation + Java/Python/TS/Hermes runtime parity (local Python lacked `openapi_spec_validator`; historical CI passed 19 ops / 80 schemas / 29 negatives on `72e0a3e`).
- **Evidence**: Fresh exact-head runs: `node docs/spikes/09S.02/check-candidate.mjs` **29/29 PASS**; `node docs/spikes/09S.02/r1/verify.mjs` **27/27 PASS** (`6` canonical digest vectors); `python docs/spikes/09S.02/final-freeze/verify.py` **`PACKET_INTEGRITY_PASS`** (`19` ops, `80` schemas).
- **Reviewers**: Tech Lead + Security + Content Reviewer + Independent QA.
- **Status**: **`READY_FOR_REVIEW`** (`BLOCKED_REVIEW` on D1 freeze sign-off).

---

## 8. `09R.05` — Offline Entitlement and Native Trust Threat Spike

- **Source deliverable**: [TASK_09R_05_OFFLINE_ENTITLEMENT_NATIVE_TRUST_SPIKE.md](TASK_09R_05_OFFLINE_ENTITLEMENT_NATIVE_TRUST_SPIKE.md), [cf05/](../spikes/09R.05/cf05/), [r2/](../spikes/09R.05/r2/).
- **Trace**: `NAC-004/017/023/024/026`, `BAC-13/15`, `FR-117`–`FR-121`, `SDD-T10`, `SPK-04`, `DEC09-08`; Task AC `09R.05-AC01..03`.
- **Core threat model & boundary**:
  - Strict separation of (1) online HS256 JWT / 30-day refresh family, (2) detached Ed25519 signed distribution descriptor, and (3) signed offline entitlement grant (never accepted as API bearer; never reuses JWT HMAC secret).
  - PO approved **3-day pilot maximum** (`259,200,000 ms`, `DEC09-08`), clamped by `min(issuedAt + 3d, sessionExpiry, rightsExpiry, keyTrustExpiry)`, exclusive expiry, zero offline renewal, zero progress erasure on expiry/logout.
  - Explicit enrollment challenge → P-256 possession proof (`5 min` candidate TTL) + Ed25519 signed time anchor (`60 sec` candidate TTL) + monotonic elapsed counter; conservative fail-closed reconnect on reboot/clock rollback/uncertain continuity/lost key.
  - Explicit limitation: no instant offline revocation and no absolute DRM/anti-rollback on rooted/jailbroken devices.
- **Assumptions**: Native device verification is deferred to the mobile phase (`09R.08`/`09R.11`) on real Android + iOS hardware (not Expo Go).
- **Alternatives & Rejected Options**:
  - *Rejected*: Reusing online HS256 JWT secret on mobile clients, trusting wall-clock `Date.now()` for expiry, or treating `POSSESSION_ONLY` as hardware attestation.
- **Unresolved Questions**:
  1. Security Reviewer approval of `5 min` enrollment TTL, `60 sec` signed time TTL, clock tolerance, key custody/rotation/revocation, and optional online attestation policy (`QA09-01`, `QA09-12`).
  2. Real Android (`elapsedRealtime` + boot continuity + Keystore) and iOS (`ContinuousClock` + Keychain `ThisDeviceOnly`) native spike execution (`NOT_RUN` — requires mobile phase & physical devices).
- **Evidence**: Fresh exact-head host runs: `node docs/spikes/09R.05/cf05/verify.mjs` **`PASS_RESEARCH` (`101/101` checks)**; `node docs/spikes/09R.05/r2/verify.mjs` **`PASS` (`30/30` checks)**. Zero mobile/native code added to BE09.
- **Reviewers**: Security Reviewer + Tech Lead + PO.
- **Status**: **`BLOCKED_REVIEW`** (Host threat model & crypto vectors `READY_FOR_REVIEW`; native device matrix `NOT_RUN` / `BLOCKED_ENVIRONMENT`).

---

## 9. Reconciled Synthetic Host Verification Probe Inventory (13 Probes)

All **13** synthetic golden-fixture host probes executed locally in Sprint 0.5 (reconciled 1-to-1 with `TASK_09_SPRINT_0_5_FINAL_HANDOFF.md` and `TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json`; synthetic host research only — never substitutes for live DB, native Android/iOS, or real HSK1 rights clearance):

| # | Probe Command | Related BE-DESIGN Task(s) | Observed Result |
|---:|---|---|---|
| 1 | `python docs/spikes/09S.02/final-freeze/verify.py` | `09S.02` | `PACKET_INTEGRITY_PASS` (`19` ops, `80` schemas) |
| 2 | `node docs/spikes/09S.02/cf03/verify.mjs` | `09E.01`, `09G.01`, `09K.01` | `PASS` (`raw=15`, `closure=23`, `pinyin=30`, `inventory=407`) |
| 3 | `node docs/spikes/09R.05/cf05/verify.mjs` | `09R.05` | `PASS_RESEARCH` (`101/101`) |
| 4 | `node docs/spikes/09R.05/r2/verify.mjs` | `09R.05` | `PASS` (`30/30`) |
| 5 | `python -m unittest discover -s docs/spikes/09R.01/cf07 -p 'test_*.py' -v` | `09R.01` | `4/4 PASS` |
| 6 | `node docs/spikes/09R.01/cf07/test_framing.mjs` | `09R.01` | `PASS` (`5/5`) |
| 7 | `node docs/spikes/09S.02/r1/verify.mjs <tmp>/r1` | `09S.02`, `09R.01` | `PASS` (`27/27`, `6` digest vectors) |
| 8 | `node docs/spikes/09R.01/r3/verify.mjs <tmp>/r3-backup.bin` | `09R.01` | `PASS` (`19/19`, `1,000` events) |
| 9 | `python docs/spikes/09R.01/r3/restore_probe.py <tmp>/r3-backup.bin` | `09R.01` | `PASS` (`3/3`, `1,000` events) |
| 10 | `python docs/spikes/09R.01/r3/fallback_probe.py` | `09R.01`, `09S.01` | `PASS` (`20` workers, `2` admitted, `18` busy) |
| 11 | `node docs/spikes/09S.02/check-candidate.mjs` | `09E.01`, `09K.01`, `09S.02` | `PASS` (`29/29`) |
| 12 | `python docs/spikes/09R.01/resource_spike.py` | `09R.01` | `PASS` (`504/10k/50k`) |
| 13 | `node docs/spikes/09M.01/reference-model.mjs` | `09M.01` | `PASS` (independent FSRS-6 numerical vectors) |

*Excluded from the 13 executed probes*: `docs/spikes/09S.02/d1-final/verify.py` (skipped locally due to missing `openapi_spec_validator`; historical CI validated 19 ops / 80 schemas / 29 negatives on `72e0a3e`) and `docs/spikes/09S.01/d1-fence/writer_inventory.py` (intentionally fails closed when HEAD != PR #15 pin `5f6b862`).
