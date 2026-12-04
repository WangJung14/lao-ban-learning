# 03. Database & Flyway Migration Review (V21 – V24)

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Toàn bộ 4 migration mới (`V21`–`V24`), tính tương thích nâng cấp từ baseline `V20`, tính bất biến snapshot, triggers, khóa và bảo toàn dữ liệu lịch sử (bao gồm `content_import_jobs` FK).
- **Phương pháp:** Phân tích trực tiếp mã nguồn SQL `V21`–`V24`, đối chiếu với `CATALOG_RELEASE_DESIGN.md`, và kiểm chứng thực thi qua `CatalogReleaseFoundationMigrationTest` & `DatabaseMigrationCompatibilityTest` trên PostgreSQL 17 Testcontainers. Không chạm vào database thật của operator.

---

## 1. Kiểm tra từng Migration (V21 – V24)

| Migration | Mục đích | Đánh giá | Ghi chú kỹ thuật |
|---|---|---|---|
| `V21__catalog_release_foundation.sql` | Mở rộng `content_level_drafts` (`closed_at`, partial unique `content_one_open_draft_per_level`); tạo `published_level_snapshots`, `published_topic_snapshots`, `release_character_revisions`, `catalog_release_seals`, `release_distribution_decisions`; tạo reverse indexes và triggers bảo vệ snapshot. | **TỐT (có 2 lưu ý)** | Bảo toàn toàn vẹn FK lịch sử `content_import_jobs(draft_id) -> content_level_drafts(release_id)`. Không chỉnh sửa bất kỳ migration `V1`–`V20` nào (checksum giữ nguyên). Lưu ý: cho phép direct SQL set `closed_at` trên unsealed draft (`QA08-009`). |
| `V22__managed_publication.sql` | Cập nhật `guard_managed_release_activation()` cho phép chuyển trạng thái `DRAFT/RETIRED -> PUBLISHED` và `PUBLISHED -> RETIRED` khi đã seal + closed + `CLEARED`; tạo views `visible_catalog_levels`, `visible_catalog_topics`, `visible_catalog_words`. | **TỐT (có lưu ý)** | Views fail-closed đối với legacy releases không xác định; chỉ giữ ngoại lệ demo UUID (`...0050`) ở mức metadata-only. Thiếu `BEFORE DELETE` trên `catalog_releases` (`QA08-009`). |
| `V23__public_dictionary_projection.sql` | Tạo views `visible_catalog_characters`, `visible_catalog_media`; thêm triggers `character_identity_immutable` và `word_example_insert_guard` (`pg_current_xact_id()`). | **RẤT TỐT** | Khóa chặt bảng `characters` và `word_revision_examples` chống sửa đổi ngoài transaction tạo revision. `visible_catalog_characters` và `visible_catalog_media` yêu cầu `s.kind = 'MANAGED'`, đảm bảo demo không rò rỉ media/character. |
| `V24__release_version_labels.sql` | Nới lỏng `guard_managed_release_activation()` để cho phép đổi `catalog_releases.version` khi đang là unsealed open `DRAFT` với regex `^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$` và `NOT LIKE 'draft-%'`. | **TỐT** | Đồng nhất quy tắc version label giữa tầng Java (`ReleaseValidation.validVersionLabel`) và tầng PostgreSQL Trigger. |

---

## 2. Kiểm tra Ràng buộc, Khóa ngoại, Index & Integrity

1. **Primary Keys & Composite Foreign Keys:**
   - `published_level_snapshots`: `PK(release_id)`, `FK(release_id, level_id) -> catalog_releases(id, level_id)`, `FK(curriculum_id) -> curriculums(id)`. Ngăn gắn nhầm snapshot khác level.
   - `published_topic_snapshots`: `PK(release_id, topic_id)`, `FK(release_id, level_id) -> catalog_releases(id, level_id)`, `FK(topic_id, level_id) -> topics(id, level_id)`. Ngăn gắn topic khác level.
   - `release_character_revisions`: `PK(release_id, character_id)` (bảo đảm 1 revision duy nhất cho mỗi Han identity trong 1 release — `BR-08-006`), `FK(character_id, character_revision_no) -> character_revisions(character_id, revision_no)`.
   - `catalog_release_seals`: `CHECK(content_digest ~ '^[0-9a-f]{64}$')`, `CHECK(kind IN ('MANAGED','LEGACY'))`, `CHECK(kind='LEGACY' OR sealed_by IS NOT NULL)`.
   - `release_distribution_decisions`: `decision_sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE` giúp xác định quyết định mới nhất hoàn toàn xác định (không phụ thuộc clock skew của `timestamptz`), `CHECK(status='CLEARED' OR NOT offline_allowed)`.
2. **Indexes:**
   - `content_one_open_draft_per_level` (partial unique `WHERE closed_at IS NULL`) — đảm bảo mỗi level có tối đa 1 open draft nhưng vẫn giữ nguyên hàng lịch sử đã đóng.
   - `release_character_reverse_idx(character_id, character_revision_no, release_id)` và `word_character_reverse_idx(character_id, character_revision_no, word_id, revision_no)` — tối ưu reverse dictionary.
   - `release_distribution_latest_idx(release_id, content_digest, decision_sequence DESC)` — tối ưu tra cứu quyết định rights mới nhất.
   - **Thiếu sót index cho tìm kiếm văn bản (`QA08-001`):** Chưa có derived search projection hoặc index phục vụ text search; hiện tại `JdbcCatalogRepository` quét toàn bộ `visible_catalog_words` / `visible_catalog_characters`.

---

## 3. Kiểm tra Direct SQL Bypass (INSERT / UPDATE / DELETE)

| Bảng mục tiêu | Thao tác Direct SQL | Kết quả bảo vệ | Chi tiết |
|---|---|---|---|
| `catalog_release_seals` | `UPDATE` / `DELETE` | **BỊ CHẶN** | Trigger `catalog_release_seal_immutable` (`reject_content_revision_mutation`). |
| `catalog_release_seals` | `INSERT` sai count hoặc thiếu level snapshot | **BỊ CHẶN** | Trigger `release_seal_insert_guard` đối chiếu thực tế `word_count`, `character_count`, `link_count` và `published_level_snapshots`. |
| `release_distribution_decisions` | `UPDATE` / `DELETE` | **BỊ CHẶN** | Trigger `release_distribution_immutable` (append-only). |
| `release_words`, `release_word_topics`, `published_level_snapshots`, `published_topic_snapshots`, `release_character_revisions`, `content_topic_drafts` | `INSERT` / `UPDATE` / `DELETE` khi đã seal hoặc đóng draft; hoặc `UPDATE release_id` | **BỊ CHẶN** | Trigger `guard_release_member()` lock `catalog_releases FOR UPDATE` trước khi kiểm tra seal/closed -> chặn cả race condition lẫn direct SQL. |
| `content_level_drafts` | `DELETE`, sửa `release_id`/`level_id`, sửa dòng đã đóng (`closed_at IS NOT NULL`) | **BỊ CHẶN** | Trigger `managed_draft_history_guard`. |
| `content_level_drafts` | `UPDATE SET closed_at = now()` trên open unsealed `DRAFT` | **KHÔNG BỊ CHẶN (`QA08-009`)** | `guard_managed_draft_history()` không kiểm tra sự tồn tại của `catalog_release_seals` khi đóng draft -> direct SQL có thể đóng draft mà không seal, làm draft bị "treo" vĩnh viễn. |
| `catalog_releases` | `UPDATE` status không hợp lệ hoặc thiếu seal/rights | **BỊ CHẶN** | Trigger `managed_release_activation_guard` (V24). |
| `catalog_releases` | `DELETE` | **CHỈ CHẶN GIÁN TIẾP BỞI FK (`QA08-009`)** | Thiếu trigger `BEFORE DELETE ON catalog_releases`; các dòng không bị FK tham chiếu (ví dụ legacy/orphan row) có thể bị xóa trực tiếp. |
| `characters` | `UPDATE` / `DELETE` | **BỊ CHẶN** | Trigger `character_identity_immutable` (V23). |
| `word_revision_examples` | `INSERT` ngoài transaction tạo revision | **BỊ CHẶN** | Trigger `word_example_insert_guard` dùng `pg_current_xact_id()` (V23). |

---

## 4. Kiểm tra Fresh Migration (V1 -> V24) & Upgrade Migration (V20 -> V24)

- **Fresh Migration (V1 -> V24):** Đã được kiểm chứng tự động qua `DatabaseMigrationCompatibilityTest` và toàn bộ các Spring Boot Testcontainers integration tests trên PostgreSQL 17.
- **Upgrade Migration (V20 -> V24):** `CatalogReleaseFoundationMigrationTest.upgradesV20PreservesHistoricalImportAndAllowsOnlyOneOpenDraft()` tạo dữ liệu V20 có `catalog_releases` (`RETIRED`), `content_level_drafts`, `content_import_jobs` (FK tới `draft_id`), `word_revisions`, `release_words`, sau đó migrate lên V24 và xác minh:
  - `closed_at` được gán cho dòng lịch sử đã không còn `DRAFT`.
  - `content_import_jobs.draft_id` giữ nguyên lịch sử FK.
  - Có thể mở đúng 1 draft mới và chặn draft thứ 2.
- **Lưu ý dữ liệu thật HSK1 (T0830):** Chưa có bằng chứng chạy nâng cấp V20 -> V24 trên bản sao dữ liệu thật (504 từ, 504 audio, 300 chữ, 828 liên kết) (`QA08-004`).
- **Lưu ý rollback digest coupling (`QA08-007`):** `JdbcReleaseValidationRepository.candidate()` nối `content_level_drafts` + `levels` (`l.code`, `l.curriculum_id`) thay vì đọc từ `published_level_snapshots` khi kiểm tra rollback, tạo rủi ro hỏng digest nếu `levels.code` hoặc `curriculum_id` thay đổi trong tương lai.
