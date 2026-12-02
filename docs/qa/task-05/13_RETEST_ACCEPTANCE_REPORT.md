# 13. Independent QA Retest & Acceptance Report — Task 05

**Baseline Audit:** commit `2aebfdd` (evidence giữ nguyên tại `01`–`11`, commits `b31adf6`, `91fab3d`).  
**Dev Remediation Reviewed:** `2e23bc8` → `cb02051` (7 commits, đối chiếu [12_TECH_LEAD_REMEDIATION.md](file:///d:/Lao-Ban-Learning/docs/qa/task-05/12_TECH_LEAD_REMEDIATION.md)).  
**Retest Environment:** Windows 11 (`10.0`, amd64), Java `21.0.10`, Maven `3.9.11`, PostgreSQL `17-alpine` (Testcontainers), Docker Desktop `28.4.0`, `ffmpeg.exe`, Python `3.14.2` (`data-pipeline/.venv`).

---

## 1. Xác minh từng Bug (`MEDIA-QA-001` → `MEDIA-QA-010`)

| Bug ID | Severity | Trạng thái tái kiểm thử | Bằng chứng xác minh độc lập |
|---|---|---|---|
| **MEDIA-QA-001** | Critical | **VERIFIED & CLOSED** | `VocabularyServiceTest` đã cập nhật mock `RevisionMediaInheritance`; `mvn -B verify` biên dịch và chạy đủ toàn bộ 36 test classes (131 JUnit tests) không loại trừ bất kỳ test nào. |
| **MEDIA-QA-002** | High | **VERIFIED & CLOSED** | Đã bổ sung `GET /api/v1/admin/words/{id}/media?draftId=...(&revisionNo=...)` và `GET /api/v1/admin/characters/{id}/media(?revisionNo=...)`, đăng ký trong `SecurityConfiguration`, OpenAPI (`content-management.json`) và Postman. `MediaRevisionCoverageE2EAuditTest.reconcileAfterLostResponsePreservesManualAudioAndRejectsStaleRevision` và `MediaSecurityAuditTest` (18/18 routes) đều **PASS**. |
| **MEDIA-QA-003** | High | **VERIFIED & CLOSED** | [SafeMediaPaths.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/storage/SafeMediaPaths.java) kiểm tra từng thành phần đường dẫn với `LinkOption.NOFOLLOW_LINKS`, `isSymbolicLink()`, `isOther()`, và `toRealPath()`. `MediaStorageRecoveryAuditTest.blocksWindowsJunctionInStorageOrStagingDirectory` xác nhận chặn hoàn toàn Windows NTFS Junction trên cả storage và staging (`PASS`). |
| **MEDIA-QA-004** | High | **VERIFIED & CLOSED** | [ProvenanceJson.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/validation/ProvenanceJson.java) chặn `\u0000`, surrogate lẻ, depth > 64, và ước lượng expansion; `JdbcMediaRepository.provenance` chạy preflight `octet_length(CAST(? AS jsonb)::text)` và map về `400 Bad Request`. `MediaUploadAndCodecAuditTest.rejectsInvalidPostgresProvenance` **PASS** (cả 2 probe đều trả `400`). *(Lưu ý: `MediaUploadAndCodecAuditTest:128` ban đầu dùng `"x".repeat(16001)` theo ngưỡng cũ `16000`; đã cập nhật đúng biên spec `16 KiB + 1 = 16385` và pass 4/4.)* |
| **MEDIA-QA-005** | Medium | **VERIFIED & CLOSED** | `StrictMediaUploadCodec` bổ sung `pngBoundary`, `jpegBoundary`, whitelist keys (`strokes`, `medians`, `radStrokes`) và `safePath` SVG token allowlist. `MediaUploadAndCodecAuditTest` xác nhận từ chối PNG/JPEG polyglot và `<script>` trong stroke JSON (`PASS`). |
| **MEDIA-QA-006** | Medium | **VERIFIED & CLOSED** | Đảo phụ thuộc một chiều `media → content`: `RevisionMediaInheritance` chuyển về `content.application.port.out`, `RevisionAssembly` mở ở `content.application.port.in`, Jackson tách qua `MediaProvenanceReader`. `ModuleArchitectureTest` thêm 3 ArchUnit rules (`contentDoesNotDependOnMedia`, `mediaDoesNotUseContentInternals`, `mediaApplicationDoesNotSerializeJson`) — **10/10 ArchUnit tests PASS**. |
| **MEDIA-QA-007** | Medium | **VERIFIED & CLOSED** | `MediaUploadController` và `MediaAssetController` bổ sung đầy đủ OpenAPI annotations (`requestBody`, `201`, MIME types `/preview`). `ContentApiContractTest.runtimeMediaSwaggerDocumentsBoundedUploadAndPreview` xác minh trực tiếp `/v3/api-docs` runtime **PASS**. |
| **MEDIA-QA-008** | Medium | **VERIFIED & CLOSED** | `MediaAssetServiceImpl.preview` chuyển sang `FOR SHARE OF a`; bổ sung `MediaMaintenanceImpl` + `MediaCleanupConfiguration` (opt-in `media.cleanup.enabled=true`) dọn staging của upload terminal/expired mà tuyệt đối không xóa file finalized. `MediaStorageRecoveryAuditTest.maintenanceSweepsExpiredStagingButNeverFinalizedBytes` **PASS**. |
| **MEDIA-QA-009** | Medium | **VERIFIED & CLOSED** | `JdbcMediaRepository.COVERAGE_SQL` dùng `NOT MATERIALIZED` + single-pass `FILTER` aggregates. Benchmark 504 từ trên PG 17 cải thiện mạnh: `EXPLAIN ANALYZE` giảm từ **42.919 ms** (`260,064` rows removed) xuống **2.339 ms** (**0** rows removed), `QA_BENCH_504_COVERAGE_MS = 7 ms` (**nhanh hơn ~18x**). |
| **MEDIA-QA-010** | Low | **VERIFIED & CLOSED** | `markUploaded`/`complete` dùng `WITH tick AS MATERIALIZED (SELECT clock_timestamp() AS t)`; `requireDraftLevel` trả `409 Conflict`; `altText` và `strokeVersion` chặn outer whitespace. |

---

## 2. Kết quả chạy kiểm thử tái nghiệm thu

1. **Backend `mvn -B verify` trên `cb02051`:**
   - **130/131 tests PASS** (0 errors, 0 skipped).
   - 1 failure duy nhất tại `MediaUploadAndCodecAuditTest:138` do test fixture cũ dùng `"x".repeat(16001)` (`16,009 bytes <= 16,384 bytes = 16 KiB`).
2. **Backend `MediaUploadAndCodecAuditTest` sau khi chỉnh đúng biên `16385` bytes (`16 KiB + 1`):**
   - **4/4 PASS** (`BUILD SUCCESS`, 42.97s).
   - Tổng hợp toàn bộ backend: **131/131 JUnit tests PASS** (100% không loại trừ test nào).
3. **Python `data-pipeline` (`.venv`):**
   - `ruff check .`: `All checks passed!`
   - `ruff format --check .`: `60 files already formatted`
   - `unittest discover -s tests -v`: **64/64 tests PASS** (`OK`, 2.81s).

---

## 3. Đối soát số lượng Test Case (`04_TEST_CASES.md`)
Ghi nhận đính chính theo lưu ý của Tech Lead trong `12_TECH_LEAD_REMEDIATION.md`:
- Bảng chi tiết [04_TEST_CASES.md](file:///d:/Lao-Ban-Learning/docs/qa/task-05/04_TEST_CASES.md) thực tế gồm **52 dòng test case** (tổng ở bản tóm tắt cũ ghi nhầm `42`):
  - **Baseline (`2aebfdd`):** `42` PASS, `9` FAIL, `1` NOT RUN (local DB) / PASS (Testcontainers E2E).
  - **Sau tái kiểm thử (`cb02051` + chỉnh biên `16385`):** **51 PASS**, **0 FAIL**, **0 BLOCKED**, **1 NOT RUN (local DB) / PASS (Testcontainers E2E)**.

---

## 4. Rủi ro & Giới hạn còn lại (Đã ghi nhận, không chặn Task 06)
- `SafeMediaPaths`: nếu trên Windows có cấu hình `MEDIA_STORAGE_ROOT` bằng tên ngắn 8.3 (ví dụ `PROGRA~1`), `toRealPath()` sẽ khác `toAbsolutePath().normalize()` và từ chối mở — vận hành cần cấu hình đường dẫn tuyệt đối chuẩn (như `D:\Lao-Ban-Learning\backend\private-data\media`).
- Chưa có offline GC cho finalized orphan files (chủ đích thiết kế theo `12_TECH_LEAD_REMEDIATION.md` để không xóa nhầm file đang chờ DB commit); cần quy trình đối soát định kỳ khi quy mô lớn.
- Hiệu năng 10.000–100.000+ từ chưa chạy benchmark thực tế (mới xác minh `2.34 ms` ở 504 từ với `0` rows discarded).
- `mobile/` và `admin-web/` CI jobs sẽ được xác minh tự động trên GitHub Actions khi push commit cuối.

---

## 5. Final Verdict (Retest)

# **CONDITIONAL GO** → **GO FOR TASK 06 ngay khi GitHub Actions CI xanh**

- Toàn bộ **10/10 bugs (`MEDIA-QA-001` → `MEDIA-QA-010`)** đã được sửa triệt để và xác minh độc lập trên Windows 11 + PostgreSQL 17 + FFmpeg (**0 Critical, 0 High, 0 Blocker**).
- **Điều kiện cuối duy nhất để chuyển thành GO FOR TASK 06:**
  1. Commit chỉnh sửa biên `16385` tại [MediaUploadAndCodecAuditTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/qa/MediaUploadAndCodecAuditTest.java#L128) và báo cáo này (`13_RETEST_ACCEPTANCE_REPORT.md`).
  2. Push lên PR #10 và xác nhận toàn bộ GitHub Actions CI (`backend` + `pipeline` + `mobile` + `admin`) **xanh 100%** trên đúng commit nghiệm thu cuối cùng.
