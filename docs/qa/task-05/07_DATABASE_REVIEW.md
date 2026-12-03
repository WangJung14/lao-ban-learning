# 07. Database Review — Task 05 (PostgreSQL 17, V17–V18)

## 1. Phạm vi đánh giá
- Phân tích chi tiết các migration [V17__media_management.sql](file:///d:/Lao-Ban-Learning/backend/src/main/resources/db/migration/V17__media_management.sql) và [V18__media_upload_declaration.sql](file:///d:/Lao-Ban-Learning/backend/src/main/resources/db/migration/V18__media_upload_declaration.sql) cùng các bảng liên quan (`word_revisions`, `character_revisions`, `release_words`, `word_character_links`, `word_source_mappings`, `content_audit_logs`).
- Kiểm chứng trực tiếp bằng [MediaDatabaseAuditTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/qa/MediaDatabaseAuditTest.java), [MediaMigrationTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/MediaMigrationTest.java), [MediaDeclarationMigrationTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/MediaDeclarationMigrationTest.java), và [DatabaseMigrationCompatibilityTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/DatabaseMigrationCompatibilityTest.java) trên PostgreSQL 17.

---

## 2. Đánh giá thiết kế 5 bảng Media

| Bảng | PK / Unique / Partial Unique Index | FK & Composite FK | Check Constraints & Generated Columns | Triggers & Immutability |
|---|---|---|---|---|
| `media_objects` | PK `id`; `UNIQUE(format, sha256)`; `UNIQUE(storage_key)`; `UNIQUE(id, media_type)` | — | `media_max_bytes(format)`; `sha256 ~ '^[0-9a-f]{64}$'`; `size_bytes BETWEEN 1 AND media_max_bytes(format)`; `storage_type = 'LOCAL'`; generated `media_type` & `storage_key` | `media_object_immutable` (`BEFORE UPDATE OR DELETE`) chặn sửa/xóa vĩnh viễn. |
| `media_assets` | PK `id`; `UNIQUE(id, media_type)`; idx `object_id`, `(status, review_status, rights_status, created_at, id)` | Composite FK `(object_id, media_type)` → `media_objects(id, media_type)`; FKs tới `identity_users` cho creator/reviewer/rights/archiver | `source_type IN (...)`; cấm `NATIVE`/`TTS` cho non-`AUDIO`; kiểm tra đồng bộ actor/time/reason với trạng thái; `row_version > 0` (V18) | `media_asset_guard`: bắt buộc khởi tạo `READY/PENDING_REVIEW/PENDING`, bất biến identity & provenance, terminal `ARCHIVED`. `media_asset_version_guard` (V18): tự tăng `row_version`, cấm sửa trực tiếp. |
| `media_uploads` | PK `id`; `UNIQUE(created_by, idempotency_key)`; partial idx expiry `(expires_at, id)` & `asset_id` | `created_by` → `identity_users`, `asset_id` → `media_assets` | State-timestamp invariants (`INITIATED`, `UPLOADED`, `COMPLETED`, `FAILED`, `EXPIRED`); `media_upload_declaration_shape` (V18): kiểm tra 5 key bắt buộc & `octet_length((declaration->'provenance')::text) <= 16384` | `guard_media_upload`: chặn DELETE, declaration bất biến, ma trận chuyển trạng thái, kiểm tra `asset` khớp `format/sha256/size`. `guard_media_upload_declaration` (V18): khóa legacy V17 (`declaration IS NULL`), kiểm tra provenance + `created_by` khi `COMPLETED`. |
| `word_revision_media` | PK `id`; `UNIQUE(word_id, revision_no, asset_id)`; partial unique `default_audio_idx` & `image_position_idx`; idx `asset_id` | Composite FK `(word_id, revision_no)` → `word_revisions`; Composite FK `(asset_id, media_type)` → `media_assets` | `AUDIO` có `reading`, `locale` (BCP-47 regex), `position IS NULL`; `IMAGE` có `position >= 0`, `NOT is_default` | `word_media_insert_guard`: kiểm tra `media_assembly_xid = pg_current_xact_id()`, khớp `pinyin`, gọi `require_linkable_media` (`FOR SHARE`). `word_media_immutable`: cấm `UPDATE`/`DELETE`. |
| `character_revision_media` | PK `id`; partial unique `audio_asset_idx`, `default_audio_idx`, `stroke_idx`; idx `(character_id, revision_no)`, `asset_id` | Composite FK `(character_id, revision_no)` → `character_revisions`; Composite FK `(asset_id, media_type)` → `media_assets` | `AUDIO` có `reading`, `locale`; `STROKE_DATA` có `stroke_version`, `NOT is_default` | `character_media_insert_guard`: kiểm tra `media_assembly_xid = pg_current_xact_id()`, `reading` tồn tại trong `readings` JSONB, gọi `require_linkable_media`. `character_media_immutable`: cấm `UPDATE`/`DELETE`. |

---

## 3. Kiểm thử 15 tình huống Bypass Application Service (Direct SQL)
Tất cả 15 tình huống thao tác trực tiếp bằng SQL trong `MediaDatabaseAuditTest` đều bị PostgreSQL từ chối chính xác (`DataAccessException`):
1. Trùng `(format, sha256)` trên `media_objects` → **REJECTED** (Unique constraint).
2. `media_assets.media_type` không khớp `media_objects` → **REJECTED** (Composite FK).
3. Gắn asset `IMAGE` vào slot `AUDIO` → **REJECTED** (Composite FK + `require_linkable_media`).
4. Gắn `STROKE_DATA` vào `word_revision_media` → **REJECTED** (`CHECK media_type IN ('AUDIO','IMAGE')`).
5. Gắn audio sai Pinyin so với `word_revisions.pinyin` → **REJECTED** (`guard_word_media_insert`).
6. Nhiều audio `is_default = true` trên cùng revision → **REJECTED** (`word_media_default_audio_idx` / `character_media_default_audio_idx`).
7. Sửa `provider`/`source_reference`/`provenance` trên `media_assets` → **REJECTED** (`guard_media_asset`).
8. Sửa `declaration` trên `media_uploads` → **REJECTED** (`guard_media_upload_declaration`).
9. Chuyển upload state không hợp lệ (`INITIATED→COMPLETED`, `INITIATED→EXPIRED` trước hạn) → **REJECTED** (`guard_media_upload`).
10. Hoàn tất upload với asset khác provenance hoặc khác `created_by` → **REJECTED** (`guard_media_upload_declaration`).
11. Thêm media vào revision đã commit ở transaction mới → **REJECTED** (`guard_word_media_insert`: `Word revision is sealed or missing`).
12. Sửa hoặc xóa `word_revision_media` / `character_revision_media` lịch sử → **REJECTED** (`reject_content_revision_mutation`).
13. Khôi phục asset `ARCHIVED` về `READY` → **REJECTED** (`guard_media_asset`).
14. Cập nhật trực tiếp `row_version` → **REJECTED** (`guard_media_asset_version`).
15. Gắn asset `PENDING_REVIEW` / `REJECTED` / `PENDING` rights / `RESTRICTED` / `ARCHIVED` → **REJECTED** (`require_linkable_media`).

---

## 4. Đánh giá cơ chế `media_assembly_xid` (`xid8`)
- Trigger `BEFORE INSERT` trên `word_revisions` và `character_revisions` gán `NEW.media_assembly_xid := pg_current_xact_id()`.
- **Trong cùng transaction**: `insertWordLink` đọc lại `media_assembly_xid` trùng khớp `pg_current_xact_id()` → cho phép gắn link.
- **Savepoint & Subtransaction**: Đã kiểm chứng thực tế bằng JDBC `Connection.setSavepoint()` — khi một lệnh `INSERT` media lỗi và rollback về savepoint, `pg_current_xact_id()` vẫn giữ nguyên XID của top-level transaction nên các `INSERT` media hợp lệ tiếp theo vẫn thành công; nếu cả transaction rollback thì toàn bộ `word_revisions` + `word_revision_media` đều sạch.
- **Sau khi commit**: Bất kỳ transaction mới nào đều có `pg_current_xact_id()` lớn hơn nên không thể chèn thêm media vào revision cũ (`Word revision is sealed or missing`). Các revision từ V1–V16 có `media_assembly_xid IS NULL` cũng bị niêm phong vĩnh viễn (`NULL IS DISTINCT FROM <xid8>` là `true`).

---

## 5. Kiểm tra khả năng nâng cấp Migration
- **Database mới → V18**: PASS (`MediaDatabaseAuditTest`).
- **V7 → V18**: PASS (`DatabaseMigrationCompatibilityTest`).
- **V16 → V18**: PASS (`MediaMigrationTest`).
- **V17 → V18**: PASS (`MediaDeclarationMigrationTest`, giữ nguyên row V17 `declaration IS NULL`, chặn tiến triển legacy upload chưa có declaration).

## 6. Điểm cần lưu ý ở tầng DB / Persistence
- **Chênh lệch kích thước JSONB provenance (`MEDIA-QA-004`)**: `V18` kiểm tra `octet_length((declaration->'provenance')::text) <= 16384`. PostgreSQL format `jsonb::text` có khoảng trắng nên lớn hơn chuỗi compact từ Jackson (`StrictMediaUploadCodec` chỉ kiểm tra `<= 16000`).
- **Query plan ở `JdbcMediaRepository.coverage` (`MEDIA-QA-009`)**: cần tối ưu CTE để tránh `Nested Loop` loại bỏ hàng trăm nghìn dòng khi bảng lớn.
