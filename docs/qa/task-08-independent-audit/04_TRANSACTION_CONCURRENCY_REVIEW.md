# 04. Transaction, Concurrency & Race Condition Review

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Phân tích toàn bộ luồng `Draft Creation -> Draft Editing -> Release Validation -> Rights Decision -> Publish -> Public Visibility -> Rollback`, kiểm tra lock ordering toàn hệ thống, isolation levels, TOCTOU, deadlock và 15 kịch bản đồng thời (`CC-01` – `CC-15`).
- **Phương pháp:** Quét toàn bộ câu lệnh `FOR UPDATE` / `FOR SHARE` trên toàn bộ `backend/src/main/java`, truy vết thủ công từng đường thực thi giao dịch (`ReleaseCommandServiceImpl`, `ReleaseValidationServiceImpl`, `LevelServiceImpl`, `ImportJobServiceImpl`, `ImportExecutionServiceImpl`, `MediaAssetServiceImpl`, `PublicMediaServiceImpl`) và kiểm tra chất lượng các bài test đồng thời trong `MediaUploadApiTest`.

---

## 1. Bản đồ thứ tự khóa (Global Lock Ordering Analysis)

| Luồng giao dịch | Isolation / Timeout | Thứ tự khóa thực tế | Nguy cơ Deadlock? |
|---|---|---|---|
| `ReleaseCommandServiceImpl.publish()` | Default (`READ COMMITTED`), `timeout=120s` | 1. `identity_users` (`FOR SHARE`)<br>2. `curriculums` (`FOR SHARE`)<br>3. `levels` (`FOR UPDATE`)<br>4. `catalog_releases` (`FOR UPDATE`, `prior` rồi `draftId`, cùng `level_id`)<br>5. `media_assets` (`FOR UPDATE`, `ORDER BY a.id`)<br>6. `content_level_drafts` (`UPDATE closed_at`) | **KHÔNG** (các tài nguyên được khóa theo thứ tự phân cấp cố định và `a.id` tăng dần). |
| `ReleaseCommandServiceImpl.rollback()` | Default (`READ COMMITTED`), `timeout=120s` | 1. `identity_users` (`FOR SHARE`)<br>2. `curriculums` (`FOR SHARE`) -> `levels` (`FOR UPDATE`)<br>3. `catalog_releases` (`FOR UPDATE`, `prior` rồi `targetReleaseId`)<br>4. `media_assets` (`FOR UPDATE`, `ORDER BY a.id`) | **KHÔNG** (`levels FOR UPDATE` tuần tự hóa toàn bộ publish/rollback cùng level). |
| `ReleaseCommandServiceImpl.label()` / `rights()` | Default (`READ COMMITTED`) | 1. `identity_users` (`FOR SHARE`)<br>2. `curriculums` (`FOR SHARE`) -> `levels` (`FOR UPDATE`)<br>3. `catalog_releases` (`FOR UPDATE`) | **KHÔNG** (cùng thứ tự `curriculum -> level -> release`). |
| `LevelServiceImpl.update()` / `VocabularyService` | Default (`READ COMMITTED`) | 1. `identity_users` (`FOR SHARE`)<br>2. `catalog_releases, content_level_drafts` (`FOR UPDATE OF r, d`) | **KHÔNG** (không khóa `levels`/`curriculums` sau `catalog_releases`). |
| `ImportJobServiceImpl.apply()` | Default (`READ COMMITTED`) | 1. `identity_users` (`FOR SHARE`)<br>2. `content_import_jobs` (`FOR UPDATE`)<br>3. `catalog_releases, content_level_drafts` (`FOR UPDATE OF r, d`) | **KHÔNG** (`publish` không khóa `content_import_jobs`, chỉ đọc `EXISTS`). |
| `ImportExecutionServiceImpl.execute()` | `REQUIRES_NEW`, `timeout=120s` | 1. `content_import_jobs` (`FOR UPDATE`)<br>2. `identity_users` (`FOR SHARE`)<br>3. `catalog_releases, content_level_drafts` (`FOR UPDATE OF r, d`) | **KHÔNG** (chú ý `identity_users` chỉ dùng `FOR SHARE`, không xung đột với `FOR SHARE` của `publish`). |
| `MediaAssetServiceImpl.rights()` / `review()` / `archive()` | Default (`READ COMMITTED`) | 1. `identity_users` (`FOR SHARE`)<br>2. `media_assets` (`FOR UPDATE OF a`) | **KHÔNG** (không khóa `levels` hay `catalog_releases`). |
| `PublicMediaServiceImpl.content()` | `readOnly=true` (`READ COMMITTED`) | Không khóa ghi; đọc `eligible(id)` trước I/O và đọc lại `eligible(id)` sau I/O. | **KHÔNG** — dùng `READ COMMITTED` là lựa chọn đúng để thấy rights revocation xảy ra trong lúc đọc file. |

**Nhận xét kiến trúc khóa:** Bản sửa lỗi `d11baca` (chuyển sang `lockRelease(level, release)` có điều kiện `level_id=?`) đã loại bỏ nguy cơ khóa chéo release khác level. Tuy nhiên, việc **chứng minh bằng test tự động** cho các kịch bản chồng lấn vẫn còn thiếu nhiều (`QA08-003`).

---

## 2. Đánh giá 15 kịch bản Concurrency & Fault Injection (CC-01 – CC-15)

| ID | Kịch bản | Cơ chế bảo vệ trong code | Trạng thái kiểm thử tự động | Nhận xét & Lỗ hổng |
|---|---|---|---|---|
| **CC-01** | Hai ADMIN publish cùng 1 draft | `lockLevel` (`FOR UPDATE`) + `draft()` check `closed_at IS NULL` + `expectedActive` + partial unique index | **ĐÃ TEST** (`MediaUploadApiTest.publishConcurrently`, T0801) | Chỉ dùng `CountDownLatch` start barrier (không ép chồng lấn sau điểm khóa), nhưng kết quả 200/409, đúng 1 active release và 1 audit log đã được xác minh trên PG17. |
| **CC-02** | Publish đồng thời với edit vocabulary | `publish` khóa `catalog_releases` trước `draft()`/`candidate()`; edit khóa `catalog_releases, content_level_drafts` và tăng `row_version` | **CHƯA TEST** (`QA08-003`) | Lý thuyết an toàn (edit thắng -> publish 409 stale `row_version`; publish thắng -> edit 404/409 do `closed_at IS NOT NULL`), nhưng chưa có integration test đồng thời. |
| **CC-03** | Publish đồng thời với import apply | `publish` khóa `catalog_releases` trước khi kiểm tra `content_import_jobs`; `apply` khóa `content_import_jobs` rồi `catalog_releases, content_level_drafts` | **ĐÃ TEST** (`MediaUploadApiTest.raceImportApplyAndPublish`, T0810) | Xác minh 2 kết cục loại trừ nhau: `(apply 202 / publish 409)` hoặc `(publish 200 / apply 404)`, `committedItems = 0`. |
| **CC-04** | Publish đồng thời với worker claim | `claim()` chỉ nhận job đã `QUEUED`; khi job `QUEUED`, `publish` đã bị chặn bởi `IMPORT_ACTIVE` | **TEST TUẦN TỰ** (`assertActiveImportBlocksPublication`) | Đã test tuần tự trạng thái `QUEUED` và `PROCESSING` chặn publish (409 với digest cũ, 422 với digest mới). Chưa test race song song `claim()` vs `publish()`. |
| **CC-05** | Publish đồng thời với worker execute | `execute()` khóa `content_import_jobs` -> `catalog_releases, content_level_drafts` | **CHƯA TEST** (`QA08-003`) | T0810 cố tình gọi `importExecution.fail(claim, ...)` thay vì để worker thực sự chạy `execute()` ghi từ vựng song song với `publish()`. |
| **CC-06** | Publish đồng thời với media rights revocation | `publish` gọi `commands.lockAssets(draft.id())` (`FOR UPDATE OF a ORDER BY a.id`) trước `candidate()` | **CHƯA TEST** (`QA08-003`) | Thiết kế khóa đúng (chống TOCTOU), nhưng chưa có test 2 luồng chạy đồng thời. |
| **CC-07** | Publish đồng thời với text rights revocation | `rights()` và `publish()` đều gọi `lockLevel()` -> `lockRelease()` theo đúng thứ tự | **CHƯA TEST** (`QA08-003`) | Thiết kế tuần tự hóa đúng qua `levels FOR UPDATE`, nhưng chưa có test 2 luồng chạy đồng thời. |
| **CC-08** | Rollback đồng thời với publish | Cả hai gọi `lockLevel(level)` trước `expectedActive()` | **CHƯA TEST** (`QA08-003`) | Thiết kế tuần tự hóa đúng, chưa có test 2 luồng. |
| **CC-09** | Hai ADMIN rollback đồng thời | `lockLevel(level)` + `expectedActive()` | **CHƯA TEST** (`QA08-003`) | Thiết kế tuần tự hóa đúng (1 thành công 200, 1 lỗi 409), chưa có test 2 luồng. |
| **CC-10** | Lỗi sau khi seal snapshot | Toàn bộ `seal()` + `switchActive()` + `audit.record()` trong 1 `@Transactional` | **ĐÃ TEST GIÁN TIẾP** (T0803 lỗi xảy ra sau `seal()` và sau retire release cũ) | Xem CC-11/CC-12. |
| **CC-11** | Lỗi sau khi retire release cũ | `switchActive()` chạy `UPDATE prior -> RETIRED` trước `UPDATE target -> PUBLISHED` trong cùng transaction | **ĐÃ TEST** (`assertFailedActivationRollsBack`, T0803) | Trigger `qa08_reject_activation` xác minh `prior` thực sự đã ở trạng thái `RETIRED` bên trong transaction rồi mới `RAISE EXCEPTION`. Sau rollback: `prior` vẫn `PUBLISHED`, `target` vẫn `DRAFT`, 0 seal, 0 snapshot, draft vẫn mở, 0 audit log. **Thiết kế test T0803 đạt chất lượng cao.** |
| **CC-12** | Lỗi trước khi activate release mới | Cùng transaction với CC-11 | **ĐÃ TEST** (T0803) | Chứng minh rollback nguyên tử toàn bộ giao dịch. |
| **CC-13** | Lỗi khi ghi Audit Log | `audit.record()` chạy cuối transaction `publish()` (propagation `REQUIRED` mặc định) | **CHƯA TEST** (`QA08-003`) | Lý thuyết rollback cả `seal` và `switchActive` vì cùng transaction, nhưng chưa có fault-injection test khi `content_audit_logs` lỗi. |
| **CC-14** | Request bị timeout giữa transaction | `@Transactional(timeout = 120)` trên `publish()` và `rollback()` | **CHƯA TEST** (`QA08-003`) | Chưa có test mô phỏng statement/transaction timeout (cũng lưu ý I/O kiểm tra file media nằm **bên trong** transaction sau khi đã giữ `levels` và `media_assets` lock — với bộ dữ liệu lớn, thời gian đọc file trên đĩa kéo dài thời gian giữ lock). |
| **CC-15** | Hai level khác nhau publish đồng thời | `lockLevel(level)` chỉ khóa `curriculums FOR SHARE` và `levels FOR UPDATE` riêng từng level | **CHƯA TEST** (`QA08-003`) | Cần lưu ý: nếu 2 level dùng chung một `media_asset`, `lockAssets` khóa theo `ORDER BY a.id` nên không deadlock nhưng sẽ chờ nhau; chưa có test xác minh. |

---

## 3. Nhận xét chuyên sâu về rủi ro Transaction & TOCTOU

1. **Giữ DB Lock trong lúc đọc Disk I/O (`ReleaseCommandServiceImpl.check()`):**
   - Trong `publish()` và `rollback()`, sau khi đã giữ `FOR UPDATE` trên `levels`, `catalog_releases` và toàn bộ `media_assets`, ứng dụng mới gọi `integrity.verify(asset)` để đọc toàn bộ byte và tính SHA-256 trên đĩa (`LocalReleaseMediaIntegrity.java:36-47`).
   - Với 504 từ + 300 chữ (~804 file), tốc độ đĩa SSD local có thể xử lý trong vài trăm ms – vài giây, nhưng với 10.000–50.000 từ, việc giữ lock bảng `levels` và `media_assets` trong lúc đọc hàng chục nghìn file có nguy cơ chạm `timeout = 120s` và chặn mọi chỉnh sửa media/level khác. Đây là điểm cần cân nhắc khi mở rộng (tham khảo `CATALOG_RELEASE_DESIGN.md:32` vốn đề xuất có thể verify vật lý ngoài transaction rồi recheck state bên trong).
2. **Chất lượng kiểm thử Concurrency hiện tại:**
   - T0803 (`assertFailedActivationRollsBack`) được thiết kế rất tốt, thực sự chứng minh được giao dịch đã đi qua bước `seal()` và bước retire release cũ trước khi bị hủy và rollback toàn phần.
   - Ngược lại, T0801 và T0810 mới chỉ dùng `CountDownLatch` start barrier (không đảm bảo 2 transaction thực sự chồng lấn tại điểm khóa trên mọi lịch trình CPU), và T0810 chưa kiểm thử worker `execute()` chồng lấn thật (`QA08-003`).
