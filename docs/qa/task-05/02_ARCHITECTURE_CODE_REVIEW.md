# 02. Architecture & Static Code Review — Task 05

## 1. Đánh giá Clean Architecture & Modular Monolith

### 1.1. Những điểm làm tốt
- **Controllers**: [MediaUploadController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaUploadController.java), [MediaAssetController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaAssetController.java), và [MediaAssociationController.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/api/MediaAssociationController.java) đều chỉ có 1 constructor duy nhất inject interface từ `com.laoban.media.application.port.in` (khớp quy chuẩn `AGENTS.md` và `ModuleArchitectureTest`).
- **Domain Purity**: Các class trong `com.laoban.media.domain` (`MediaFormat`, `MediaType`, `MediaAssetState`, `MediaUploadStatus`, `StorageKey`, `StoredObject`, `MediaDeclaration`, `MediaException`) hoàn toàn thuần Java, không phụ thuộc Spring Framework, Jakarta hay JDBC.
- **Transaction Boundaries**: Mọi transaction (`@Transactional`, `REPEATABLE_READ`, `MANDATORY` ở `RevisionMediaInheritanceImpl`) đều đặt ở tầng Application Service, không rò rỉ sang Controller hay Repository Adapter.
- **Profile & Feature Flag Isolation**: Toàn bộ Media HTTP controllers, services và local storage beans được gắn `@Profile("local | test")` và `@ConditionalOnProperty(name = {"identity.enabled", "media.storage.enabled"}, havingValue = "true")`. Profile production (`!local & !test`) dùng filter chain `denyAll` cho mọi route admin.

### 1.2. Các vấn đề kiến trúc phát hiện (Không bị ArchUnit bắt)
1. **Circular Module Dependency giữa `content` và `media` (`MEDIA-QA-006`)**:
   - `content.application.service` (`VocabularyServiceImpl`, `CharacterServiceImpl`, `RevisionServiceImpl`) phụ thuộc vào `com.laoban.media.application.port.in.RevisionMediaInheritance`.
   - Ngược lại, `media.application.service.MediaAssociationServiceImpl` phụ thuộc thẳng vào `com.laoban.content.application.port.out.*` (`WordRepository`, `CharacterRepository`, `DraftRepository`) và `com.laoban.content.domain.ContentRules`.
   - Điều này tạo **phụ thuộc vòng giữa hai bounded context `content` ↔ `media`**, đồng thời vi phạm quy tắc đóng gói của chính repo (so sánh với `ingestion`: [ModuleArchitectureTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/architecture/ModuleArchitectureTest.java#L37-L39) cấm `ingestion` đụng tới `content.application.port.out` / `content.domain`, nhưng lại không có rule tương tự cho `media`).
   - Hệ quả: `MediaAssociationServiceImpl` sao chép/tự lắp ghép logic tạo revision (`words.append`, `words.insertCharacterLinks`, `words.attach`, `drafts.bump`, `characters.append`) thay vì ủy quyền qua một use-case / port của `content`. Nếu sau này `content` thêm cột/bảng con mới gắn với `word_revisions` (ví dụ `pronunciation_variants`), `MediaAssociationServiceImpl` rất dễ quên không copy dữ liệu mới đó!

2. **Rò rỉ Jackson vào tầng Application & Model (`MEDIA-QA-006`)**:
   - [MediaAssetServiceImpl.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/service/MediaAssetServiceImpl.java#L3) import `com.fasterxml.jackson.databind.ObjectMapper` và `JsonProcessingException`.
   - [AssetView.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/model/AssetView.java#L3) dùng `JsonNode` cho trường `provenance`.
   - [MediaRecords.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/application/model/MediaRecords.java#L48) dùng `@com.fasterxml.jackson.annotation.JsonProperty("totalPages")`.
   - Khác với `ingestion` (đóng gói Jackson qua `ImportPayloadCodec` / `ImportRowCodec`), tầng `application` của `media` đang gắn chặt với thư viện serialization của tầng web/infrastructure, thậm chí làm lộ `#/components/schemas/JsonNode` vào Swagger `/v3/api-docs`.

---

## 2. Đánh giá Java Code Quality (SOLID, Complexity, Resource, Thread Safety)

### 2.1. Điểm mạnh
- **Resource Management**: `StrictMediaUploadCodec.image` đóng `ImageInputStream` bằng try-with-resources và gọi `reader.dispose()` trong `finally`. `LocalMediaStorage.store` ghi qua file tạm `.upload-*.tmp`, gọi `FileChannel.force(true)` trước `Files.createLink` và dọn file tạm trong `finally`.
- **Null Safety & Bounds**: `readBounded` không tin `Content-Length` do client gửi mà chặn cả lúc đọc stream (`body.readNBytes(limit + 1)`), tránh OOM khi gửi chunked transfer-encoding.
- **Lock Ordering**: Khóa `media_assets` trong `lockAssets(...)` và `RevisionMediaInheritanceImpl.eligible(...)` luôn được sắp xếp theo thứ tự tăng dần UUID (`ids.stream().distinct().sorted()`), triệt tiêu deadlock khi gắn nhiều asset đồng thời.

### 2.2. Vấn đề Code Quality & Maintainability
1. **Formatting / Readability vi phạm `AGENTS.md`**:
   - Nhiều file mới (`MediaAssetController.java`, `MediaAssociationController.java`, `MediaAssetServiceImpl.java`, `MediaAssociationServiceImpl.java`) viết dồn nhiều statement trên 1 dòng (ví dụ: `this.repository=repository; this.storage=storage; this.audit=audit; this.json=json;`, `if(...)throw ...;`), trái quy tắc `"one statement per line, readable indentation"` trong `AGENTS.md`.
2. **Duplication giữa `MediaAssociationServiceImpl` và `RevisionMediaInheritanceImpl`**:
   - Logic `eligible(...)` + `lockAssets(...)` (lọc `READY + APPROVED + CLEARED` dưới `FOR UPDATE OF a` theo thứ tự UUID) và vòng lặp copy links tồn tại ở cả hai class với cấu trúc gần giống hệt nhau.
3. **Cập nhật Constructor không đồng bộ Test (`MEDIA-QA-001`)**:
   - `VocabularyServiceImpl` đổi constructor lên 5 tham số ở commit `513914f`, nhưng [VocabularyServiceTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/content/VocabularyServiceTest.java#L13) vẫn gọi constructor 4 tham số → lỗi biên dịch toàn cục.
4. **Hardcoded / Magic Numbers & Configuration**:
   - Thời hạn upload `interval '1 hour'` hardcode trong SQL `JdbcMediaRepository.insertUpload`; `MAX_DECLARATION = 64 * 1024`, giới hạn `provenance` `16000` vs `16384`, pagination max `page <= 10000`, `size <= 100`, `items <= 100` rải rác giữa Controller annotation (`@Size(max=100)`), Service (`16000`), Repository (`16384`), và SQL (`V18`).
5. **Memory Allocation khi Upload / Preview**:
   - `MediaUploadServiceImpl.stage`, `complete` và `MediaAssetServiceImpl.preview` đều nạp toàn bộ `byte[]` vào heap (`readNBytes`, max 5 MiB mỗi file). Ở mức tải vừa phải (vài chục request đồng thời) 5 MiB vẫn an toàn, nhưng `preview` giữ khóa `FOR UPDATE OF a` trong suốt quá trình đọc đĩa & tính SHA-256 (nên dùng `FOR SHARE`, giảm tranh chấp đọc đồng thời).
6. **Double `clock_timestamp()` trong SQL (`MEDIA-QA-010`)**:
   - `JdbcMediaRepository.markUploaded` và `complete` gọi `clock_timestamp()` cả ở `SET` và `WHERE`. Nếu đồng hồ tiến sang microsecond vượt ngưỡng `expires_at` giữa lúc đánh giá `WHERE` và `SET`, PostgreSQL CHECK constraint sẽ ném `DataIntegrityViolationException` (500) thay vì trả `false` (409).

---

## 3. Phân tích Cross-Module Integration (Tất cả luồng tạo Revision)

Qua rà soát toàn bộ `backend/src/main` cho `word_revisions`, `character_revisions`, và `release_words`, hệ thống có tổng cộng **9 điểm tạo/gắn revision**:

| # | Luồng nghiệp vụ | Method | Có kế thừa Media không? | Nhận xét |
|---|---|---|---|---|
| 1 | Tạo từ mới | `VocabularyServiceImpl.create` | Không (từ mới chưa có media) | Đúng nghiệp vụ. |
| 2 | Sửa từ vựng | `VocabularyServiceImpl.update` → `save` | Có (`media.copyWord`) nếu `hanzi`, `pinyin`, `traditional` không đổi | Đúng quy định. Nếu bất kỳ trường nào trong 3 trường trên đổi → bỏ hết cả `AUDIO` lẫn `IMAGE` (đúng `MEDIA_INTEGRATION_TEST_GUIDE.md`). |
| 3 | Khôi phục revision từ vựng | `RevisionServiceImpl.restore` | Có (`media.copyWord` từ `revision` nguồn) | Đúng nghiệp vụ. Asset `REJECTED`/`RESTRICTED`/`ARCHIVED` bị lọc bỏ, không phục hồi. |
| 4 | Liên kết chữ Hán vào từ | `CharacterServiceImpl.link` | Có (`media.copyWord`) | Đúng nghiệp vụ. |
| 5 | Gắn/thay audio từ vựng | `MediaAssociationServiceImpl.wordAudio` | Giữ `IMAGE` hợp lệ từ revision cũ | Đúng nghiệp vụ. |
| 6 | Gắn/thay ảnh từ vựng | `MediaAssociationServiceImpl.wordImages` | Giữ `AUDIO` hợp lệ từ revision cũ | Đúng nghiệp vụ. |
| 7 | Tạo chữ Hán mới | `CharacterServiceImpl.create` | Không (chữ mới) | Đúng nghiệp vụ. |
| 8 | Sửa chữ Hán | `CharacterServiceImpl.update` | Có (`media.copyCharacter`) theo reading còn giữ & stroke nếu `traditional`/`strokeCount` không đổi | Đúng nghiệp vụ. |
| 9 | Gắn/thay audio hoặc stroke chữ Hán | `MediaAssociationServiceImpl.characterAudio`/`characterStroke` | Giữ slot còn lại hợp lệ | Đạt. Lưu ý: `word_character_links` ghim `(character_id, character_revision_no)` cụ thể nên từ đã liên kết trước đó vẫn trỏ về character revision cũ cho tới khi re-link tường minh. |
| 10 | Tạo draft từ bản đã phát hành | `JdbcLevelRepository.createDraft(..., true)` | Giữ nguyên `release_words` trỏ `(word_id, revision_no)` cũ | Không tạo revision mới, giữ nguyên liên kết media lịch sử. |
| 11 | Import từ vựng batch | `ImportExecutionServiceImpl.execute` | Gọi `vocabulary.create(...)` | Tạo từ mới, không ảnh hưởng revision cũ. |

**Kết luận phần tích hợp revision**: Không có luồng tạo revision mới nào bị bỏ sót việc gọi `RevisionMediaInheritance` (các luồng tạo revision mới đều gọi đúng trong cùng transaction). Tuy nhiên, `VocabularyServiceTest.java` bị bỏ sót cập nhật constructor là lỗi build cần xử lý ngay, và thiếu API đọc lại media của revision hiện tại là lỗ hổng vận hành nghiêm trọng đối với Task 06.
