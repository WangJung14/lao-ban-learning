# 05. Test Execution Report — Task 05

## 1. Thông tin môi trường & Phiên bản kiểm thử
- **Repository:** `https://github.com/WangJung14/lao-ban-learning`
- **Branch:** `feature/backend-media-integration`
- **Commit SHA:** `2aebfdd9e12b7fefe00a3126e3aa3bf1f7964b29`
- **Merge base (`develop`):** `d0ed38c7d251e05f28e97ce908c5749c0174fe04`
- **OS / Runtime:** Windows 11 (`10.0`, amd64), Java `21.0.10` (Eclipse Adoptium via Maven `3.9.11`), Python `3.14.2` (`data-pipeline/.venv`), Docker Desktop `28.4.0`, PostgreSQL `17-alpine` (Testcontainers), `ffmpeg.exe`.
- **Running Local Backend (read-only check):** `http://127.0.0.1:8080` (`UP`, kiểm tra read-only `/api/v1/status` và `/v3/api-docs`).

---

## 2. Nhật ký thực thi các lệnh kiểm thử

### 2.1. Baseline `mvn -B verify` trên commit gốc `2aebfdd` (UNMODIFIED)
- **Command:** `cd d:\Lao-Ban-Learning\backend; mvn -B verify`
- **Exit Code:** `1` (`BUILD FAILURE`)
- **Kết quả:** Thất bại ngay tại `maven-compiler-plugin:3.14.1:testCompile`:
  `D:/Lao-Ban-Learning/backend/src/test/java/com/laoban/content/VocabularyServiceTest.java:[13,21] constructor VocabularyServiceImpl in class com.laoban.content.application.service.VocabularyServiceImpl cannot be applied to given types; required: ...,RevisionMediaInheritance; found: 4 args`.
- **Kết luận:** **FAIL** (`MEDIA-QA-001` — Blocker CI/CD).

### 2.2. Backend Full Test Suite + 6 QA Audit Suites (tạm tách `VocabularyServiceTest.java` khi chạy)
*(Lưu ý minh bạch: Tạm thời di chuyển `VocabularyServiceTest.java` ra ngoài chỉ trong lúc chạy `mvn -B verify` để đánh giá toàn bộ 29 test suites còn lại và 6 QA suites mới; ngay sau đó đã khôi phục nguyên trạng `VocabularyServiceTest.java` bằng `finally` để không che giấu lỗi.)*
- **Command:** `Move-Item VocabularyServiceTest.java ...; try { mvn -B verify } finally { Move-Item ... }`
- **Exit Code:** `0` (`BUILD SUCCESS`, thời gian: `06:15 min`)
- **Tổng hợp JUnit:** **124 tests run, 0 failures, 0 errors, 0 skipped**
  - **29 existing backend suites (106 tests):**
    - `ModuleArchitectureTest`: 7/7
    - `Catalog` (`SearchNormalizerTest` 2, `CatalogSearchTest` 2, `CatalogProductionTest` 1, `CatalogTest` 7): 12/12
    - `Content` (`ContentDomainTest` 2, `ContentRulesTest` 1, `ContentApiContractTest` 1, `ContentManagementConcurrencyTest` 3, `ContentManagementTest` 19): 26/26
    - `Foundation & Migration` (`FoundationTest` 2, `DatabaseMigrationCompatibilityTest` 1): 3/3
    - `Identity` (`LoginServiceTest` 2, `IdentityDomainTest` 4, `IdentityCryptoTest` 3, `IdentityAccountDeletionTest` 1, `IdentityLoginTest` 7, `IdentityMailpitTest` 1, `IdentityPasswordChangeTest` 1, `IdentityPasswordResetTest` 3, `IdentityRegistrationTest` 8): 30/30
    - `Media` (`JdbcMediaRepositoryTest` 5, `LocalMediaStorageTest` 4, `MediaDeclarationMigrationTest` 1, `MediaDomainRulesTest` 3, `MediaDraftContractTest` 1, `MediaMigrationTest` 7, `MediaUploadApiTest` 4, `MediaUploadCodecTest` 3): 28/28
  - **6 new QA Audit suites (`com.laoban.media.qa.*`, 18 test methods):**
    - `MediaConcurrencyAuditTest`: 3/3 (tất cả 15 kịch bản multi-thread pass)
    - `MediaDatabaseAuditTest`: 3/3 (15 SQL negative guards + `xid8` savepoint/rollback + fresh migration pass)
    - `MediaRevisionCoverageE2EAuditTest`: 2/2 (tích hợp word/char revision, pinned revision, coverage, E2E với FFmpeg MP3, benchmark 504 từ: `coverage=34ms`, `references=6ms`)
    - `MediaSecurityAuditTest`: 1/1 (16 endpoints RBAC, IDOR 404, demoted/suspended JWT, SQLi, security headers pass)
    - `MediaStorageRecoveryAuditTest`: 5/5 (xác nhận recovery & **chứng minh bug Windows Junction**: `QA_PROBE_WINDOWS_JUNCTION_BYPASSED=true`)
    - `MediaUploadAndCodecAuditTest`: 4/4 (xác nhận validation matrix, 5 formats, FFmpeg MP3 variants & **chứng minh bug**: `QA_PROBE_NULL_BYTE_500=true`, `QA_PROBE_JSONB_EXPANSION_500=true`, `QA_PROBE_PNG_TRAILING_ACCEPTED=true`, `QA_PROBE_JPEG_TRAILING_ACCEPTED=true`, `QA_PROBE_STROKE_NON_SVG_ACCEPTED=true`)

### 2.3. Python `data-pipeline` Regression
- **Command:** `cd d:\Lao-Ban-Learning\data-pipeline; .\.venv\Scripts\python.exe -m ruff check .; .\.venv\Scripts\python.exe -m ruff format --check .; .\.venv\Scripts\python.exe -m unittest discover -s tests -v`
- **Exit Code:** `0`
- **Kết quả:**
  - `ruff check`: `All checks passed!`
  - `ruff format --check`: `60 files already formatted`
  - `unittest`: `Ran 64 tests in 5.626s — OK`
- *(Lưu ý môi trường: `python` mặc định ngoài `.venv` không cài `ruff` và `laoban_pipeline`; phải chạy qua `.venv`.)*

### 2.4. Read-only Check trên Local Backend (`127.0.0.1:8080`) & Smoke Scripts
- `GET http://127.0.0.1:8080/api/v1/status` → `200 UP`.
- `GET http://127.0.0.1:8080/v3/api-docs` → xác nhận đủ 16 endpoints nhưng phát hiện sai lệch Swagger schema (`MEDIA-QA-007`).
- `smoke_media_upload.py` và `smoke_media_integration.py` trên local PostgreSQL: **NOT RUN** có chủ đích nhằm tuân thủ quy tắc không ghi dữ liệu test vào local DB đang sử dụng; toàn bộ luồng E2E đã được kiểm thử đầy đủ hơn trên Testcontainers PostgreSQL 17 kèm real FFmpeg MP3.

---

## 3. Tổng hợp kết quả Test Cases (theo `04_TEST_CASES.md`)
- **Tổng số Test Cases trong `04_TEST_CASES.md`:** **42**
- **PASS:** **32**
- **FAIL:** **9** (`TC-API-02`, `TC-API-03`, `TC-UP-02`, `TC-UP-03`, `TC-BIN-05`, `TC-FS-02`, `TC-FS-07`, `TC-PERF-01`, `TC-REG-01`)
- **BLOCKED:** **0**
- **NOT RUN:** **1** (`TC-SMOKE-01` chạy lên local DB thật — đã thay thế bằng E2E trên Testcontainers)
