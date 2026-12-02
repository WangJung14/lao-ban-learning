# 04. Test Cases — Task 05 Independent QA Audit

Trạng thái hợp lệ: `PASS`, `FAIL`, `BLOCKED`, `NOT RUN`.

---

## 1. Database & Migration (Phase 03)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-DB-01 | REQ-05.02-02 | Direct SQL chèn `media_objects` trùng `(format, sha256)` | PostgreSQL 17 migrated V18 | `INSERT INTO media_objects` cùng `(format, sha256)` | Reject bởi unique constraint | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-02 | REQ-05.02-02 | Tạo `media_assets` với `media_type` lệch `media_objects` | `media_objects` là `MP3` (`AUDIO`) | `INSERT media_assets(..., 'IMAGE', ...)` | Reject bởi composite FK `(object_id, media_type)` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-03 | REQ-05.08-01 | Gắn `IMAGE` asset vào slot `AUDIO` ở `word_revision_media` | Asset `IMAGE` đã duyệt | `INSERT word_revision_media(..., 'AUDIO', ...)` | Reject bởi composite FK & trigger | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-04 | REQ-05.08-01 | Gắn `STROKE_DATA` vào `word_revision_media` | Asset `STROKE_DATA` đã duyệt | `INSERT word_revision_media(..., 'IMAGE'/'STROKE_DATA', ...)` | Reject bởi CHECK & FK | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-05 | REQ-05.08-01 | Gắn audio với Pinyin không khớp `word_revisions.pinyin` | Word có `pinyin='xué xí'` | `INSERT` audio với `reading='nǐ hǎo'` | Reject bởi `guard_word_media_insert` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-06 | REQ-05.08-01 | Gắn 2 audio `is_default = true` trên cùng revision | 2 audio assets hợp lệ | 2 `INSERT` cùng `is_default=true` | Reject bởi `word_media_default_audio_idx` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-07 | REQ-05.02-02 | Sửa `provider`, `source_reference`, `provenance` trên `media_assets` | Asset tồn tại | `UPDATE media_assets SET provider='tampered'` | Reject bởi `guard_media_asset` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-08 | REQ-05.02-01 | Sửa `declaration` trên `media_uploads` | Upload tồn tại | `UPDATE media_uploads SET declaration=...` | Reject bởi `guard_media_upload_declaration` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-09 | REQ-05.03-01 | Chuyển trạng thái upload bất hợp lệ (`INITIATED→COMPLETED` / `EXPIRED` sớm) | Upload `INITIATED` chưa hết hạn | `UPDATE media_uploads SET status='COMPLETED'/'EXPIRED'` | Reject bởi `guard_media_upload` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-10 | REQ-05.02-01 | Hoàn tất upload với asset khác provenance hoặc khác `created_by` | Upload `UPLOADED`, asset khác provenance/actor | `UPDATE media_uploads SET status='COMPLETED', asset_id=...` | Reject bởi `guard_media_upload_declaration` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-11 | REQ-05.07-01 | Thêm media vào revision đã commit ở transaction mới | Word rev 1 đã commit | `INSERT word_revision_media` ở tx mới | Reject (`Word revision is sealed or missing`) | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-12 | REQ-05.07-01 | Sửa hoặc xóa `word_revision_media` / `character_revision_media` lịch sử | Link lịch sử tồn tại | `UPDATE` / `DELETE` trực tiếp | Reject bởi `reject_content_revision_mutation` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-13 | REQ-05.06-02 | Khôi phục asset `ARCHIVED` về `READY` | Asset đã `ARCHIVED` | `UPDATE media_assets SET status='READY'` | Reject bởi `guard_media_asset` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-14 | REQ-05.02-01 | Cập nhật trực tiếp `row_version` trên `media_assets` | Asset tồn tại | `UPDATE media_assets SET row_version=999` | Reject bởi `guard_media_asset_version` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-15 | REQ-05.06-02 | Gắn asset `PENDING_REVIEW`, `REJECTED`, `PENDING`, `RESTRICTED`, `ARCHIVED` | 4 asset chưa đủ điều kiện | `INSERT word_revision_media` trong tx mới | Reject bởi `require_linkable_media` | `DataAccessException` | PASS | `MediaDatabaseAuditTest` |
| TC-DB-16 | REQ-05.07-01 | `media_assembly_xid` (`xid8`) với Savepoint rollback, commit & full rollback | PG 17 JDBC Connection | Insert rev, savepoint, fail link, rollback savepoint, insert valid link, commit | Giữ cùng `xid8`, commit thành công; full rollback không còn row | Khớp kỳ vọng | PASS | `MediaDatabaseAuditTest` |
| TC-DB-17 | REQ-05.02-01 | Nâng cấp DB mới → V18, V7 → V18, V16 → V18, V17 → V18 | Testcontainers PG 17 | `Flyway.migrate()` & `validate()` | Đạt V18, bảo toàn dữ liệu & legacy V17 | Khớp kỳ vọng | PASS | `MediaDatabaseAuditTest`, `MediaMigrationTest`, `MediaDeclarationMigrationTest`, `DatabaseMigrationCompatibilityTest` |

---

## 2. API Contract & Swagger (Phase 04)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-API-01 | REQ-05.01-01 | Đối chiếu 16 routes Controller vs `content-management.json` vs Postman | Profile `test` + `media.storage.enabled=true` | `ContentApiContractTest` | Khớp 100% route + method | Khớp tất cả admin routes | PASS | `ContentApiContractTest` |
| TC-API-02 | REQ-05.01-01 | Kiểm tra Swagger runtime `/v3/api-docs` vs `content-management.json` | Local backend `127.0.0.1:8080` | `GET /v3/api-docs` | Đầy đủ `requestBody`, `201`, MIME `/preview`, `nullable: true` cho `altText` | Thiếu `requestBody` `/uploads` & `/content`, thiếu `201`, `/preview` là `*/*`, `altText` thiếu `nullable` | FAIL | `GET http://127.0.0.1:8080/v3/api-docs` (`MEDIA-QA-007`) |
| TC-API-03 | REQ-05.08-01 | Khả năng đọc lại media state của current Word/Character revision sau mất response | Word/Char đã gắn media | `GET /words/{id}`, `GET /words/{id}/revisions/{r}`, `GET /characters/{id}` | Trả `audio`/`images`/`strokeData` hoặc có endpoint `GET .../media` | Không có field media và không có endpoint đọc lại | FAIL | `MediaRevisionCoverageE2EAuditTest` (`MEDIA-QA-002`) |

---

## 3. Media Upload Initialization, Binary & Codec (Phase 05)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-UP-01 | REQ-05.03-01 | Ma trận validation initialization (thiếu field, UUID sai, SHA256 hoa/ngắn, size `0`/`-5`/`max+1`, format sai, khoảng trắng, control char, duplicate JSON key, unknown field, nesting >1000, >64KiB) | Token `ADMIN` | 19 payloads lỗi + >64KiB | `400 Bad Request` (hoặc `413` cho >64KiB) | Đúng 400 / 413 | PASS | `MediaUploadAndCodecAuditTest` |
| TC-UP-02 | REQ-05.03-01 | Provenance chứa `\u0000` (null byte) | Token `ADMIN` | `"provenance":{"note":"a\u0000b"}` | `400 Bad Request` (`MEDIA_INVALID`) | **HTTP 500** (`DataIntegrityViolationException`) | FAIL | `MediaUploadAndCodecAuditTest` (`QA_PROBE_NULL_BYTE_500=true`, `MEDIA-QA-004`) |
| TC-UP-03 | REQ-05.03-01 | Provenance compact ~15.4 KiB (nhiều key ngắn) nở >16384 bytes ở PG `jsonb::text` | Token `ADMIN` | `{"k0":1,...}` (~15,400 bytes) | `400 Bad Request` | **HTTP 500** (`media_upload_declaration_shape`) | FAIL | `MediaUploadAndCodecAuditTest` (`QA_PROBE_JSONB_EXPANSION_500=true`, `MEDIA-QA-004`) |
| TC-UP-04 | REQ-05.03-01 | Idempotency replay, conflict payload, và same key khác ADMIN | Token `ADMIN A`, `ADMIN B` | Cùng key cùng/khác payload | 201 → 200 (replay), 409 (khác payload), 201 (khác ADMIN) | Đúng 201 / 200 / 409 | PASS | `MediaUploadApiTest`, `MediaConcurrencyAuditTest` |
| TC-BIN-01 | REQ-05.04-01 | Positive & Boundary 5 formats (`MP3` 2MiB, `PNG/JPEG/WEBP` 5MiB, `HANZI_WRITER_JSON` 512KiB) | Upload `INITIATED` | File hợp lệ từng định dạng & `maxBytes + 1` | Hợp lệ → `200 UPLOADED`; `+1 byte` → `413` | Đúng 200 / 413 | PASS | `MediaUploadAndCodecAuditTest` |
| TC-BIN-02 | REQ-05.04-01 | Negative: file rỗng, cắt cụt, giả định dạng, sai checksum, `text/plain` | Upload `INITIATED` | 0 bytes, truncated JPEG/WebP, PNG gửi làm JPEG | `422` (bytes) / `415` (`text/plain`) | Đúng 422 / 415 | PASS | `MediaUploadAndCodecAuditTest`, `MediaUploadApiTest` |
| TC-BIN-03 | REQ-05.04-01 | Real FFmpeg MP3: MPEG1 CBR, MPEG1 VBR, MPEG2 (22050Hz), MPEG2.5 (11025Hz), ID3v1+ID3v2 | `ffmpeg.exe` sinh mẫu âm thanh 0.3s | 5 biến thể MP3 thật | `StrictMediaUploadCodec.validate` chấp nhận | Chấp nhận cả 5 biến thể | PASS | `MediaUploadAndCodecAuditTest` |
| TC-BIN-04 | REQ-05.04-01 | Animated WebP (`VP8X` anim flag / `ANIM`) & Decompression bomb (`5000x5000` PNG header) | Codec validator | Animated WebP & bomb PNG | Từ chối (`MediaException`) | Bị từ chối | PASS | `MediaUploadAndCodecAuditTest` |
| TC-BIN-05 | REQ-05.04-01 | PNG/JPEG gắn trailing payload (`<?php...?>`) sau `IEND`/`EOI` & Stroke JSON chứa `<script>alert(1)</script>` | Codec validator | Polyglot PNG/JPEG & XSS Stroke JSON | Nên từ chối `422` | Chấp nhận cả 3 (`ACCEPTED=true`) | FAIL | `MediaUploadAndCodecAuditTest` (`MEDIA-QA-005`) |

---

## 4. Filesystem & Recovery (Phase 06)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-FS-01 | REQ-05.04-01 | Path traversal (`../`), absolute path, storage/staging root là file thường | `LocalMediaStorage` / `LocalMediaStaging` | Key/path độc hại | Từ chối (`IllegalArgumentException`/`IOException`) | Bị từ chối | PASS | `MediaStorageRecoveryAuditTest` |
| TC-FS-02 | REQ-05.04-01 | Windows NTFS Junction (`mklink /J`) tại thư mục con của `storageRoot` | Windows 11 NTFS | `storageRoot\audio -> outside` | Ném `IOException`, không ghi ra `outside` | **Ghi thành công ra `outside`** (`BYPASSED=true`) | FAIL | `MediaStorageRecoveryAuditTest` (`MEDIA-QA-003`) |
| TC-FS-03 | REQ-05.05-01 | Mất staging file trước `complete`, sau đó retry `PUT /content` và `POST /complete` | Upload `UPLOADED` bị xóa staging | Xóa staging → `POST /complete` → `PUT /content` → `POST /complete` | `503` (không lộ path) → giữ `UPLOADED` → recover `200 COMPLETED` | Khớp kỳ vọng | PASS | `MediaStorageRecoveryAuditTest` |
| TC-FS-04 | REQ-05.05-01 | DB / Audit fail sau `storage.store(...)`, sau đó retry `complete` | Spy lỗi `JdbcMediaRepository.complete` & `JdbcAuditRepository.append` | `POST /complete` lỗi → retry `POST /complete` | Rollback DB, giữ file final, retry tái sử dụng file không tạo trùng object/asset | Khớp kỳ vọng | PASS | `MediaUploadApiTest`, `MediaStorageRecoveryAuditTest` |
| TC-FS-05 | REQ-05.05-01 | File final đã tồn tại bị hỏng trước khi upload mới hoặc hỏng trước khi `preview` | File trên đĩa bị ghi đè sai bytes | `complete` / `GET /preview` | `503`, không ghi đè file hỏng, không lộ path | Khớp kỳ vọng | PASS | `MediaStorageRecoveryAuditTest`, `LocalMediaStorageTest` |
| TC-FS-06 | REQ-05.03-02 | Upload hết hạn (`expires_at <= now`) gọi `complete` (`409`), sau đó gọi `GET` dọn staging | Upload có `expires_at` đã qua | `POST /complete` → `GET /uploads/{id}` | `409` → `200 EXPIRED` + xóa staging | Khớp kỳ vọng | PASS | `MediaStorageRecoveryAuditTest` |
| TC-FS-07 | REQ-05.05-01 | Tự động dọn staging/orphan khi không có request `GET` sau hết hạn | Background scheduler check | Kiểm tra code | Có scheduler/GC dọn rác | Không có scheduler/GC | FAIL | Code inspection (`MEDIA-QA-008`) |

---

## 5. Security & RBAC (Phase 07)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-SEC-01 | REQ-05.01-01 | Ma trận 16 endpoints x Guest (`null`), Tampered JWT, `USER`, Demoted `ADMIN→USER`, Suspended `ADMIN` | 5 loại tài khoản & JWT thật | Gọi toàn bộ 16 API | Guest/Tampered → `401`; `USER` → `403`; Demoted/Suspended → `401`/`403` | Đúng trên toàn bộ 16 API | PASS | `MediaSecurityAuditTest` |
| TC-SEC-02 | REQ-05.03-02 | IDOR: `ADMIN B` truy cập `GET`/`PUT /content`/`POST /complete` upload của `ADMIN A` | Upload thuộc `ADMIN A` | Token `ADMIN B` | `404 Not Found` trên cả 3 API | Đúng `404` | PASS | `MediaSecurityAuditTest` |
| TC-SEC-03 | REQ-05.06-01 | Security headers trên `GET /media/{id}/preview` & SQLi probe trên `GET /media?sha256=...` | Asset `READY` | `GET /preview`; `?sha256=' OR 1=1--` | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`; SQLi → `400` không lộ SQL | Khớp kỳ vọng | PASS | `MediaSecurityAuditTest` |

---

## 6. Concurrency & Transaction (Phase 08)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-CON-01 | REQ-05.03-01 | 4 luồng đồng thời `POST /media/uploads` cùng `Idempotency-Key` (cùng payload & khác payload) | `CountDownLatch` | 4 threads cùng key; 2 threads khác decl | `(201, 200, 200, 200)` cùng UUID; `(201, 409)` | Khớp kỳ vọng | PASS | `MediaConcurrencyAuditTest` |
| TC-CON-02 | REQ-05.05-01 | 3 luồng `PUT /content` & 4 luồng `POST /complete` cùng upload; 2 upload khác ADMIN cùng file `complete` đồng thời | `CountDownLatch` | Multi-thread stage/complete | Same upload → cùng 1 `assetId`; 2 upload cùng bytes → 1 `media_objects`, 2 `media_assets` | Khớp kỳ vọng | PASS | `MediaConcurrencyAuditTest` |
| TC-CON-03 | REQ-05.06-02 | Concurrent `review` vs `review`, `review` vs `rights`, `review` vs `archive` cùng `expectedRowVersion` | `rowVersion=1` | 2 threads mỗi cặp | Chính xác `200` + `409`, `rowVersion=2` | Khớp kỳ vọng | PASS | `MediaConcurrencyAuditTest` |
| TC-CON-04 | REQ-05.06-01 | Concurrent `preview` + `archive` | Asset `READY` | 2 threads | `preview` `200`/`409`, `archive` `200`, không 500 | Khớp kỳ vọng | PASS | `MediaConcurrencyAuditTest` |
| TC-CON-05 | REQ-05.08-01 | Concurrent `PUT /audio` x2, `PATCH /word` + `PUT /audio`, `archive` + `PUT /audio`, `PUT /audio` + `restore`, `PATCH /char` + `PUT /word/characters` | Word/Char tồn tại | 2 threads mỗi kịch bản | Không deadlock, không lost update, `200` + `409` (hoặc `200+200` cho char+link) | Khớp kỳ vọng | PASS | `MediaConcurrencyAuditTest` |

---

## 7. Asset Lifecycle, Revision Integration, Coverage, Performance & Regression (Phase 09–13)

| Test ID | Requirement | Scenario | Preconditions | Input | Expected | Actual | Status | Evidence |
|---|---|---|---|---|---|---|---|---|
| TC-REV-01 | REQ-05.07-01 | Word revision matrix (tạo, multi audio, images, sửa meaning/examples/topics, xóa audio giữ image, đổi traditional/pinyin bỏ media, restore lọc asset rejected/archived, history bất biến) | Draft + assets duyệt | Chuỗi API calls | Bảo toàn/loại bỏ media đúng quy tắc, lịch sử bất biến | Khớp kỳ vọng | PASS | `MediaRevisionCoverageE2EAuditTest`, `MediaUploadApiTest` |
| TC-REV-02 | REQ-05.09-01 | Character revision matrix (đa âm, xóa 1 âm giữ âm còn lại, đổi `strokeCount` bỏ stroke giữ audio, word ghim char rev cũ khi char lên rev mới) | Multi-reading char + words | Chuỗi API calls | Word vẫn ghim char rev 3 trong khi word2 ghim char rev 5 | Khớp kỳ vọng | PASS | `MediaRevisionCoverageE2EAuditTest` |
| TC-COV-01 | REQ-05.10-01 | Coverage matrix (draft rỗng, multi-audio, MANUAL default vs NATIVE/TTS disjoint, 4 distinct char revisions, archive/reject giảm coverage, wrong level) | Draft với 2 từ + 4 char revs | `GET /media-coverage` | Số đếm khớp 100% tính toán độc lập | Khớp kỳ vọng | PASS | `MediaRevisionCoverageE2EAuditTest` |
| TC-PERF-01 | REQ-05.10-01 | Benchmark 504 từ + `EXPLAIN (ANALYZE, BUFFERS)` cho `coverage` & `references` | 504 từ trong PG 17 | `repository.coverage` & `EXPLAIN ANALYZE` | Nhanh và dùng index tối ưu không `Nested Loop` thừa | 26ms/29ms nhưng `CTE wm` dùng `Nested Loop` loại **260,064 dòng** | FAIL | `MediaRevisionCoverageE2EAuditTest` (`MEDIA-QA-009`) |
| TC-REG-01 | Regression | `cd backend && mvn -B verify` trên commit `2aebfdd` gốc | Unmodified `2aebfdd` | `mvn -B verify` | Build & test pass 100% | **Lỗi biên dịch** `VocabularyServiceTest.java:13` | FAIL | `mvn -B verify` log (`MEDIA-QA-001`) |
| TC-REG-02 | Regression | Toàn bộ 29 test suites backend còn lại + 6 QA suites (tạm tách `VocabularyServiceTest.java`) | `VocabularyServiceTest.java` tạm tách | `mvn -B verify` | Toàn bộ pass | `124/124` tests run pass (`106` existing + `18` QA audit methods) | PASS | `05_TEST_EXECUTION_REPORT.md` |
| TC-REG-03 | Regression | Python `data-pipeline`: `ruff check`, `ruff format --check`, `unittest` | `.venv` Python 3.14.2 | 3 lệnh kiểm tra | 0 lint error, 64/64 tests OK | All checks passed, 60 formatted, 64 tests OK | PASS | Output `task-30` |
| TC-SMOKE-01 | E2E | Chạy `smoke_media_upload.py` / `smoke_media_integration.py` trực tiếp lên local DB | Local DB đang chạy | — | — | Chủ động không chạy ghi dữ liệu test vào DB local thật (theo quy tắc bảo toàn DB local); E2E đầy đủ với real FFmpeg MP3 đã chạy trên Testcontainers | NOT RUN (local DB) / PASS (Testcontainers E2E) | `MediaRevisionCoverageE2EAuditTest` |
