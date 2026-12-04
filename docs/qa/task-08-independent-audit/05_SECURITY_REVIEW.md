# 05. Security Audit (OWASP API Security Top 10)

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Authentication, Authorization (BOLA/BFLA), Security Configuration (`local|test` vs `!local & !test`), Input Validation, SQL Injection, Path Traversal / Symlink / Windows Junction, Information Disclosure, Resource Exhaustion và Mass Assignment.
- **Lưu ý bảo mật báo cáo:** Không đọc, lưu hoặc trích dẫn bất kỳ password, JWT secret, SMTP secret hay credential thật nào.

---

## 1. Ma trận kiểm soát quyền truy cập (Authorization Matrix)

| Hành động | Route | Guest | USER | ADMIN (Active, `local\|test`) | Production (`!local & !test`) | Cơ chế kiểm soát thực tế |
|---|---|---|---|---|---|---|
| Tra từ điển / levels / topics / words / characters đã publish | `GET /api/v1/levels*`, `/topics`, `/words*`, `/characters*`, `/search` | **Allow** | **Allow** | **Allow** | **Allow** | `SecurityConfiguration.CATALOG` (`permitAll()`), truy vấn chỉ đọc từ `visible_catalog_*` views. |
| Xem draft / release history | `GET /api/v1/admin/releases/{id}`, `/levels/{id}/releases` | **Deny (401)** | **Deny (403)** | **Allow** | **Deny (403/404)** | `SecurityConfiguration.ADMIN_GET` (`hasRole("ADMIN")`), `@Profile("local \| test")`, `@ConditionalOnProperty("identity.enabled")`, `audit.requireAdmin(actor)` (`FOR SHARE` kiểm tra `status='ACTIVE' AND role='ADMIN'`). |
| Validate / Publish / Rollback / Label | `POST /api/v1/admin/levels/{id}/publish*`, `/rollback`, `PATCH /releases/{id}/version` | **Deny (401)** | **Deny (403)** | **Allow** | **Deny** | Như trên + kiểm tra quyền ngay trong transaction ghi. |
| Text rights decision | `POST /api/v1/admin/releases/{id}/text-rights` | **Deny (401)** | **Deny (403)** | **Allow** | **Deny** | Như trên; không có public write route nào. |
| Public eligible media | `GET /api/v1/media/{assetId}/content` | **Allow** | **Allow** | **Allow** | **Allow** (trả **503** nếu storage tắt, **404** nếu không hợp lệ) | `PublicMediaServiceImpl` + `JdbcPublicMediaRepository` kiểm tra `READY` + `APPROVED` + `CLEARED` + `visible_catalog_media`. |
| Restricted / Pending / Archived / Draft-only / Retired-only media | `GET /api/v1/media/{assetId}/content` | **Deny (404)** | **Deny (404)** | **Deny (404)** qua public API | **Deny (404)** | Đồng nhất HTTP 404 (kể cả khi gửi đúng `If-None-Match`), tránh rò rỉ trạng thái tài nguyên. |

---

## 2. Đánh giá theo OWASP API Security Top 10

| Hạng mục OWASP | Đánh giá | Phân tích chi tiết |
|---|---|---|
| **API1: Broken Object Level Authorization (BOLA)** | **ĐẠT** | Guest thay đổi `wordId`, `characterId`, `releaseId`, `assetId` sang UUID của draft, retired release, restricted/rejected/archived media đều nhận **404** đồng nhất. Trong admin release commands, `lockRelease(level, release)` luôn kiểm tra `level_id = ? AND id = ?`. |
| **API2: Broken Authentication** | **ĐẠT (cần thêm test)** | Stateless JWT resource server; mỗi admin mutation kiểm tra lại DB `identity_users WHERE id=? AND status='ACTIVE' AND role='ADMIN' FOR SHARE` -> chặn được cả token còn hạn của tài khoản đã bị vô hiệu hóa hoặc soft-delete. Thiếu bài test runtime riêng cho inactive/soft-deleted admin trên release endpoints (`QA08-010`). |
| **API3: Broken Object Property Level Authorization / Mass Assignment** | **ĐẠT** | Sử dụng Java `record` DTO tường minh cho request/response (`PublishBody`, `RollbackBody`, `RightsBody`, `VersionBody`, `CatalogDtos`). Không dùng entity binding trực tiếp. Public DTO không chứa `actorId`, `evidenceReference`, `storageKey`, `rightsReason`, hay `draftUuid`. |
| **API4: Unrestricted Resource Consumption** | **RỦI RO TRUNG BÌNH (`QA08-001`)** | Pagination bị chặn tốt (`page` 0..10000, `size` 1..100, `keyword` <= 100 chars), media có `maxBytes` (2 MiB audio, 5 MiB image, 512 KiB stroke). **Tuy nhiên**, `GET /api/v1/search` (public, không cần đăng nhập) hiện load toàn bộ visible catalog (lên tới 100k word + 100k character) vào JVM trên mỗi request -> dễ bị lạm dụng CPU/RAM DoS khi dữ liệu mở rộng (`QA08-001`). |
| **API5: Broken Function Level Authorization (BFLA)** | **ĐẠT** | Allowlist tường minh từng HTTP method + path trong `SecurityConfiguration` (`CATALOG`, `ADMIN_GET`, `ADMIN_POST`, `ADMIN_PATCH`, `ADMIN_PUT`), kết thúc bằng `anyRequest().denyAll()`. Production chain chỉ mở `GET` cho `CATALOG` và `/actuator/health`. |
| **API7: Server Side Request Forgery (SSRF)** | **KHÔNG ÁP DỤNG / AN TOÀN** | Backend không fetch URL từ user input. `scripts/benchmark_catalog.py` chỉ cho phép loopback HTTP và tắt proxy + redirect (`NoRedirect`, `ProxyHandler({})`). |
| **API8: Security Misconfiguration** | **ĐẠT (cần test production profile)** | `X-Content-Type-Options: nosniff`, `Cache-Control: private, no-cache`, `ProblemDetail` không lộ stack trace hay đường dẫn hệ thống. Thiếu automated test khởi chạy với `@ActiveProfiles("prod")` để xác nhận runtime production chain chặn toàn bộ admin endpoints (`QA08-010`). |
| **SQL Injection** | **ĐẠT** | 100% câu lệnh JDBC sử dụng parameterized placeholders (`?`). Ngoại lệ duy nhất là `String.join(",", Collections.nCopies(ids.size(), "?"))` trong `JdbcCatalogRepository.related()` (chỉ sinh dấu `?`, không nối dữ liệu người dùng) và `LIMIT` với hằng số compile-time `MAX_CANDIDATES + 1`. |
| **Path Traversal / Symlink / NTFS Junction** | **RẤT TỐT** | `StorageKey` kiểm tra định dạng SHA-256 hex, `LocalMediaStorage.resolve()` kiểm tra `target.startsWith(root)`, và `SafeMediaPaths` kiểm tra từng thành phần thư mục bằng `LinkOption.NOFOLLOW_LINKS`, `isSymbolicLink()`, `isOther()`, `toRealPath().equals(...)`. Test `blocksWindowsJunctionInStorageOrStagingDirectory` được chạy trực tiếp trên Windows trong đợt audit này. |

---

## 3. Tồn đọng bảo mật cần bổ sung

1. **Giảm bề mặt DoS trên `/api/v1/search`:** Loại bỏ full-table scan vào JVM trước khi mở rộng catalog (`QA08-001`).
2. **Bổ sung test bảo mật tự động (`QA08-010`):**
   - Test token của ADMIN đã chuyển sang `INACTIVE` / soft-deleted bị từ chối trên các route `/publish`, `/rollback`, `/text-rights`, `/version`.
   - Test chạy context với profile production (`!local & !test`) chứng minh mọi route `/api/v1/admin/**` bị deny và `/api/v1/media/{id}/content` fail-closed khi storage tắt.
