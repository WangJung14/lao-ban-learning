# 10. Automated Test Execution Results

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Ngày thực thi độc lập:** `2026-12-04`
- **Môi trường thực thi thực tế:**
  - **OS:** Windows 11 (`amd64`, version `10.0`)
  - **Maven / JDK:** Apache Maven `3.9.11`, Eclipse Adoptium Java `21.0.10` *(ghi chú: `java` mặc định trên PATH là JDK 1.8.0_401, nhưng Maven chạy trên JDK 21.0.10 qua `JAVA_HOME`)*
  - **Python:** Python `3.14.2` (Data Pipeline `.venv`)
  - **Docker:** Docker Desktop `4.47.0` / Engine `28.4.0` (Testcontainers `1.21.4`, `postgres:17-alpine`)
- **Lưu ý:** Toàn bộ số liệu dưới đây là **kết quả thực thi trực tiếp** của Agent trên đúng HEAD `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`, không sao chép từ CI lịch sử. Không có JaCoCo report trong project nên không tự đưa ra con số Code Coverage.

---

## 1. Backend: `mvn -B clean verify`

- **Lệnh thực thi:** `cd D:\Lao-Ban-Learning\backend; mvn -B clean verify`
- **Kết quả tổng hợp:** **BUILD SUCCESS** (Total time: `07:18 min`)
- **Tổng số tests (trích xuất trực tiếp từ `backend/target/surefire-reports/TEST-*.xml`):**
  - **Tests run:** `151`
  - **Passed:** `151`
  - **Failures:** `0`
  - **Errors:** `0`
  - **Skipped:** `0`

### Điểm nổi bật trên môi trường Windows:
- Trên GitHub Actions (Linux `ubuntu-latest`), có 1 test bị skip là `MediaStorageRecoveryAuditTest.blocksWindowsJunctionInStorageOrStagingDirectory(Path)`.
- Khi thực thi trực tiếp trên **Windows 11**, bài test này **ĐÃ ĐƯỢC THỰC THI VÀ PASS (`0.222s`)**, đưa số test bị skip về **0**!
- Bài test trọng tâm Task 08 `MediaUploadApiTest.managedPublishDictionaryMediaRollbackAndRevocation` **ĐÃ ĐƯỢC THỰC THI VÀ PASS (`8.472s`)**.

### Chi tiết từng Test Class (39 suites):

| Test Class | Tests | Failures | Errors | Skipped | Time (s) |
|---|---:|---:|---:|---:|---:|
| `com.laoban.CatalogProductionTest` | 1 | 0 | 0 | 0 | 32.036 |
| `com.laoban.CatalogReleaseFoundationMigrationTest` | 1 | 0 | 0 | 0 | 8.461 |
| `com.laoban.CatalogTest` | 7 | 0 | 0 | 0 | 10.294 |
| `com.laoban.ContentApiContractTest` | 3 | 0 | 0 | 0 | 13.619 |
| `com.laoban.ContentManagementConcurrencyTest` | 3 | 0 | 0 | 0 | 15.260 |
| `com.laoban.ContentManagementTest` | 20 | 0 | 0 | 0 | 37.358 |
| `com.laoban.DatabaseMigrationCompatibilityTest` | 2 | 0 | 0 | 0 | 15.640 |
| `com.laoban.FoundationTest` | 2 | 0 | 0 | 0 | 8.545 |
| `com.laoban.IdentityAccountDeletionTest` | 1 | 0 | 0 | 0 | 12.716 |
| `com.laoban.IdentityLoginTest` | 7 | 0 | 0 | 0 | 17.718 |
| `com.laoban.IdentityMailpitTest` | 1 | 0 | 0 | 0 | 12.974 |
| `com.laoban.IdentityPasswordChangeTest` | 1 | 0 | 0 | 0 | 13.000 |
| `com.laoban.IdentityPasswordResetTest` | 3 | 0 | 0 | 0 | 12.127 |
| `com.laoban.IdentityRegistrationTest` | 8 | 0 | 0 | 0 | 13.555 |
| `com.laoban.architecture.ModuleArchitectureTest` | 10 | 0 | 0 | 0 | 0.335 |
| `com.laoban.catalog.application.SearchNormalizerTest` | 2 | 0 | 0 | 0 | 0.033 |
| `com.laoban.catalog.domain.CatalogSearchTest` | 2 | 0 | 0 | 0 | 0.034 |
| `com.laoban.catalog.domain.DictionaryRankingTest` | 3 | 0 | 0 | 0 | 0.053 |
| `com.laoban.content.ContentDomainTest` | 2 | 0 | 0 | 0 | 0.072 |
| `com.laoban.content.ContentRulesTest` | 1 | 0 | 0 | 0 | 0.005 |
| `com.laoban.content.VocabularyServiceTest` | 1 | 0 | 0 | 0 | 0.984 |
| `com.laoban.identity.IdentityCryptoTest` | 3 | 0 | 0 | 0 | 0.006 |
| `com.laoban.identity.application.LoginServiceTest` | 2 | 0 | 0 | 0 | 0.580 |
| `com.laoban.identity.domain.IdentityDomainTest` | 4 | 0 | 0 | 0 | 0.008 |
| `com.laoban.media.JdbcMediaRepositoryTest` | 7 | 0 | 0 | 0 | 9.165 |
| `com.laoban.media.LocalMediaStorageTest` | 4 | 0 | 0 | 0 | 0.377 |
| `com.laoban.media.MediaDeclarationMigrationTest` | 1 | 0 | 0 | 0 | 7.428 |
| `com.laoban.media.MediaDomainRulesTest` | 3 | 0 | 0 | 0 | 0.006 |
| `com.laoban.media.MediaDraftContractTest` | 1 | 0 | 0 | 0 | 0.037 |
| `com.laoban.media.MediaMigrationTest` | 7 | 0 | 0 | 0 | 12.926 |
| `com.laoban.media.MediaUploadApiTest` | 5 | 0 | 0 | 0 | 26.202 |
| `com.laoban.media.MediaUploadCodecTest` | 5 | 0 | 0 | 0 | 0.084 |
| `com.laoban.media.qa.MediaConcurrencyAuditTest` | 3 | 0 | 0 | 0 | 18.987 |
| `com.laoban.media.qa.MediaDatabaseAuditTest` | 3 | 0 | 0 | 0 | 16.158 |
| `com.laoban.media.qa.MediaRevisionCoverageE2EAuditTest` | 5 | 0 | 0 | 0 | 21.251 |
| `com.laoban.media.qa.MediaSecurityAuditTest` | 1 | 0 | 0 | 0 | 13.610 |
| `com.laoban.media.qa.MediaStorageRecoveryAuditTest` | 6 | 0 | 0 | 0 | 16.095 |
| `com.laoban.media.qa.MediaUploadAndCodecAuditTest` | 4 | 0 | 0 | 0 | 13.824 |
| `com.laoban.release.ReleaseValidationServiceTest` | 1 | 0 | 0 | 0 | 0.296 |
| `com.laoban.release.ReleaseValidationTest` | 5 | 0 | 0 | 0 | 0.010 |
| **TỔNG CỘNG** | **151** | **0** | **0** | **0** | — |

---

## 2. Data Pipeline: Ruff & Unittest

- **Lệnh 1 (toàn thư mục `.`):** `.\.venv\Scripts\python.exe -m ruff check .` -> phát hiện lỗi E701/E702 trên **2 file untracked local** (`review_strokes.py`, `review_strokes_batch.py`) (`QA08-012`).
- **Lệnh 2 (tracked source & tests):**
  - `.\.venv\Scripts\python.exe -m ruff check src tests` -> **Exit 0 (`All checks passed!`)**
  - `.\.venv\Scripts\python.exe -m ruff format --diff src tests` -> **Exit 0 (`102 files already formatted`)**
- **Lệnh 3 (unit tests):**
  - `.\.venv\Scripts\python.exe -m unittest discover -s tests -v` -> **Ran 166 tests in 14.618s — OK (166 passed, 0 failed, 0 errors, 0 skipped)**.

---

## 3. Đánh giá chất lượng Test Suite (Test Quality Audit)

1. **Điểm mạnh:**
   - Dùng PostgreSQL 17 thật (Testcontainers) và filesystem thật (`LocalMediaStorage`) cho phần lớn integration tests — không lạm dụng mock che giấu lỗi SQL/trigger.
   - `T0803` (`assertFailedActivationRollsBack`) thiết kế rất sắc nét: kiểm tra thực sự `prior` đã bị `RETIRED` trước khi ném lỗi, rồi kiểm tra toàn bộ trạng thái DB + public API sau rollback.
   - Không có `@Disabled` hay bỏ qua assertion nào được thêm vào để làm xanh CI.
2. **Điểm yếu:**
   - `MediaUploadApiTest.managedPublishDictionaryMediaRollbackAndRevocation` nhồi nhét ~15 kịch bản độc lập vào 1 method đơn -> giảm tính cô lập (fault isolation) (`QA08-011`).
   - Thiếu độ phủ cho concurrency chồng lấn thật (`QA08-003`), security negative cases (`QA08-010`), performance benchmarks & local HSK1 UAT (`QA08-004`).
   - Không chạy `mobile` / `admin-web` CI jobs trong phiên local này (cả hai không có file thay đổi trong PR #14; cần xác nhận 4/4 CI jobs xanh trên GitHub Actions).
