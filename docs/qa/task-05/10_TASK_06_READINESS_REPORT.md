# 10. Task 06 Readiness Assessment — Đánh giá mức độ sẵn sàng cho Hybrid Audio Import Pipeline

Mục tiêu của Task 06 là tiếp nhận và gắn hàng trăm file audio thật (504+ từ HSK1, bao gồm Native và TTS) vào hệ thống thông qua các Admin API vừa xây dựng ở Task 05.

---

## 1. Bảng đánh giá theo từng tiêu chí sẵn sàng

| # | Tiêu chí đánh giá | Trạng thái | Phân tích chi tiết & Bằng chứng |
|---|---|---|---|
| 1 | **Upload API đã ổn định chưa?** | **CHƯA ĐẠT** | Luồng upload cơ bản chạy tốt nhưng: (a) `mvn -B verify` không compile được (`MEDIA-QA-001`); (b) `provenance` chứa `\u0000` hoặc object nhiều key ~15.4 KiB gây **HTTP 500** (`MEDIA-QA-004`); (c) Windows NTFS Junction không bị chặn ở `LocalMediaStorage`/`LocalMediaStaging` (`MEDIA-QA-003`). |
| 2 | **Có thể resume sau khi mất kết nối không?** | **CHỈ ĐẠT MỘT PHẦN (Upload: Có / Association: KHÔNG)** | - **Upload**: Nếu Task 06 lưu `Idempotency-Key` cục bộ trước khi gọi `POST /media/uploads`, khi replay `POST /uploads` và `POST /complete` sẽ khôi phục được trạng thái và `assetId`.<br>- **Association (`MEDIA-QA-002`)**: Nếu `PUT /words/{id}/audio` hoặc `PUT /characters/{id}/audio` đã commit ở server nhưng client mất HTTP response, **KHÔNG CÓ API NÀO** để đọc lại danh sách audio hiện tại của `currentRevisionNo` để kiểm tra lệnh `PUT` trước đã gắn đúng audio chưa! |
| 3 | **Idempotency có hoạt động xuyên suốt quá trình import không?** | **CÓ cho Upload / THIẾU cho Association** | `POST /media/uploads` idempotent theo `(actor, Idempotency-Key)` + deep JSONB equality; `PUT /content` và `POST /complete` idempotent. Nhưng `PUT /words/{id}/audio` dùng `expectedRevisionNo` (optimistic concurrency) nên khi retry sau mất response sẽ bị `409 Conflict`, buộc client phải đọc lại state — mà hiện tại thiếu GET endpoint để đọc media state! |
| 4 | **Importer có thể nhận biết asset hoặc association đã được tạo không?** | **Asset: Có / Association: KHÔNG** | Importer có thể lọc asset đã upload qua `GET /api/v1/admin/media?sha256=...` (hoặc giữ `Idempotency-Key` trong checkpoint local). Nhưng với association trên một Word/Character revision, không có API đọc danh sách media của revision (`MEDIA-QA-002`). |
| 5 | **Source ID Mapping có thể đối chiếu với current draft revision không?** | **CÓ** | `GET /api/v1/admin/imports/source-mappings?sourceName=...&sourceId=...` trả `wordId`, original `revisionNo`, `hanzi`, `pinyin`; sau đó gọi `GET /api/v1/admin/words/{wordId}?draftId={draftId}` để lấy `revisionNo`, `hanzi`, `pinyin` hiện tại trong draft. |
| 6 | **Có đủ API đọc lại trạng thái để reconcile khi request mất response không?** | **KHÔNG (`MEDIA-QA-002`)** | Thiếu hoàn toàn `GET /api/v1/admin/words/{id}/media` và `GET /api/v1/admin/characters/{id}/media` (hoặc trường `audio`/`images`/`strokeData` trong `WordDraft`/`RevisionView`/`CharacterRevision`). `GET /media/{id}/references` thiếu metadata slot (`reading`, `locale`, `isDefault`). |
| 7 | **Có nguy cơ association thay thế toàn bộ audio hiện hữu không?** | **CÓ — RỦI RO CAO** | `PUT /words/{id}/audio` và `PUT /characters/{id}/audio` luôn **thay thế toàn bộ AUDIO slot** của revision. |
| 8 | **Có thể giữ lại audio do ADMIN bổ sung thủ công không?** | **KHÔNG AN TOÀN (`MEDIA-QA-002`)** | Do không đọc được danh sách `Audio` hiện có trên revision trước khi gọi `PUT`, Task 06 pipeline không thể merge audio mới với audio do ADMIN thêm thủ công mà không làm mất audio thủ công đó! |
| 9 | **Quyền sử dụng và provenance có được bảo toàn không?** | **CÓ** | `media_objects` deduplicate theo `(format, sha256)` còn `media_assets` tách riêng `source_type`, `provider`, `source_reference`, `license_reference`, `provenance`, `review_status`, `rights_status` (bất biến ở DB trigger). Asset mới luôn ở trạng thái `PENDING_REVIEW` + `PENDING`, không tự động duyệt. |
| 10 | **Import thất bại giữa chừng có thể phục hồi không?** | **CHƯA ĐẦY ĐỦ** | Upload stage/complete phục hồi được nếu có checkpoint `Idempotency-Key`; nhưng bước gắn association không reconcile được do thiếu GET media của revision, và các upload bỏ dở để lại file trong `staging/` vì chưa có background cleanup job (`MEDIA-QA-008`). |
| 11 | **Có nguy cơ tạo hàng trăm asset hoặc revision trùng lặp khi chạy lại pipeline không?** | **CÓ NGUY CƠ** | Nếu pipeline mất checkpoint `Idempotency-Key` hoặc sinh `Idempotency-Key` ngẫu nhiên mỗi lần chạy mà không query `GET /media?sha256=...` trước, mỗi lần chạy lại sẽ tạo thêm hàng trăm `media_assets` mới trỏ cùng `media_objects` (và tạo thêm revision mới nếu không kiểm tra được media đã gắn trên revision hiện tại!). |
| 12 | **Local Storage có đủ cơ chế bảo vệ và quản lý lỗi không?** | **CHƯA ĐẦY ĐỦ (`MEDIA-QA-003`, `MEDIA-QA-008`)** | Tốt về atomic hard-link no-replace, fsync, không ghi đè file hỏng; nhưng trên Windows NTFS chưa chặn Junction (`MEDIA-QA-003`) và chưa có GC dọn staging/orphan files (`MEDIA-QA-008`). |
| 13 | **Coverage có đủ thông tin để xác minh kết quả import không?** | **ĐỦ Ở MỨC TỔNG HỢP** | `GET /levels/{id}/media-coverage?draftId=...` phân tách rõ `totalWords`, `wordsWithAudio`, `wordsWithDefaultAudio`, `wordsWithNativeDefault`, `wordsWithTtsDefault`, `totalLinkedCharacters`, `charactersWithAudio`, và chỉ đếm link có asset `READY+APPROVED+CLEARED`. Tuy nhiên cần lưu ý coverage đếm distinct character revisions, không kiểm tra file vật lý trên đĩa, và câu SQL cần tối ưu cho scale lớn (`MEDIA-QA-009`). |

---

## 2. Danh sách yêu cầu BẮT BUỘC hoàn thành trước khi mở Task 06

1. **[P0 - Blocker `MEDIA-QA-001`]** Sửa `VocabularyServiceTest.java` theo constructor 5 tham số mới của `VocabularyServiceImpl` để `mvn -B verify` và CI xanh 100% trên đúng commit nghiệm thu.
2. **[P0 - Blocker `MEDIA-QA-002`]** Bổ sung API đọc trạng thái media của Word/Character revision (ví dụ `GET /api/v1/admin/words/{id}/media?draftId=...(&revisionNo=...)` và `GET /api/v1/admin/characters/{id}/media(?revisionNo=...)`, hoặc nhúng vào `WordDraft`/`RevisionView`/`CharacterRevision`), cập nhật OpenAPI + Postman + contract tests. Điều này là **bắt buộc** để Task 06:
   - Reconcile an toàn khi `PUT` mất response;
   - Đọc audio thủ công hiện có để merge thay vì ghi đè xóa mất.
3. **[P1 - Blocker `MEDIA-QA-004`]** Chặn `\u0000` và tính toán đúng kích thước PostgreSQL JSONB trong `StrictMediaUploadCodec.decode` (trả `400` thay vì `500`), đồng thời bổ sung handler an toàn tránh rò 500 từ constraint DB.
4. **[P1 - Blocker trên Windows `MEDIA-QA-003`]** Vá `LocalMediaStorage` và `LocalMediaStaging` để từ chối Windows NTFS Junction / Reparse Point (`BasicFileAttributes.isOther()` + kiểm tra `toRealPath()`).
5. **[Khuyến nghị mạnh trước khi chạy batch 504+ file]**
   - Đổi `MediaAssetServiceImpl.preview` từ `FOR UPDATE` sang `FOR SHARE` (`MEDIA-QA-008`).
   - Có quy trình/command dọn staging của upload đã `EXPIRED` hoặc bỏ dở (`MEDIA-QA-008`).
   - Đảm bảo thiết kế checkpoint của Task 06 pipeline kiểm tra `GET /media?sha256=...` và `GET /words/{id}/media` (sau khi bổ sung) trước khi tạo upload/revision mới để đảm bảo idempotency toàn cục khi chạy lại pipeline.
