# 07. Media & Data Integrity Audit

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Toàn bộ cơ chế phân phối Public Media (`GET /api/v1/media/{assetId}/content`), điều kiện hợp lệ, xác minh toàn vẹn SHA-256/kích thước, HTTP 304/404/503, bảo vệ filesystem (Symlink, Windows NTFS Junction, Path Traversal) và khả năng chịu lỗi khi media gặp sự cố.
- **Phương pháp:** Đọc trực tiếp `PublicMediaController.java`, `PublicMediaServiceImpl.java`, `JdbcPublicMediaRepository.java`, `LocalMediaStorage.java`, `SafeMediaPaths.java`, `LocalReleaseMediaIntegrity.java`, `V23__public_dictionary_projection.sql`, và thực thi thực tế `MediaUploadApiTest` + `MediaStorageRecoveryAuditTest` trên Windows 11.

---

## 1. Kiểm tra điều kiện phân phối Public Media

Truy vấn tại `JdbcPublicMediaRepository.eligible(assetId)` kết hợp view `V23` `visible_catalog_media` yêu cầu đồng thời **tất cả** điều kiện:
1. `media_assets.status = 'READY'`
2. `media_assets.review_status = 'APPROVED'`
3. `media_assets.rights_status = 'CLEARED'`
4. Asset phải được liên kết tới một `word_revision` hoặc `character_revision` thuộc một release đang ở trạng thái `PUBLISHED`, đã seal với `kind = 'MANAGED'`, có quyết định text rights mới nhất là `CLEARED`, và `level`/`curriculum` chưa bị `archived`.

| Trạng thái asset / bối cảnh | Kỳ vọng | Hành vi thực tế | Bằng chứng test |
|---|---|---|---|
| `READY` + `APPROVED` + `CLEARED` + active managed release | `200 OK` (hoặc `304` khi `If-None-Match` khớp) | **ĐÚNG** | `MediaUploadApiTest` (T0820) — **PASS** |
| Draft-only asset | `404 Not Found` | **ĐÚNG** | `MediaUploadApiTest:768` — **PASS** |
| Revoked (`RESTRICTED`) asset + client gửi đúng `ETag` | `404 Not Found` (KHÔNG được trả `304`) | **ĐÚNG** | `MediaUploadApiTest:886` — **PASS** |
| Text rights của release bị chuyển sang `RESTRICTED` | `404 Not Found` cho toàn bộ media của release | **ĐÚNG** | `MediaUploadApiTest:914` — **PASS** |
| Asset không tồn tại + client gửi `If-None-Match` | `404 Not Found` | **ĐÚNG** | `MediaUploadApiTest:934-936` — **PASS** |
| `PENDING` / `REJECTED` / `ARCHIVED` / `RETIRED`-only asset | `404 Not Found` | **ĐÚNG (code/SQL)** | **Thiếu test E2E riêng trên public route** (`QA08-010`) |

---

## 2. Kiểm tra Integrity, HTTP Headers, Fault Handling & Filesystem Security

| Hạng mục | Kết quả | Chi tiết & Bằng chứng |
|---|---|---|
| **SHA-256 & File Size Verification** | **PASS** | `PublicMediaServiceImpl.java:42-55` giới hạn đọc tối đa `sizeBytes + 1` và `format.maxBytes()`, so sánh `bytes.length == sizeBytes` và `SHA-256(bytes) == object.sha256()`. Sai lệch -> `503 Service Unavailable`. |
| **MIME Type & Security Headers** | **PASS** | `PublicMediaController.java:26-37`: ánh xạ cứng MIME (`audio/mpeg`, `image/png`, `image/jpeg`, `image/webp`, `application/json`), đặt `ETag: "<sha256>"`, `Cache-Control: private, no-cache`, `X-Content-Type-Options: nosniff`. |
| **ETag & HTTP 304 Safety** | **PASS** | `PublicMediaController` chỉ kiểm tra `If-None-Match` và trả `304` **SAU KHI** `PublicMediaServiceImpl.content(assetId)` đã kiểm tra eligibility lần 1, đọc + verify SHA-256 file thật trên đĩa, và recheck eligibility lần 2. |
| **Race Condition khi thu hồi quyền trong lúc đọc file** | **PASS** | `PublicMediaServiceImpl.content()` dùng `@Transactional(readOnly = true)` mặc định (`READ COMMITTED`), thực hiện `repository.eligible(id)` lần 2 sau disk I/O (`line 61`). Nếu quyền bị thu hồi trong lúc đọc file -> trả `404`. |
| **File Missing / Corrupted / Storage Unavailable** | **PASS** | Trả `503 Service Unavailable` cho cả GET thường và conditional GET (`If-None-Match`). Đã chứng minh qua `MediaUploadApiTest.assertUnavailableMediaDoesNotReturn304()` (T0822) — **PASS**. |
| **Text vẫn khả dụng khi media lỗi** | **PASS** | Khi file audio bị mất (503) hoặc bị thu hồi quyền (404), `GET /api/v1/words/{id}` vẫn trả `200 OK` đầy đủ text (`MediaUploadApiTest:887-889, 926`). |
| **Path Traversal & Storage Key Validation** | **PASS** | `StorageKey` ràng buộc SHA-256 hex 64 ký tự; `LocalMediaStorage.resolve()` kiểm tra `target.startsWith(root)`. |
| **Symlink & Windows NTFS Junction** | **PASS (ĐÃ CHẠY THỰC TẾ TRÊN WINDOWS)** | `SafeMediaPaths` kiểm tra từng thành phần đường dẫn bằng `LinkOption.NOFOLLOW_LINKS`, `isSymbolicLink()`, `isOther()`, `toRealPath().equals(...)`. Bài test `MediaStorageRecoveryAuditTest.blocksWindowsJunctionInStorageOrStagingDirectory` (vốn bị skip trên Linux CI) đã **thực thi thành công trên Windows 11 trong đợt audit này (`0.222s`, PASS)**. |

---

## 3. Kết luận Media & Data Integrity

Cơ chế Public Media là một trong những phần được thiết kế và bảo vệ tốt nhất của Task 08: fail-closed, chống rò rỉ trạng thái (404 đồng nhất), chống stale 304, chống symlink/NTFS junction, và bảo toàn khả năng đọc text khi media lỗi. Điểm duy nhất cần bổ sung là mở rộng ma trận test E2E cho các trạng thái `PENDING`/`REJECTED`/`ARCHIVED`/`RETIRED`-only (`QA08-010`).
