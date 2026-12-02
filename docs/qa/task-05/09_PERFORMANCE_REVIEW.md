# 09. Performance & Scalability Review — Task 05

## 1. Kết quả đo thực tế trên môi trường Test (504 từ)
Thực nghiệm trên PostgreSQL 17 (Testcontainers) qua `MediaRevisionCoverageE2EAuditTest.benchmark504WordsAndExplainAnalyze` với dữ liệu tổng hợp **504 từ** gắn 1 audio/từ (trên cùng máy Windows 11 local):

| Metric | Kết quả đo thực tế | Ghi chú |
|---|---|---|
| `JdbcMediaRepository.coverage` (504 từ) | **26 ms** (Java call), **42.919 ms** (`EXPLAIN ANALYZE`, planning 1.234 ms) | Đã chạy thực tế trên PG 17 |
| `JdbcMediaRepository.references` (504 refs, page 0 size 50) | **29 ms** | Dùng `word_media_asset_idx` |
| Upload/Decode/Storage | Nạp toàn bộ `byte[]` vào heap (`readNBytes`) | Giới hạn 512 KiB – 5 MiB/request |

### Chi tiết `EXPLAIN (ANALYZE, BUFFERS)` cho `coverage` tại 504 từ
- `CTE w`: `Bitmap Heap Scan on release_words` (`release_words_pkey`, `actual rows=504`, `Buffers: shared hit=11`, `0.144 ms`).
- `CTE eligible`: `Index Scan using media_assets_state_idx` (`actual rows=6`, `0.033 ms`).
- **Điểm nghẽn phát hiện (`MEDIA-QA-009`)**:
  ```
  CTE wm
    -> Nested Loop (actual time=1.044..39.439 rows=504 loops=1)
       Join Filter: ((w_1.word_id = m.word_id) AND (w_1.revision_no = m.revision_no))
       Rows Removed by Join Filter: 260064
  ```
  PostgreSQL đi từ `eligible` (`6` assets) → `word_media_asset_idx` (`517` rows) → `Nested Loop` qua `CTE w` (`504` rows), loại bỏ **260,064 dòng** và chiếm **92% tổng thời gian truy vấn (39.4 ms / 42.9 ms)** ngay cả khi mới chỉ có 504 từ!

---

## 2. Phân tích mở rộng theo quy mô Dictionary (504 → 10.000 → 50.000 → 100.000+ từ)

*(Lưu ý: Các đánh giá từ 10.000 đến 100.000+ từ dưới đây là **suy luận kiến trúc** dựa trên query plan đo được ở 504 từ và cấu trúc index/code hiện tại; chưa benchmark thực tế ở quy mô 100k.)*

| Hạng mục | 504 từ (HSK1 - Đã đo / Thực tế) | 10.000 – 50.000 từ (Suy luận) | 100.000+ từ (Suy luận) | Rủi ro & Khuyến nghị |
|---|---|---|---|---|
| **Coverage Query (`JdbcMediaRepository.coverage`)** | 26–43 ms, nhưng `Nested Loop` loại 260k dòng | Nếu planner tiếp tục chọn `Nested Loop` giữa `word_revision_media` và `CTE w` với hàng chục nghìn asset, chi phí tăng phi tuyến lên nhiều giây hoặc timeout | Không chịu tải nổi nếu không đổi sang `Hash Join` / join xuất phát từ `w` | Viết lại query join `w -> word_revision_media -> media_assets` bằng PK/composite index, tránh CTE tách rời khiến planner ước lượng sai (`rows=1`). |
| **Asset Pagination (`GET /media`)** | Rất nhanh với vài trăm rows | `OFFSET page * size` vẫn ổn ở các trang đầu (giới hạn `page <= 10000`, `size <= 100`) | Ở `page = 10000`, PostgreSQL phải scan/sort bỏ 1,000,000 rows + chạy `SELECT count(*)` toàn bảng mỗi request; `media_assets_state_idx` có `created_at ASC` trong khi query sort `created_at DESC, id` | Bổ sung keyset/cursor pagination ở phiên bản sau; tạo index `(status, review_status, rights_status, created_at DESC, id)` khớp hướng sort. |
| **Historical References (`GET /media/{id}/references`)** | 29 ms cho 504 refs | Có index `word_media_asset_idx` & `character_media_asset_idx` nên lookup theo `asset_id` là `O(log N + k)` | Nếu 1 asset dùng chung cho hàng vạn từ, `UNION ALL` + `OFFSET` + `count(*)` chậm dần theo độ sâu trang | Chấp nhận được cho từng asset riêng lẻ; cân nhắc cursor pagination nếu một fallback asset gắn cho >10k revisions. |
| **Upload / Preview Memory & Checksum** | Tối đa 5 MiB heap/request; SHA-256 trên 5 MiB ~ vài ms | Nếu 20 ADMIN upload/preview đồng thời ảnh 5 MiB (hoặc decode ảnh 4000×4000 RGBA ~ 64 MiB heap/request), peak heap có thể vượt 1 GiB | Nguy cơ `OutOfMemoryError` dưới concurrency cao với ảnh lớn (Java container limit `MaxRAMPercentage=65.0`!) | Chuyển `stage`/`complete`/`preview` sang streaming digest/IO (`InputStream`/`OutputStream` buffer 8–64 KiB) thay vì giữ full `byte[]` trên heap; giảm cap hoặc giới hạn concurrent image decode bằng Semaphore. |
| **DB Locking Duration** | Rất ngắn ở luồng đơn | **Rủi ro (`MEDIA-QA-008`)**: `MediaAssetServiceImpl.preview` giữ lock `FOR UPDATE` trong lúc đọc & hash tới 5 MiB trên đĩa; `MediaUploadServiceImpl.complete` giữ lock `media_uploads FOR UPDATE` trong lúc đọc staging + fsync ghi file final! | Nếu disk I/O chậm (NFS/disk busy), các request cùng asset/upload xếp hàng chờ lock và chiếm connection pool (`DB_POOL_SIZE` mặc định chỉ là **5**!) | Chuyển `preview` sang `FOR SHARE`; tăng/đo kích thước Hikari pool (`DB_POOL_SIZE`) phù hợp tải thực tế; tránh giữ DB connection trong lúc thực hiện I/O lớn nếu không cần thiết. |
| **Audit Log & Idempotency Table Growth** | Nhỏ | `content_audit_logs` lưu `before_data`/`after_data` mỗi lần review/rights/associate (có thể tăng nhanh với 50k từ x nhiều revisions) | Bảng `content_audit_logs` và `media_uploads` tăng không giới hạn nếu không có archival/partitioning | Lên kế hoạch partition hoặc retention policy cho `content_audit_logs` và purge/archive `media_uploads` đã `EXPIRED`/`FAILED`. |
| **Local Storage Growth** | Vài trăm MB cho 504 MP3 | Nếu staging/orphan files không có GC (`MEDIA-QA-008`), dung lượng đĩa tăng theo mọi lần upload lỗi | Hàng trăm GB trên local volume; không chia shard theo tenant/year ngoài prefix 2 ký tự hex (`256` thư mục con) | Prefix 2 ký tự hex (`256` buckets) phân bố đều cho `sha256`, phù hợp tới hàng triệu file trên NTFS/ext4; cần bổ sung GC job cho staging quá hạn và orphan files. |
