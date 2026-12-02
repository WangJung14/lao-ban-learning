# 03. Test Plan — Task 05 (Local Media API & Content Integration)

## 1. Mục tiêu và Phạm vi
Kế hoạch kiểm thử độc lập cho **Task 05 (Subtasks 05.01 – 05.10)** trên nhánh `feature/backend-media-integration` (commit `2aebfdd`), nhằm xác minh độ tin cậy, bảo mật, tính toàn vẹn dữ liệu, khả năng chịu tải đồng thời và mức độ sẵn sàng trước khi bước vào **Task 06 — Hybrid Audio Import Pipeline** (tiếp nhận 504+ file audio thật).

### Phạm vi kiểm thử
- **Database (PostgreSQL 17, Flyway V17–V18)**: Constraints, composite FKs, triggers, `xid8` assembly marker, `row_version`, legacy V17 compatibility, upgrade V16/V17 → V18.
- **API Contract (16 Admin Endpoints)**: Mapping, DTO, HTTP status, error envelope, OpenAPI, Swagger `/v3/api-docs`, Postman collection.
- **Upload & Content Validation**: Initialization validation, idempotency, bounded streaming, MP3 (MPEG1/2/2.5, CBR/VBR, ID3, FFmpeg thực tế), PNG/JPEG/WebP, Hanzi Writer JSON.
- **Filesystem & Recovery**: `LocalMediaStorage`, `LocalMediaStaging`, hard-link immutability, path traversal, Windows NTFS Junction, mất staging, lỗi DB/Audit sau khi ghi file, file hỏng trên đĩa.
- **Security & RBAC**: Guest, USER, ADMIN A/B (IDOR), Demoted ADMIN, Suspended ADMIN, tampered JWT, SQLi, path leakage, cache/sniff headers.
- **Concurrency & Transaction**: Multi-threaded race conditions thực tế trên Upload, Asset lifecycle, và Content/Media Revision assembly.
- **Revision Integration & Media Coverage**: Toàn bộ 17 kịch bản Word Revision, Character Revision (đa âm, pinned revision), và 13 kịch bản Media Coverage.
- **Performance & Scalability**: Benchmark & `EXPLAIN (ANALYZE, BUFFERS)` với 504 từ trong Testcontainers PostgreSQL và phân tích mở rộng lên 10k–100k từ.
- **Regression**: Toàn bộ backend test suite (`Identity`, `Catalog`, `Content`, `Ingestion`, `Audit`, `ArchUnit`) và Python `data-pipeline` (`ruff` + 64 `unittest`).

---

## 2. Môi trường kiểm thử & Dữ liệu
- **Môi trường test cô lập (không đụng DB local có dữ liệu thật)**:
  - PostgreSQL 17-alpine qua Testcontainers (cô lập mỗi test suite).
  - Thư mục storage tạm qua `Files.createTempDirectory` / `@TempDir` (dọn dẹp trong `@AfterAll`).
  - Backend Spring Boot 3.5.16, Java 21.0.10, Maven 3.9.11.
  - FFmpeg local (`ffmpeg.exe`) để sinh audio MP3 tổng hợp giải mã được phục vụ test.
- **Kiểm tra read-only trên local backend** (`http://127.0.0.1:8080`): chỉ truy vấn `/actuator/health`, `/api/v1/status`, `/v3/api-docs` — **không** ghi dữ liệu test vào DB local hoặc chạy script smoke làm biến đổi DB đang chạy.
- **Tuyệt đối không** sử dụng 504 audio thật hoặc dữ liệu Hanzii/người dùng thật cho các bài kiểm thử phá hoại.

---

## 3. Chiến lược kiểm thử bổ sung (Automated QA Suites)
Ngoài việc chạy toàn bộ test hiện có, bổ sung 6 bộ test tự động mới đặt tại `backend/src/test/java/com/laoban/media/qa/`:
1. `MediaDatabaseAuditTest`: 15 tình huống thao tác SQL trực tiếp vượt qua Service + `xid8` savepoint/rollback/commit + fresh migration.
2. `MediaUploadAndCodecAuditTest`: Initialization validation matrix, provenance null-byte & JSONB expansion probes, 5 formats positive/negative/boundary, FFmpeg MP3 variants, polyglot PNG/JPEG, decompression bomb, stroke XSS probe.
3. `MediaStorageRecoveryAuditTest`: Path traversal, non-directory root, Windows Junction probe, missing staging recovery, audit-failure DB rollback recovery, corrupted final file protection, expired upload cleanup.
4. `MediaSecurityAuditTest`: Ma trận RBAC trên đủ 16 API với 6 loại tài khoản/trạng thái + IDOR + SQLi + security headers.
5. `MediaConcurrencyAuditTest`: Kiểm thử đa luồng (`CountDownLatch` + `ExecutorService` 2–4 luồng) cho 15 kịch bản race condition & lock ordering.
6. `MediaRevisionCoverageE2EAuditTest`: Tích hợp Word/Character revision, pinned revision, 13 trường hợp coverage, E2E với FFmpeg MP3, và benchmark 504 từ kèm `EXPLAIN (ANALYZE, BUFFERS)`.

---

## 4. Tiêu chí nghiệm thu (Acceptance Gate)
Chỉ kết luận **GO FOR TASK 06** khi không còn bug Critical/High chưa xử lý, không còn blocker cho Task 06, `mvn -B verify` và CI xanh 100% trên đúng commit được nghiệm thu, toàn bộ 16 API + Security + Concurrency + Recovery + Revision integrity đạt chuẩn.
