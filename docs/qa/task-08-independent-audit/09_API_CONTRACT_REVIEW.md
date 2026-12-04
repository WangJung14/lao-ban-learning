# 09. API Contract & Backward Compatibility Review

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Kiểm tra toàn bộ OpenAPI (`contracts/drafts/dictionary.openapi.json`, `contracts/openapi/catalog.json`, `contracts/openapi/content-management.json`), Postman collections (`catalog-local`, `content-management-local`), JSON Schema (`content-package-manifest.schema.json`), đối chiếu với Spring Controllers và kiểm tra tương thích ngược Task 01–07.
- **Phương pháp:** Chạy script Python parse JSON, duyệt toàn bộ `$ref` nội bộ, kiểm tra trùng `operationId`, đối chiếu route với Controllers, và kiểm chứng bằng `ContentApiContractTest` trên Spring Boot runtime.

---

## 1. Kết quả kiểm tra tính hợp lệ của Contract Files

| File | Valid JSON | Paths | Operations (`operationId`) | Duplicate `operationId` | Broken `$ref` | Đánh giá |
|---|---|---|---|---|---|---|
| `contracts/drafts/dictionary.openapi.json` | YES | 18 | 18 | 0 | 0 | **PASS** |
| `contracts/openapi/catalog.json` | YES | 11 | 11 | 0 | 0 | **PASS** |
| `contracts/openapi/content-management.json` | YES | 57 | 7 *(mới cho release; các route cũ chưa có operationId)* | 0 | 0 | **PASS** |
| `contracts/postman/catalog-local.postman_collection.json` | YES | N/A | N/A | N/A | 0 | **PASS** |
| `contracts/postman/content-management-local.postman_collection.json` | YES | N/A | N/A | N/A | 0 | **PASS** |
| `contracts/schemas/content-package-manifest.schema.json` | YES | N/A | N/A | N/A | 0 | **PASS** |

---

## 2. Đối chiếu Route & Method với Spring Controllers

### 2.1 Public Catalog & Dictionary (`contracts/openapi/catalog.json` — 11 routes)
Tất cả 11 route khớp chính xác 100% với `CatalogController` (5 route cũ), `DictionaryController` (5 route mới), và `PublicMediaController` (1 route mới):
- Legacy (giữ nguyên tương thích ngược): `GET /api/v1/levels`, `GET /api/v1/levels/{id}`, `GET /api/v1/topics`, `GET /api/v1/words`, `GET /api/v1/words/{id}`.
- Mới: `GET /api/v1/levels/{id}/release`, `GET /api/v1/characters`, `GET /api/v1/characters/{id}`, `GET /api/v1/characters/{id}/words`, `GET /api/v1/search`, `GET /api/v1/media/{assetId}/content`.
- Đã được xác minh tự động bằng `ContentApiContractTest.publicCatalogContractMatchesRegisteredRoutes()` (**PASS**).

### 2.2 Admin Release Management (`contracts/openapi/content-management.json` — 7 routes mới)
Tất cả 7 route mới khớp chính xác với `ReleaseValidationController` (1) và `ReleaseCommandController` (6):
- `POST /api/v1/admin/levels/{id}/publish-validation`
- `POST /api/v1/admin/levels/{id}/publish`
- `POST /api/v1/admin/levels/{id}/rollback`
- `POST /api/v1/admin/releases/{id}/text-rights`
- `PATCH /api/v1/admin/releases/{id}/version`
- `GET /api/v1/admin/releases/{id}`
- `GET /api/v1/admin/levels/{id}/releases`
- Đã được xác minh tự động bằng `ContentApiContractTest.contentOpenApiRoutesMatchControllersAndPostmanRequests()` (**PASS**).

---

## 3. Kiểm tra Payload, Error Schema & Backward Compatibility

1. **Tương thích ngược Task 01 – 07:**
   - Toàn bộ các suite regression cũ (`CatalogTest`, `CatalogProductionTest`, `ContentManagementTest`, `ContentManagementConcurrencyTest`, `Identity*Test`, `Media*Test`, `FoundationTest`) đều **PASS 100%** (151/151).
   - 5 route public cũ giữ nguyên tên field, kiểu dữ liệu, và thứ tự UUID khi `keyword` rỗng; các trường mới (`releaseId`, `releaseVersion`, `revisionNo`, `traditional`, `notes`, `partOfSpeech`, `examples`, `characters`, `audio`, `images`) hoàn toàn mang tính additive.
2. **Error Schema (RFC 9457 `application/problem+json`):**
   - `ReleaseExceptionHandler` trả `ProblemDetail` kèm thuộc tính `code` ổn định (`RELEASE_INVALID`, `RELEASE_NOT_FOUND`, `RELEASE_CONFLICT`, `RELEASE_BLOCKED`, `RELEASE_UNAVAILABLE`) với mã HTTP lần lượt `400`, `404`, `409`, `422`, `503`.
3. **Offline Manifest Schema (`content-package-manifest.schema.json`):**
   - Dùng JSON Schema Draft 2020-12, `additionalProperties: false`, ràng buộc `schemaVersion: const 1`, regex `contentDigest` SHA-256 64 hex, regex `path` chặn path traversal và giới hạn đúng các file cho phép (`words.json`, `characters.json`, `links.json`, `taxonomy.json`, `media-manifest.json`, `media/<sha256>.(mp3|png|jpg|webp|json)`). Không lộ endpoint runtime nào trong 08A OpenAPI (đúng D4).
4. **Hạn chế cần lưu ý (`QA08-012`):**
   - `ContentApiContractTest` kiểm tra khớp danh sách `HTTP METHOD + PATH` giữa OpenAPI, Controller và Postman, nhưng **chưa validate runtime JSON response body** của tất cả 18 endpoint mới/mở rộng đối chiếu với component schemas trong OpenAPI (T0829 vẫn ở mức `PARTIAL`).
