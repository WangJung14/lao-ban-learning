# Task 09 R5.06 — Final Real HSK1 & Synthetic MVP Acceptance Evidence Report

Date: 2026-12-09 | **HOLD — Coding Agent consolidated evidence review, NOT independent QA sign-off, release authorization, or merge approval**

- Branch: `feature/task09-r5-mvp-harness`
- Handover baseline HEAD: `3c82befcdc4560d3fec32b8569b83f8837c35190` (parent `43354ed5261d50e4fc177149889213efe303617c`, PR #23 runtime parent `6fe66c0ec04123bcaac7150333556d2370b56348`, benchmark source `d23391839ed0618ef42db33aac54b65cdcacec60`)
- Local isolated QA workspace verified read-only: `D:\LaoBan-R5-QA` at exact SHA `6fe66c0ec04123bcaac7150333556d2370b56348`
- Local evidence directories verified read-only:
  - `D:\LaoBan-Backups\r5-acceptance-20261209-110216\`
  - `D:\LaoBan-Backups\pre-v30-20261208-094141\`
- Companion machine-readable matrix: [TASK_09_R5_06_ACCEPTANCE_MATRIX.json](TASK_09_R5_06_ACCEPTANCE_MATRIX.json)
- Companion synthetic MVP benchmark consolidation: [TASK_09_R505_07_CONSOLIDATED_VERDICT.md](TASK_09_R505_07_CONSOLIDATED_VERDICT.md)

> [!IMPORTANT]
> Strictly zero writes to any real database, zero publication of draft `ace1789d-a392-41fe-92c2-390f039325a9`, zero rights status changes (`PENDING` untouched), and zero uploads of raw corpus, private media, or credentials to the public repository. All local evidence hashes below were computed directly from read-only files on disk.

## 1. Executive Disposition (Real HSK1 vs Synthetic)

| Track | Overall Disposition | Summary |
|---|---|---|
| Real HSK1 technical integrity (R5.01–R5.02) | **PARTIAL / HOLD (rights & linguistic review open)** | Isolated PG 17.12 migration/hashes 10/10 match, 504/300/828 coverage + 794/794 physical media + 8,667-request API verification PASS; **blocked** by `rights_status=PENDING` on all 504 audio + 300 stroke assets, placeholder source license reference, and unreviewed linguistic findings (21 VI non-NFC, 14 attached Erhua, 407 syllable inventory, collisions). |
| Real HSK1 release, search parity & offline ZIP (R5.03–R5.04) | **BLOCKED** | Draft validation strictly rejected (`valid=false`, `issueCount=3422`, `wordsWithDefaultAudio=0`, `charactersWithStroke=0` due to `PENDING` rights). Draft public isolation (1623/1623 PASS, strict HTTP 404) and PG/demo search (1021/1021 PASS) verified; **actual eligible HSK1 publication, real PG-vs-ES search parity, and real HSK1 ZIP build/download remain BLOCKED**. |
| Synthetic 504-word MVP performance & resource screening (R5.05) | **SYNTHETIC PASS (Control only) / REAL & SIZING HOLD** | 60/60 full cells (72,000 attempts) on `d233918` (run `48247783427` attempt 1) and resource run `48248997812` (`43354ed`). **Control** is the sole eligible synthetic MVP policy; **Candidate** failed fault cells and stays OFF; **50K scale** remains HOLD; **PG CPU, isolated JVM peak RSS, and PG post-load recovery peak** are unmeasured diagnostic gaps. |
| Final Acceptance, Independent QA & Merge (R5.06) | **HOLD** | Independent human QA sign-off, rights/linguistic clearance, exact-head combined integration CI, real HSK1 eligible publication/ZIP, and missing resource/ops/recovery diagnostics remain outstanding. |

## 2. Work Package Cross-Verification (R5.01–R5.05)

### 2.1 R5.01 — Environment, Backup Provenance & Migration Acceptance
- **Verified local evidence (read-only)**:
  - `pre-v30-20261208-094141/original-v20-fingerprint.txt` vs `restored-v20-fingerprint.txt`: **0 differences** across all 32 tables (`SHA256 e6e25a71a7aa7bc12b7b681bd4ae9f0bb80d29c1ca58f423156c996f94ccbc68`), confirming clean V20 backup/restore provenance (`21` Flyway rows at V20).
  - `r5-acceptance-20261209-110216/before-migration.txt` vs `after-migration.txt`: **10/10 content tables identical** (`SHA256 9e70ba1287c213ed134b26ab65a2e5ef4dc08f8bb21a850d69ff68bb4e947288`) and identical to V20 content hashes:
    - `words` (526), `word_revisions` (1540), `word_source_mappings` (504), `characters` (301), `character_revisions` (603), `word_character_links` (829), `media_objects` (794), `media_assets` (808), `word_revision_media` (1016), `character_revision_media` (303).
    - Note: Table totals include demo rows (e.g., 526 words = 504 HSK1 + 22 non-HSK1/demo rows); scoped HSK1 counts are strictly separated in R5.02.
  - `r501-backend-startup.log` (`SHA256 f1e96f88289249c0f14cabc15af0bd658ad35b18465a9308bc9303eb05226e56`): PostgreSQL 17.12 (`jdbc:postgresql://127.0.0.1:5432/laoban_r5`), Flyway validated **32 migrations** (`00:00.102s`, schema up to date, no-op), `LaoBanApplication` started cleanly in `11.136s`.
- **Gaps / Hold items**:
  - Local run used `D:\LaoBan-R5-QA` at `6fe66c0ec04123bcaac7150333556d2370b56348` (PR #23 runtime parent); exact final integrated HEAD re-verification and independent QA sign-off remain pending.
  - Isolated Windows junction negative test and fresh disposable PG/media restore duration report remain open for the operator acceptance session.

### 2.2 R5.02 — Real HSK1 Corpus, Media & Semantic Integrity
- **Verified local evidence (read-only)**:
  - `r502-db-coverage.txt` (`SHA256 86de1e9213d1304fe9fc338e6ed3cefae1f69247842decb2231df104c76fc558`):
    - `WORDS=504`, `WORDS_WITH_SOURCE_MAPPING=504`, `UNIQUE_CHARACTERS=300`, `CHARACTER_REVISION_PAIRS=300`, `WORD_CHARACTER_LINKS=828`, `WORDS_WITHOUT_CHARACTER_LINKS=0`.
    - `WORDS_WITH_DEFAULT_AUDIO=504` (`NATIVE_DEFAULT_AUDIO=461`, `TTS_DEFAULT_AUDIO=43`), `AUDIO_READING_MISMATCH=0`.
    - `CHARACTERS_WITH_STROKE=300`, `CHARACTER_REVISIONS_WITH_STROKE=300`.
    - `AUDIO_NOT_READY_OR_APPROVED=0`, `STROKE_NOT_READY_OR_APPROVED=0`.
    - **Rights blockers**: `AUDIO_RIGHTS_PENDING=504`, `STROKE_RIGHTS_PENDING=300` (`RESTRICTED=0`).
  - `r502-semantic-integrity.txt` (`SHA256 a9bc598a6f70b2c66cc248e726794075a27c84a7e1175c6d52cb0cb6ddfcf8ab`): `0` invalid character positions, `0` position mismatches, `0` reading-not-in-character-revision, `0` empty word pinyin, `0` non-NFC word Hanzi, `0` non-NFC word Pinyin.
  - `r502-media-integrity.csv` (`SHA256 c5fcabe6321cc3efe15593390168420e17e36eb7b85dc0c1e4d3be70be713563`): **794/794 PASS** (`492 MP3`, `301 HANZI_WRITER_JSON`, `1 PNG`; total `5,659,223` bytes). Reconciles cleanly with `r504-real-media-size.txt` (`791` unique HSK1 objects = `491 MP3` + `300 HANZI_WRITER_JSON` = `5,658,261` bytes; the 3-object / 962-byte delta is the demo dataset).
  - `r502-api-20261209-112816/verify-coverage.json` (`SHA256 4ee47a683654b90092b16b5c0d74a3d07d023327f7c47f56c23ccdb031595c99`): `schemaVersion=character-coverage-1`, `completed=true`, `scope=full`, `scopePassed=true`, `fullAcceptance=true`, `backendCoverageAgrees=true`, `failures=0`, `8,667` HTTP requests in `114.86s`, `draftRowVersionBefore=1513 == draftRowVersionAfter=1513`, level `283fd95c-c806-4d00-9844-286d3bd6475e`, draft `ace1789d-a392-41fe-92c2-390f039325a9`.
  - `r502-input-inventory.csv` (`SHA256 52850201d3c57810d93816196e6495a0603769f258809c1a70d7727caf26fc92`): 4/5 files present; historical `.pipeline\character-reports\full-verify-01\coverage.json` was absent and superseded by the fresh `r502-api-20261209-112816/verify-coverage.json`.
  - `pre-v30-20261208-094141/media-verification.json` (`SHA256 b334a300594fa19a84d6c4c451c21c58728c90c5efebbf2f2851a41171281ca6`): confirms raw private source `SHA256 f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2` (`70,574` bytes, 504/300/828), **21 `meaning_vi` non-NFC**, **14 attached Erhua**, and literal collision candidates (`10` pinyin groups / 23 rows, `29` `meaning_vi` groups / 58 rows, `34` `meaning_en` groups / 70 rows).
- **Rights & Linguistic Blockers (`r503-rights-inventory.txt`, `SHA256 ae5aa96d2196bc18e6f6760e70f80141e48b868a497b00f81af7b33b3e849858`)**:
  - Text source `hanzii-hsk1` (504 words) has placeholder license text (`<tham chiếu quyền sử dụng đã xác minh>`) — **no verified redistribution license**.
  - Audio assets (all 504 `PENDING`): `435 + 3` `AUDIO_CMN` (`CC BY-SA`, version unverified), `41 + 2` `KOKORO_TTS` (`Apache-2.0`, distribution review pending), `18` `LINGUA_LIBRE` (license not recorded in metadata), `5` `WIKIMEDIA_COMMONS` (license not recorded in metadata).
  - Stroke assets (all 300 `PENDING`): `HANZI_WRITER_DATA` (`ARPHICPL.TXT` compliance/distribution clearance pending).

### 2.3 R5.03 — Release Validation, Draft Isolation & Search Parity
- **Verified local evidence (read-only)**:
  - `r503-release-validation.json` (`SHA256 de139e207bf3a55000709e6bf71aeffc40920950984fd2f401a3fdbd44bbed2c`): Draft `ace1789d-a392-41fe-92c2-390f039325a9` (version `1513`, `contentDigest a08811aea44fcfec801604de4442b055547cf72a7f81730339cc6dafc75c4bb7`) strictly rejected with `valid=false`, `issueCount=3422`, `truncated=true`, `wordsWithDefaultAudio=0`, `charactersWithStroke=0` (all first 100 sampled issues are `DEFAULT_AUDIO_MISSING: Eligible default word audio required` because `PENDING` assets are rightly excluded from eligible release publication).
  - `r503-public-isolation.json` (v1, `SHA256 f2dbca979edf019368f380978717411f64cadacd38a3bedd399bc151c8f2d693`): 10 script-expectation mismatches where script expected HTTP 200 on draft `releaseId` queries and backend strictly returned HTTP **404** (stronger fail-closed isolation).
  - `r503-public-isolation-v2.json` (`SHA256 50a9d058d3d47f06776ccca4504677be95bd09a28674864d84e0c0a39ea07a82`) and `r503-public-isolation-unscoped.json` (`SHA256 4f1b25e5e1131efe45a22e89c3076d0c356845562a149e0d01613dd083096a7f`): both **1623/1623 PASS** (`failed=0`, `scopePassed=true`: 504 word details, 300 char details, 504 audio, 300 stroke, 8 draft searches, level/release/list/conditional media/demo positive control). Zero draft leakage.
  - `r503-search-consolidated.json` (`SHA256 a88af199861a797e9a38c0a75faf811cba01e1430ce148fcae3c7507032b0a44`): **1021/1021 PASS** (`failed=0`, `scopePassed=true`: 504 unscoped word + 300 unscoped char isolation checks, 0 shared visible HSK1 items, plus demo search across Hanzi/Pinyin/plain/NFD/Vietnamese/ranking/pagination/literal/invalid inputs).
  - `r503-elasticsearch-integration.log` (`SHA256 9abe868b2f2ebdcf294ea7ce99fb4fc604a611268a23ac4686f6ffb9168e3e92`): **3/3 PASS** (`DictionarySearchProjectionIntegrationTest` 1/1 in `133.9s`, `ElasticsearchRankedSearchTest` 2/2 in `0.021s`, `BUILD SUCCESS`).
- **Blockers**: Real HSK1 remains `DRAFT`; actual eligible seal/publication and live real-HSK1 PG-vs-ES search parity/fallback are **BLOCKED** until rights and linguistic review clear.

### 2.4 R5.04 — Real Offline Package & Size Inventory
- **Verified local evidence (read-only)**:
  - `r504-offline-integration.log` (`SHA256 93f806b276aba3ea8e736a1dd7744bc12e9e8b9151bfbeba8151bb59c0ea78f1`): **12/12 PASS** (`SearchResilienceTest` 2/2, `ManagedReleasePublicationApiTest` 3/3, `ReleaseSecurityRegressionTest` 6/6, `OfflinePackageAuthorizationTest` 1/1, `BUILD SUCCESS`).
  - `r504-zip-verification.json` (`SHA256 c2f19cc145deed84cab1e115d98e0dff16db653954080d202b3ed1de3e47e148`) + `r504-synthetic-package.zip` (`3,182` bytes, verified `SHA256 312bb5f8fc58d7a50d2c6be2baf035750a37bdb2a4fb896479dc9bf934197260` matching `r504-package-sha256.txt`): `verified=true`, synthetic `1 word / 1 char / 2 links / 7 entries`.
  - Independent Python verifier tests (`scripts/offline/test_verify_package.py`): **4/4 PASS** (re-executed in S0).
  - `r504-real-media-size.txt` (`SHA256 7723e8a29e05ec55d75c5c5cd38752f8badbb61ab142edda7e0bb45d4a286643`): Real HSK1 unique media inventory = **791 objects / 5,658,261 bytes / 5.396 MiB** (`16.86%` of the 32 MiB local/test cap: `491 MP3` = `4.773 MiB`, `300 HANZI_WRITER_JSON` = `0.624 MiB`).
- **Blockers**: Actual eligible real-HSK1 offline ZIP build, authorized download, interrupted/corrupt download rejection on real HSK1 bytes, and combined expanded size measurement with Learning Companion V2 remain **BLOCKED** pending rights clearance and eligible publication.

### 2.5 R5.05 — Synthetic 504-Word MVP Performance & Resource Screening
- Full consolidated verdict is recorded in [TASK_09_R505_07_CONSOLIDATED_VERDICT.md](TASK_09_R505_07_CONSOLIDATED_VERDICT.md) and independently verified by CI workflow `.github/workflows/task09-r5-consolidated-acceptance.yml` — run [48257228352](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352) (job [148141914605](https://github.com/WangJung14/lao-ban-learning/actions/runs/48257228352/job/148141914605) `success`, artifact `r505-consolidated-verdict` ID `16261243380`, `18,292` bytes, on SHA `71f062ea4cf8ccca28a7dea316ba62cb71e4cbb4`).
- **Key facts**:
  - Benchmark source `d23391839ed0618ef42db33aac54b65cdcacec60`, run `48247783427` attempt 1 (60/60 full cells, 72,000 attempts), resource verdict run `48248997812` / job `148114498263` on `43354ed5261d50e4fc177149889213efe303617c`.
  - **Control** passed 30/30 synthetic cells (Healthy 6/6, Fault/Recovery 24/24, Resource 30/30); **Candidate** passed Healthy 6/6 and Resource 30/30 but **FAILED** fault acceptance; **Control** is the sole eligible synthetic MVP screening policy, with **Candidate OFF** and **50K scale HOLD**.
  - **Explicitly unmeasured resource diagnostics (NOT claimed as passed)**:
    1. **PG CPU** was not captured in source artifacts.
    2. **Isolated JVM peak RSS** was not captured (GNU `time -v` captures maximum RSS of the timed Maven invocation, not isolated JVM RSS).
    3. **PG post-load recovery peak memory** was not captured (PG `memory.peak`/`memory.events` cover container start through end of timed workload only).
  - Benchmark container caps (`2 GiB PG`, `2 GiB ES`, `768 MiB JVM heap`, `pool 5`) are screening references only, **NOT production sizing**.

## 3. Verified Local Artifact Digest Ledger (Redacted — No Private Content Committed)

| Artifact (Local Path Under `D:\LaoBan-Backups\`) | Size (B) | SHA-256 (Verified Read-Only) | Scope |
|---|---:|---|---|
| `pre-v30-20261208-094141\original-v20-fingerprint.txt` | 3,017 | `e6e25a71a7aa7bc12b7b681bd4ae9f0bb80d29c1ca58f423156c996f94ccbc68` | V20 pre-upgrade baseline |
| `pre-v30-20261208-094141\restored-v20-fingerprint.txt` | 3,017 | `e6e25a71a7aa7bc12b7b681bd4ae9f0bb80d29c1ca58f423156c996f94ccbc68` | V20 restored control (exact match) |
| `pre-v30-20261208-094141\media-verification.json` | 5,486 | `b334a300594fa19a84d6c4c451c21c58728c90c5efebbf2f2851a41171281ca6` | Source & historical report check |
| `r5-acceptance-20261209-110216\before-migration.txt` | 941 | `9e70ba1287c213ed134b26ab65a2e5ef4dc08f8bb21a850d69ff68bb4e947288` | R5.01 pre-check 10 tables |
| `r5-acceptance-20261209-110216\after-migration.txt` | 941 | `9e70ba1287c213ed134b26ab65a2e5ef4dc08f8bb21a850d69ff68bb4e947288` | R5.01 post-check 10 tables (exact match) |
| `r5-acceptance-20261209-110216\r501-backend-startup.log` | 5,653 | `f1e96f88289249c0f14cabc15af0bd658ad35b18465a9308bc9303eb05226e56` | R5.01 PG 17.12 / 32 Flyway rows |
| `r5-acceptance-20261209-110216\r502-db-coverage.txt` | 497 | `86de1e9213d1304fe9fc338e6ed3cefae1f69247842decb2231df104c76fc558` | R5.02 DB counts & PENDING rights |
| `r5-acceptance-20261209-110216\r502-media-integrity.csv` | 85,610 | `c5fcabe6321cc3efe15593390168420e17e36eb7b85dc0c1e4d3be70be713563` | R5.02 794/794 physical media PASS |
| `r5-acceptance-20261209-110216\r502-semantic-integrity.txt` | 167 | `a9bc598a6f70b2c66cc248e726794075a27c84a7e1175c6d52cb0cb6ddfcf8ab` | R5.02 0 semantic/position/NFC errors |
| `r5-acceptance-20261209-110216\r502-api-20261209-112816\verify-coverage.json` | 315,566 | `4ee47a683654b90092b16b5c0d74a3d07d023327f7c47f56c23ccdb031595c99` | R5.02 full API verify (8,667 req PASS) |
| `r5-acceptance-20261209-110216\r503-release-validation.json` | 22,610 | `de139e207bf3a55000709e6bf71aeffc40920950984fd2f401a3fdbd44bbed2c` | R5.03 draft validation denied (3,422 issues) |
| `r5-acceptance-20261209-110216\r503-rights-inventory.txt` | 2,055 | `ae5aa96d2196bc18e6f6760e70f80141e48b868a497b00f81af7b33b3e849858` | R5.03 rights breakdown (all PENDING) |
| `r5-acceptance-20261209-110216\r503-public-isolation-v2.json` | 439,927 | `50a9d058d3d47f06776ccca4504677be95bd09a28674864d84e0c0a39ea07a82` | R5.03 1623/1623 strict 404 isolation |
| `r5-acceptance-20261209-110216\r503-public-isolation-unscoped.json` | 387,666 | `4f1b25e5e1131efe45a22e89c3076d0c356845562a149e0d01613dd083096a7f` | R5.03 1623/1623 unscoped isolation |
| `r5-acceptance-20261209-110216\r503-search-consolidated.json` | 165,507 | `a88af199861a797e9a38c0a75faf811cba01e1430ce148fcae3c7507032b0a44` | R5.03 1021/1021 search & draft isolation |
| `r5-acceptance-20261209-110216\r503-elasticsearch-integration.log` | 27,344 | `9abe868b2f2ebdcf294ea7ce99fb4fc604a611268a23ac4686f6ffb9168e3e92` | R5.03 3/3 ES synthetic integration PASS |
| `r5-acceptance-20261209-110216\r504-offline-integration.log` | 63,748 | `93f806b276aba3ea8e736a1dd7744bc12e9e8b9151bfbeba8151bb59c0ea78f1` | R5.04 12/12 offline backend tests PASS |
| `r5-acceptance-20261209-110216\r504-synthetic-package.zip` | 3,182 | `312bb5f8fc58d7a50d2c6be2baf035750a37bdb2a4fb896479dc9bf934197260` | R5.04 synthetic offline ZIP |
| `r5-acceptance-20261209-110216\r504-zip-verification.json` | 452 | `c2f19cc145deed84cab1e115d98e0dff16db653954080d202b3ed1de3e47e148` | R5.04 synthetic ZIP verification PASS |
| `r5-acceptance-20261209-110216\r504-real-media-size.txt` | 474 | `7723e8a29e05ec55d75c5c5cd38752f8badbb61ab142edda7e0bb45d4a286643` | R5.04 791 objects / 5.396 MiB inventory |

## 4. Residual Risks & Required Sign-Offs

1. **Rights & Legal Clearance (P0 — Data Owner / Legal / Content Reviewer)**: Placeholder text license for `hanzii-hsk1`, unverified CC BY-SA version for `AUDIO_CMN` (438 assets), missing license metadata for `LINGUA_LIBRE` (18) and `WIKIMEDIA_COMMONS` (5), pending `KOKORO_TTS` distribution review (43), and pending `HANZI_WRITER_DATA` ARPHICPL compliance (300). No `PENDING` asset may be auto-promoted to `CLEARED`.
2. **Linguistic Review (P0 — Content Reviewer)**: 21 Vietnamese `meaning_vi` non-NFC strings, 14 attached Erhua forms, 407 syllable inventory, and literal pinyin/meaning collision sets require independent editorial review before real HSK1 release or Learning quiz/card definitions.
3. **Diagnostic Resource Gaps (P0 for production / R6 — DevOps + Performance QA)**: PG CPU, isolated JVM peak RSS, and PG post-load recovery memory peak were not captured in R5.05 source artifacts; production host sizing remains `HOLD`.
4. **Independent QA & Final Exact-Head Integration (P0 — Independent QA + TL + PO)**: Local R5.01–R5.04 checks ran on `6fe66c0`, synthetic R5.05 ran on `d233918`, and PR #15/#16/#23 reconciliation + exact-head combined Project/FULL/Offline CI + independent human QA sign-off remain `HOLD`.
5. **Artifact Retention Risk (P0 — QA / TL)**: GitHub Actions artifacts expire after 14 days; raw JSON/logs from runs `48247783427`, `48248997812`, and the new consolidated verdict run must be archived in restricted evidence storage with SHA-256 checksums before expiry.

## 5. Sign-Off Block (Unassigned — No Self-Approval)

- Independent QA Reviewer: `PENDING`
- Content / Linguistic & Rights Reviewer: `PENDING`
- Tech Lead: `PENDING`
- Product Owner (DEC-R4C / MVP scope & risk decision): `PENDING`
- Merge / Production Authorization: `HOLD / DISABLED`
