# 08. Bug Report — Task 05

Tổng hợp toàn bộ lỗi phát hiện trong quá trình kiểm thử và đánh giá độc lập đối với nhánh `feature/backend-media-integration` (commit `2aebfdd9e12b7fefe00a3126e3aa3bf1f7964b29`).

---

## MEDIA-QA-001
**Title:** `VocabularyServiceTest.java` không biên dịch được, làm gãy `mvn -B verify` và CI pipeline trên commit `2aebfdd`

**Severity:** Critical
**Priority:** P0
**Status:** Confirmed
**Affected subtask:** 05.07 (Content Revision Integration), 05.10 (Media Coverage & Acceptance)
**Affected file:** [VocabularyServiceTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/content/VocabularyServiceTest.java#L13)
**Class / Method / Line:** `com.laoban.content.VocabularyServiceTest.duplicateIsRejectedBeforeCreatingWordOrAudit` (Line 13)
**Related business rule:** CI bắt buộc phải chạy xanh toàn bộ `mvn -B verify` trước khi nghiệm thu (`AGENTS.md`: "CI không bypass").
**Preconditions:** Checkout nhánh `feature/backend-media-integration` tại commit `2aebfdd`.
**Steps to reproduce:**
1. Mở terminal tại `d:\Lao-Ban-Learning\backend`.
2. Chạy `mvn -B verify`.
**Expected behavior:** Toàn bộ `src/main` và `src/test` biên dịch thành công và toàn bộ test suite được thực thi.
**Actual behavior:** `maven-compiler-plugin:3.14.1:testCompile` thất bại với 1 lỗi biên dịch tại `VocabularyServiceTest.java:[13,21]`: constructor `VocabularyServiceImpl` yêu cầu 5 tham số (đã thêm `RevisionMediaInheritance` ở commit `513914f`), nhưng test vẫn truyền 4 tham số.
**Evidence:** Exit code `1` khi chạy `mvn -B verify`:
`required: WordRepository,DraftRepository,TopicRepository,AuditService,RevisionMediaInheritance; found: WordRepository,DraftRepository,TopicRepository,AuditService`.
**Root cause analysis:** Commit `513914f` sửa constructor `VocabularyServiceImpl` nhưng lập trình viên không chạy toàn bộ `mvn -B verify` (có thể chỉ chạy test media cục bộ) nên bỏ sót `VocabularyServiceTest.java`.
**Business impact:** Không thể build/verify hay merge PR #10 qua CI; che khuất khả năng chạy test regression tự động.
**Recommended solution:** Cập nhật `VocabularyServiceTest.java` truyền mock `RevisionMediaInheritance` (và bổ sung unit tests kiểm tra `copyWord` được/không được gọi theo điều kiện Hanzi/Pinyin/traditional).
**Regression test proposal:** Chạy `mvn -B verify` toàn phần sau khi sửa.
**Blocking Task 06:** Yes

---

## MEDIA-QA-002
**Title:** Thiếu API/trường dữ liệu đọc lại media associations hiện tại của Word Revision và Character Revision

**Severity:** High
**Priority:** P0
**Status:** Confirmed
**Affected subtask:** 05.01, 05.08, 05.09, 05.10
**Affected file:** [WordDraft.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/content/application/model/WordDraft.java), [RevisionView.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/content/application/model/RevisionView.java), [CharacterRevision.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/content/domain/CharacterRevision.java), [MediaAssociationController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaAssociationController.java)
**Class / Method / Line:** Toàn bộ API đọc Word/Character và Association
**Related business rule:** Importer (Task 06) phải có khả năng reconcile trạng thái media của current draft revision khi mất HTTP response sau commit và bảo toàn audio đã được ADMIN gắn thủ công trước khi gọi `PUT` replace slot.
**Preconditions:** Một Word hoặc Character đã được gắn `Audio`/`Image`/`Stroke` thông qua `PUT /words/{id}/audio` (hoặc `/characters/{id}/audio`).
**Steps to reproduce:**
1. Gọi `PUT /api/v1/admin/words/{id}/audio` và giả lập mất kết nối HTTP trước khi client nhận được `RevisionMediaView` trả về.
2. Gọi `GET /api/v1/admin/words/{id}?draftId={draftId}` hoặc `GET /api/v1/admin/words/{id}/revisions/{revisionNo}` hoặc `GET /api/v1/admin/characters/{id}` để đọc lại trạng thái media của revision hiện tại.
**Expected behavior:** Client có API đọc được đầy đủ danh sách `audio` (`assetId`, `reading`, `locale`, `isDefault`), `images` (`assetId`, `position`, `altText`), `strokeData` (`assetId`, `strokeVersion`) của Word/Character tại revision hiện tại (hoặc bất kỳ revision nào).
**Actual behavior:** `WordDraft`, `RevisionView` và `CharacterRevision` hoàn toàn không có thông tin media; không có endpoint `GET /api/v1/admin/words/{id}/media` hay `GET /api/v1/admin/characters/{id}/media`. Endpoint `GET /media/{assetId}/references` chỉ trả `(ownerType, ownerId, revisionNo, linkId, mediaType)` nếu đã biết `assetId` và thiếu `reading`/`locale`/`isDefault`/các asset khác cùng gắn trên revision đó.
**Evidence:** `MediaRevisionCoverageE2EAuditTest.wordAndCharacterRevisionMatrixAndPinnedRevisionBehavior` xác nhận `fetchedWord.has("audio") == false` và `fetchedWord.has("images") == false`; rà soát toàn bộ 16 routes trong `/v3/api-docs` và `contracts/openapi/content-management.json`.
**Root cause analysis:** Thiết kế Task 05 chỉ định nghĩa các endpoint ghi `PUT` trả về `RevisionMediaView`, bỏ sót endpoint `GET` hoặc mở rộng read model cho trạng thái media của revision.
**Business impact:** Task 06 pipeline không thể resume/reconcile an toàn khi `PUT` mất response; đặc biệt nếu chạy `PUT /words/{id}/audio` mà không đọc được audio hiện hữu, pipeline sẽ **ghi đè xóa mất toàn bộ audio thủ công** do ADMIN thêm trước đó.
**Recommended solution:** Bổ sung `GET /api/v1/admin/words/{id}/media?draftId=...(&revisionNo=...)` và `GET /api/v1/admin/characters/{id}/media(?revisionNo=...)` trả về `RevisionMediaView` (hoặc tích hợp read-only media view vào `WordDraft`/`RevisionView`/`CharacterRevision` sau khi Tech Lead duyệt contract).
**Regression test proposal:** Test E2E mô phỏng mất response của `PUT /words/{id}/audio`, gọi endpoint `GET` mới để reconcile và merge thêm TTS audio mà vẫn giữ nguyên NATIVE audio thủ công.
**Blocking Task 06:** Yes

---

## MEDIA-QA-003
**Title:** `LocalMediaStorage` và `LocalMediaStaging` không chặn được Windows NTFS Junction / Reparse Point (`mklink /J`)

**Severity:** High
**Priority:** P1
**Status:** Confirmed
**Affected subtask:** 05.04, 05.05, 05.06
**Affected file:** [LocalMediaStorage.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/storage/LocalMediaStorage.java#L93-L98), [LocalMediaStaging.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/storage/LocalMediaStaging.java#L22-L31)
**Class / Method / Line:** `LocalMediaStorage.checkDirectory` (L93-98), `LocalMediaStorage.resolve` (L65-80), `LocalMediaStaging.directory` (L22-31)
**Related business rule:** `MEDIA_MANAGEMENT.md`: chỉ ghi/đọc bên trong private storage root được cấu hình, từ chối mọi symlink/reparse point thoát ra ngoài root.
**Preconditions:** Backend chạy trên Windows NTFS (môi trường chạy trực tiếp IntelliJ hiện tại); tồn tại một Windows Directory Junction (`mklink /J`) bên trong `media.storage.root` (ví dụ `audio` hoặc `staging`) trỏ ra thư mục ngoài.
**Steps to reproduce:**
1. Tạo thư mục `outside` và `storageRoot`.
2. Tạo junction `storageRoot\audio -> outside` bằng `cmd /c mklink /J`.
3. Gọi `LocalMediaStorage(storageRoot).store(key, size, stream)` với format `MP3`.
**Expected behavior:** Ném `IOException("Unsafe storage directory")` và không ghi dữ liệu vào `outside`.
**Actual behavior:** `LocalMediaStorage.store(...)` thành công và ghi file `.mp3` trực tiếp vào bên trong `outside\<prefix>\<sha>.mp3`.
**Evidence:** `MediaStorageRecoveryAuditTest.blocksWindowsJunctionInStorageOrStagingDirectory`: `QA_PROBE_WINDOWS_JUNCTION_BYPASSED=true` (`Files.exists(outside.resolve(prefix)) == true`).
**Root cause analysis:** Trên Windows JDK 21, `Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)` trả về `true` đối với NTFS Directory Junction (vì `FILE_ATTRIBUTE_DIRECTORY` được bật), khác với POSIX symlink trả về `false`. Code không kiểm tra `BasicFileAttributes.isOther()` (đánh dấu reparse point trên Windows) hay `toRealPath()`.
**Business impact:** Nếu một thư mục con trong `media.storage.root` bị thay bằng NTFS Junction trên Windows host, backend có thể đọc/ghi file tùy ý ngoài vùng storage quy định.
**Recommended solution:** Kiểm tra `BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);` và từ chối nếu `!attrs.isDirectory() || attrs.isSymbolicLink() || attrs.isOther()`, đồng thời xác minh `target.getParent().toRealPath().startsWith(root.toRealPath())`.
**Regression test proposal:** Giữ test `MediaStorageRecoveryAuditTest.blocksWindowsJunctionInStorageOrStagingDirectory` khẳng định `IOException` và không tồn tại file trong `outside`.
**Blocking Task 06:** Yes (trên môi trường vận hành Windows hiện tại; cần Tech Lead quyết định vá trước khi chạy batch 504 file).

---

## MEDIA-QA-004
**Title:** `StrictMediaUploadCodec.decode` gây HTTP 500 `DataIntegrityViolationException` khi `provenance` chứa `\u0000` hoặc JSONB expansion vượt 16384 bytes

**Severity:** High
**Priority:** P1
**Status:** Confirmed
**Affected subtask:** 05.03
**Affected file:** [StrictMediaUploadCodec.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/validation/StrictMediaUploadCodec.java#L57-L61), [JdbcMediaRepository.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/persistence/JdbcMediaRepository.java#L351-L362), [V18__media_upload_declaration.sql](file:///d:/Lao-Ban-Learning/backend/src/main/resources/db/migration/V18__media_upload_declaration.sql#L18)
**Class / Method / Line:** `StrictMediaUploadCodec.decode` (L59), `JdbcMediaRepository.provenance` (L356)
**Related business rule:** `MEDIA_API_DESIGN.md`: provenance không hợp lệ hoặc vượt quá giới hạn 16 KiB phải bị từ chối với `400 Bad Request`, không được sập 500 hay lộ lỗi SQL.
**Preconditions:** Gọi `POST /api/v1/admin/media/uploads` với token ADMIN hợp lệ.
**Steps to reproduce:**
1. *Trường hợp A*: Gửi `provenance: {"note": "a\u0000b"}`.
2. *Trường hợp B*: Gửi `provenance` là object compact ~15.4 KiB gồm ~2,200 key ngắn (`{"k0":1,"k1":1,...}`).
**Expected behavior:** Cả hai trường hợp trả về `400 Bad Request` (`MEDIA_INVALID`).
**Actual behavior:** Cả hai trường hợp vượt qua `StrictMediaUploadCodec.decode` và `JdbcMediaRepository.provenance`, sau đó PostgreSQL ném `PSQLException` (`unsupported Unicode escape sequence` hoặc `violates check constraint "media_upload_declaration_shape"`), dẫn tới `DataIntegrityViolationException` không được xử lý → lỗi **HTTP 500**.
**Evidence:** `MediaUploadAndCodecAuditTest.detectsProvenanceNullByteAndJsonbExpansionBugs`:
`QA_PROBE_NULL_BYTE_500=true` và `QA_PROBE_JSONB_EXPANSION_500=true`.
**Root cause analysis:**
1. Jackson cho phép ký tự `\u0000` trong JSON string, trong khi PostgreSQL `jsonb` cấm tuyệt đối `\u0000`.
2. `StrictMediaUploadCodec` kiểm tra `provenance.toString()` compact `<= 16000` bytes, nhưng `jsonb::text` của PostgreSQL thêm dấu cách sau `:` và `,` khiến object nhiều key ngắn phình to > 30%, vượt ngưỡng `16384` của `V18`.
**Business impact:** Dữ liệu provenance thu thập từ external sources/metadata trong Task 06 nếu có null byte hoặc nhiều thuộc tính ngắn sẽ gây 500 crash thay vì báo lỗi validation rõ ràng `400`.
**Recommended solution:**
1. Đệ quy kiểm tra mọi key/string trong `provenance` `JsonNode` (từ chối `\u0000`, surrogate lẻ, hoặc control chars không mong muốn).
2. Giảm ngưỡng hoặc ước lượng canonical JSONB expansion (hoặc kiểm tra số node/độ dài cộng thêm `2 * entryCount`), và bổ sung handler cho các lỗi persistence boundary để không bao giờ rò 500 kèm SQL message.
**Regression test proposal:** `MediaUploadAndCodecAuditTest.detectsProvenanceNullByteAndJsonbExpansionBugs` kỳ vọng HTTP `400`.
**Blocking Task 06:** Yes

---

## MEDIA-QA-005
**Title:** `StrictMediaUploadCodec` chấp nhận PNG/JPEG có trailing payload (polyglot) và chuỗi non-SVG / XSS trong `HANZI_WRITER_JSON`

**Severity:** Medium
**Priority:** P1
**Status:** Confirmed
**Affected subtask:** 05.04
**Affected file:** [StrictMediaUploadCodec.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/validation/StrictMediaUploadCodec.java#L130-L145), [StrictMediaUploadCodec.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/validation/StrictMediaUploadCodec.java#L179-L198)
**Class / Method / Line:** `StrictMediaUploadCodec.image` (L130-145), `StrictMediaUploadCodec.stroke` (L179-198)
**Related business rule:** Chống upload file giả mạo/đính kèm payload độc hại và giảm thiểu rủi ro Stored XSS từ stroke JSON.
**Preconditions:** Upload hợp lệ với header PNG/JPEG hoặc cấu trúc array `strokes`/`medians`.
**Steps to reproduce:**
1. Nối chuỗi `<?php echo 'polyglot'; ?>` vào sau byte kết thúc `IEND` của PNG (hoặc `EOI` của JPEG) và gọi `codec.validate(...)`.
2. Gửi `{"strokes":["<script>alert(1)</script>"],"medians":[[[0,0],[1,1]]],"extra":"ignored"}` tới `codec.validate(HANZI_WRITER_JSON, ...)`.
**Expected behavior:** Từ chối file có trailing payload ngoài luồng ảnh hợp lệ; kiểm tra whitelist keys và cú pháp ký tự SVG path cho `strokes` (chỉ cho phép lệnh SVG path hợp lệ, không chứa `<`, `>`, script).
**Actual behavior:** Cả PNG polyglot, JPEG polyglot và JSON chứa `<script>alert(1)</script>` trong `strokes` đều được chấp nhận (`422` không được ném).
**Evidence:** `MediaUploadAndCodecAuditTest`:
`QA_PROBE_PNG_TRAILING_ACCEPTED=true`
`QA_PROBE_JPEG_TRAILING_ACCEPTED=true`
`QA_PROBE_STROKE_NON_SVG_ACCEPTED=true`
**Root cause analysis:** `ImageIO` dừng đọc ngay khi gặp `IEND`/`EOI` mà không kiểm tra `input.getStreamPosition() == b.length`; `stroke()` chỉ kiểm tra `!isBlank()` và không kiểm tra SVG path syntax hay whitelist field. *(Lưu ý: giới hạn về việc không kiểm tra ngữ nghĩa chữ Hán đã được ghi nhận trong `MEDIA_UPLOAD_TEST_GUIDE.md`, nhưng phòng thủ polyglot và XSS là khiếm khuyết thực tế cần bổ sung.)*
**Business impact:** Cho phép lưu trữ ảnh chứa dữ liệu ẩn đính kèm hoặc stroke JSON chứa payload XSS nếu client tương lai render không escape.
**Recommended solution:** Với PNG/JPEG kiểm tra đã đọc hết luồng (`IEND` / `FF D9` là kết thúc file); với `HANZI_WRITER_JSON` kiểm tra whitelist top-level fields và regex SVG path hợp lệ trên mỗi phần tử `strokes`.
**Regression test proposal:** Bổ sung assertion từ chối `422` cho PNG/JPEG có trailing bytes và stroke chứa ký tự ngoài SVG path.
**Blocking Task 06:** No (Task 06 chủ yếu nhập MP3, nhưng nên xử lý trước khi mở upload ảnh/stroke diện rộng).

---

## MEDIA-QA-006
**Title:** Circular module dependency giữa `content` và `media`, rò rỉ Jackson vào tầng `media.application`, và thiếu quy tắc ArchUnit cho `media`

**Severity:** Medium
**Priority:** P2
**Status:** Confirmed
**Affected subtask:** 05.06, 05.07, 05.08, 05.09
**Affected file:** [MediaAssociationServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssociationServiceImpl.java#L4-L5), [MediaAssetServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssetServiceImpl.java#L3), [AssetView.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/model/AssetView.java#L3), [ModuleArchitectureTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/architecture/ModuleArchitectureTest.java#L35-L40)
**Class / Method / Line:** Imports ở các file nêu trên
**Related business rule:** `AGENTS.md` & `BACKEND_MODULE_STRUCTURE.md`: Clean Architecture, ranh giới module rõ ràng, application không phụ thuộc thư viện serialization infrastructure.
**Preconditions:** Inspection mã nguồn + kiểm tra `ModuleArchitectureTest`.
**Steps to reproduce:** Kiểm tra import giữa package `com.laoban.content` và `com.laoban.media`.
**Expected behavior:** Phụ thuộc giữa các module theo một chiều qua `port.in`; tầng `application` không import Jackson `ObjectMapper`/`JsonNode`.
**Actual behavior:** `content.application.service` phụ thuộc `media.application.port.in.RevisionMediaInheritance`, đồng thời `media.application.service.MediaAssociationServiceImpl` phụ thuộc ngược `content.application.port.out.*` và `content.domain.ContentRules`. `MediaAssetServiceImpl` và `AssetView` dùng `ObjectMapper`/`JsonNode` trực tiếp.
**Evidence:** Static code review + [ModuleArchitectureTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/architecture/ModuleArchitectureTest.java).
**Root cause analysis:** Khi tích hợp revision, `MediaAssociationServiceImpl` gọi trực tiếp repository của `content` thay vì gọi một input port điều phối của `content`, và chưa thêm rule ArchUnit cho `..media..`.
**Business impact:** Tăng độ kết dính giữa hai module cốt lõi; nếu `content` thay đổi cấu trúc revision, logic lắp revision trong `MediaAssociationServiceImpl` dễ bị lệch pha.
**Recommended solution:** Đóng gói provenance JSON qua outbound codec port (như `ingestion`), tách luồng lắp revision về `content` hoặc tạo shared/mediating contract một chiều, và bổ sung ArchUnit rules kiểm soát phụ thuộc cho `..media..`.
**Regression test proposal:** Bổ sung `@ArchTest` trong `ModuleArchitectureTest` cấm vòng phụ thuộc `content ↔ media` và cấm Jackson trong `..application..`.
**Blocking Task 06:** No

---

## MEDIA-QA-007
**Title:** Sai lệch giữa Swagger runtime (`/v3/api-docs`), OpenAPI chính thức (`content-management.json`) và tài liệu draft (`media-management.openapi.json`)

**Severity:** Medium
**Priority:** P2
**Status:** Confirmed
**Affected subtask:** 05.01, 05.03, 05.04, 05.06, 05.08, 05.09
**Affected file:** [MediaUploadController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaUploadController.java), [MediaAssetController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaAssetController.java), [content-management.json](file:///d:/Lao-Ban-Learning/contracts/openapi/content-management.json), [media-management.openapi.json](file:///d:/Lao-Ban-Learning/contracts/drafts/media-management.openapi.json)
**Class / Method / Line:** `MediaUploadController.initialize`, `MediaUploadController.stage`, `MediaAssetController.preview`
**Related business rule:** Tài liệu OpenAPI, Swagger runtime và Controller phải nhất quán về schema, content-type và response codes.
**Preconditions:** Khởi động backend profile `local` (`springdoc.api-docs.enabled=true`).
**Steps to reproduce:** Truy vấn `GET http://127.0.0.1:8080/v3/api-docs` và so sánh với `contracts/openapi/content-management.json`.
**Expected behavior:** Swagger runtime hiển thị đúng `requestBody` (`UploadDeclaration` JSON / `application/octet-stream` binary), status `201`, MIME types của `/preview`, và `altText` khai báo `nullable: true`.
**Actual behavior:**
- Swagger `/v3/api-docs` thiếu hoàn toàn `requestBody` cho `POST /media/uploads` và `PUT /media/uploads/{id}/content`, thiếu status `201`.
- `/media/{id}/preview` trong Swagger trả `*/*` `format: byte` thay vì danh sách binary MIME.
- `AssetView.provenance` sinh schema `JsonNode` trong Swagger.
- Trong `content-management.json`, `Image.altText` thiếu `"nullable": true` dù Java trả `"altText": null`.
- `contracts/drafts/media-management.openapi.json` vẫn ghi `"not live routes"` dù 16 route đã lên `content-management.json`.
**Evidence:** Output JSON thực tế từ `http://127.0.0.1:8080/v3/api-docs`.
**Root cause analysis:** Controller nhận `HttpServletRequest` trực tiếp không kèm OpenAPI `@RequestBody` annotation; `ContentApiContractTest` mới kiểm tra danh sách path+method chứ chưa kiểm tra schema/requestBody parity.
**Business impact:** Gây khó khăn khi dùng Swagger UI để kiểm thử thủ công hoặc sinh client SDK từ `/v3/api-docs`.
**Recommended solution:** Bổ sung annotation `@io.swagger.v3.oas.annotations.parameters.RequestBody` / `@ApiResponse` trên controller và đồng bộ `nullable: true` trong OpenAPI JSON.
**Regression test proposal:** Mở rộng `ContentApiContractTest` kiểm tra cả status code và request/response schema cơ bản.
**Blocking Task 06:** No

---

## MEDIA-QA-008
**Title:** Thiếu background cleanup/GC cho staging & orphan finalized files; `GET /media/{id}/preview` giữ khóa `FOR UPDATE` khi đọc đĩa

**Severity:** Medium
**Priority:** P2
**Status:** Confirmed
**Affected subtask:** 05.05, 05.06
**Affected file:** [MediaUploadServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaUploadServiceImpl.java), [MediaAssetServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssetServiceImpl.java#L71)
**Class / Method / Line:** `MediaAssetServiceImpl.preview` (L71), `MediaUploadServiceImpl`
**Related business rule:** Quản lý tài nguyên đĩa cục bộ an toàn khi vận hành batch lớn và tránh giữ lock DB kéo dài trong lúc thực hiện disk I/O.
**Preconditions:** Upload bị bỏ dở sau `stage`, hoặc DB rollback sau `storage.store(...)`, hoặc nhiều request `preview` đồng thời trên cùng asset.
**Steps to reproduce:**
1. Stage file 5 MiB rồi không gọi `complete` và không gọi `GET /uploads/{id}` sau khi hết hạn 1 giờ.
2. Gửi nhiều request `GET /media/{id}/preview` đồng thời.
**Expected behavior:** Có cơ chế/command dọn staging quá hạn (đã `EXPIRED` hoặc quá `expires_at`) và kiểm tra/dọn orphan; `preview` dùng `FOR SHARE` để không chặn nhau.
**Actual behavior:** Không có scheduler/GC dọn staging quá hạn (`MEDIA_UPLOAD_TEST_GUIDE.md` có ghi nhận giới hạn này); `MediaAssetServiceImpl.preview` gọi `find(id, true)` (`FOR UPDATE OF a`), tuần tự hóa toàn bộ request `preview` và giữ row lock trong khi đọc/hash tới 5 MiB trên đĩa.
**Evidence:** `MediaStorageRecoveryAuditTest` xác nhận file finalized sau audit rollback nằm lại trên đĩa nếu không retry `complete`; source inspection `MediaAssetServiceImpl.java:71`.
**Root cause analysis:** Scheduler cleanup chưa được triển khai trong Task 05; `preview` dùng chung helper `find(id, true)` dùng `FOR UPDATE` thay vì phân biệt `FOR SHARE`.
**Business impact:** Khi Task 06 import 504+ audio (hoặc lỗi giữa chừng rồi chạy lại với key mới), thư mục `staging/` và file orphan có thể tích tụ dung lượng đĩa nếu không có job dọn dẹp; `preview` đồng thời sẽ bị nghẽn theo lock.
**Recommended solution:** Đổi `preview` sang `FOR SHARE` (vẫn chặn `archive` `FOR UPDATE`, nhưng cho phép nhiều `preview` chạy song song); bổ sung scheduled/admin job chuyển upload quá hạn sang `EXPIRED` và dọn staging tương ứng trước Task 06/sớm sau Task 05.
**Regression test proposal:** Test concurrent `preview` không chặn nhau + test batch expiry cleanup.
**Blocking Task 06:** No (nhưng là điều kiện khuyến nghị trước khi vận hành batch lớn lặp lại nhiều lần).

---

## MEDIA-QA-009
**Title:** Truy vấn `JdbcMediaRepository.coverage` thực hiện `Nested Loop` loại bỏ `260,064` dòng ngay ở mức 504 từ

**Severity:** Medium
**Priority:** P2
**Status:** Confirmed
**Affected subtask:** 05.10
**Affected file:** [JdbcMediaRepository.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/persistence/JdbcMediaRepository.java#L236-L260)
**Class / Method / Line:** `JdbcMediaRepository.coverage` (L236-260)
**Related business rule:** Hiệu năng mở rộng lâu dài cho Dictionary lớn (10.000 – 100.000+ từ).
**Preconditions:** Draft chứa 504 từ đã gắn 1 audio/từ.
**Steps to reproduce:** Chạy `EXPLAIN (ANALYZE, BUFFERS)` cho câu truy vấn CTE trong `JdbcMediaRepository.coverage` trên PostgreSQL 17.
**Expected behavior:** Query join trực tiếp từ tập từ `w` (`release_words` của `release_id`) vào `word_revision_media` qua index `(word_id, revision_no, asset_id)` rồi kiểm tra `media_assets` theo PK `id`, không phát sinh join filter loại bỏ hàng trăm nghìn dòng.
**Actual behavior:** PostgreSQL chọn bắt đầu `CTE wm` từ `eligible` (`media_assets_state_idx`) → `word_media_asset_idx` → `Nested Loop` với `CTE w` (504 dòng), loại bỏ **260,064** dòng (`Rows Removed by Join Filter: 260064`), tốn 39.4 ms / 42.9 ms ngay ở 504 từ (dù chỉ có 1 asset dùng chung).
**Evidence:** Output `EXPLAIN (ANALYZE, BUFFERS)` từ `MediaRevisionCoverageE2EAuditTest.benchmark504WordsAndExplainAnalyze`.
**Root cause analysis:** Cấu trúc CTE `eligible` + `JOIN eligible` khiến planner ước lượng sai cardinality (ước lượng `eligible` = 1 row và `w` = 6 rows) khi dùng `USING(word_id, revision_no)` kết hợp multi-CTE.
**Business impact:** Nếu hệ thống có 50.000 từ và hàng chục nghìn asset đã duyệt, phép `Nested Loop` giữa `word_revision_media` và CTE `w` sẽ tăng theo $O(N^2)$ nếu planner tiếp tục ước lượng sai, gây chậm API coverage hoặc nghẽn DB CPU.
**Recommended solution:** Viết lại query `coverage` bỏ CTE `eligible` tách rời hoặc dùng `JOIN word_revision_media m ON m.word_id = w.word_id AND m.revision_no = w.revision_no JOIN media_assets a ON a.id = m.asset_id AND a.status='READY' AND a.review_status='APPROVED' AND a.rights_status='CLEARED'` (hoặc `MATERIALIZED` CTE cho `w` / `HASH JOIN`), và kiểm chứng lại bằng `EXPLAIN ANALYZE` với 50.000 từ.
**Regression test proposal:** Benchmark test kiểm tra execution time & `EXPLAIN` plan không dùng `Nested Loop` cross-product trên 10.000+ từ.
**Blocking Task 06:** No (ở mức 504 từ chỉ mất ~26–43 ms, nhưng cần sửa trước khi mở rộng Dictionary).

---

## MEDIA-QA-010
**Title:** Một số điểm không đồng nhất nhỏ về HTTP status, validation khoảng trắng và `clock_timestamp()` trong SQL

**Severity:** Low
**Priority:** P3
**Status:** Confirmed
**Affected subtask:** 05.03, 05.04, 05.05, 05.08, 05.09, 05.10
**Affected file:** [MediaAssociationServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssociationServiceImpl.java#L43-L54), [MediaAssociationServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssociationServiceImpl.java#L133), [JdbcMediaRepository.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/persistence/JdbcMediaRepository.java#L93-L103)
**Class / Method / Line:** `MediaAssociationServiceImpl.coverage` (L133), `MediaAssociationServiceImpl.imageRules` (L53), `JdbcMediaRepository.markUploaded`/`complete` (L93-103)
**Related business rule:** Nhất quán API contract và phòng thủ biên thời gian.
**Preconditions:** Gọi API coverage với `draftId` thuộc level khác; gửi `strokeVersion`/`altText` có khoảng trắng đầu/cuối; hoặc upload ở sát ranh giới microsecond của `expires_at`.
**Steps to reproduce:**
1. Gọi `GET /api/v1/admin/levels/{otherLevelId}/media-coverage?draftId={draftId}`.
2. Gửi `strokeVersion: " v1 "` hoặc `altText: "   "`.
3. Kiểm tra SQL `SET uploaded_at=clock_timestamp() ... WHERE ... expires_at>clock_timestamp()`.
**Expected behavior:** `draftId` không thuộc level trả `409 Conflict` (như `LevelServiceImpl`/`TopicServiceImpl`); `strokeVersion` strip/reject whitespace thừa; `UPDATE` dùng cùng 1 snapshot `clock_timestamp()` (hoặc `RETURNING` / CTE `now`) để không bao giờ vi phạm `CHECK (uploaded_at <= expires_at)`.
**Actual behavior:** `coverage` trả `404`; `strokeVersion` giữ nguyên khoảng trắng đầu/cuối; `clock_timestamp()` gọi 2 lần độc lập trong 1 `UPDATE`.
**Evidence:** Static code review + `MediaRevisionCoverageE2EAuditTest` (khẳng định `404` ở `coverage`).
**Root cause analysis:** Thiếu chuẩn hóa chung giữa các service và SQL time evaluation.
**Business impact:** Thấp; ít xảy ra trong vận hành thông thường.
**Recommended solution:** Chuẩn hóa status `409` (hoặc giữ `404` nếu contract cố định rõ), strip/validate whitespace ở `strokeVersion`/`altText`, dùng biến/CTE thời gian đơn trong `markUploaded`/`complete`.
**Regression test proposal:** Unit/integration tests cho boundary whitespace và level-draft mismatch.
**Blocking Task 06:** No
