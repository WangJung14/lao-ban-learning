# 08. Performance & Scalability Review

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Đánh giá khả năng mở rộng tại các mốc dữ liệu Small (504 từ), Medium (10.000 từ), Large (50.000 từ) với 1 và 20 concurrent users; kiểm tra SQL query count, N+1, full table scan, in-memory pagination, benchmark harness (`scripts/benchmark_catalog.py`) và tối ưu hóa Task 07 verifier (`data-pipeline`).
- **Quy tắc bắt buộc:** Không tự tạo số liệu benchmark giả. Mọi hạng mục chưa có fixture/chưa chạy đo đạc được ghi rõ trạng thái `NOT_TESTED`.

---

## 1. Trạng thái Benchmark thực tế (504 / 10.000 / 50.000 từ)

| Dataset | Concurrent Users | p50 / p95 / p99 | Throughput | Error Rate | EXPLAIN (ANALYZE, BUFFERS) | Trạng thái |
|---|---|---|---|---|---|---|
| Small (504 từ) | 1 & 20 | *Chưa đo* | *Chưa đo* | *Chưa đo* | *Chưa chạy* | **NOT_TESTED** (`QA08-001`, `QA08-004`) |
| Medium (10.000 từ) | 1 & 20 | *Chưa đo* | *Chưa đo* | *Chưa đo* | *Chưa chạy* | **NOT_TESTED** (`QA08-001`) |
| Large (50.000 từ) | 1 & 20 | *Chưa đo* | *Chưa đo* | *Chưa đo* | *Chưa chạy* | **NOT_TESTED** (`QA08-001`) |

**Lý do:** Trong repository hiện chỉ có harness `scripts/benchmark_catalog.py` (không có script sinh synthetic dataset 504/10k/50k hoặc kết quả đo thực tế trên PostgreSQL 17). Theo `TASK_08_PERFORMANCE_RUNBOOK.md`, không được publish dữ liệu HSK1 thật để benchmark.

---

## 2. Phân tích tĩnh SQL Query Count & Bottlenecks

| Endpoint | Số lượng SQL (phân tích tĩnh) | Ngân sách thiết kế (`TASK_08_SYSTEM_DESIGN.md`) | Đánh giá & Rủi ro |
|---|---|---|---|
| `GET /api/v1/words` (browse, không keyword) | 2 SQL (+1 nếu có `releaseId`) | <= 5 | **ĐẠT** — đã phân trang và `DISTINCT ON` tại PostgreSQL. |
| `GET /api/v1/characters` (browse, không keyword) | 2 SQL (+1 nếu có `releaseId`) | <= 5 | **ĐẠT** — phân trang tại PostgreSQL. |
| `GET /api/v1/words/{id}` | 6 SQL (+1 nếu có `releaseId`) | <= 8 | **ĐẠT** — không có N+1 bất kể số lượng character links. |
| `GET /api/v1/characters/{id}` | 2 SQL (+1 nếu có `releaseId`) | <= 8 | **ĐẠT** — gọn, bounded. |
| `GET /api/v1/characters/{id}/words` (reverse) | 4 SQL (+1 nếu có `releaseId`) | <= 5 | **ĐẠT** — phân trang tại PostgreSQL, batch-fetch `occurrences` trong 1 query cho trang hiện tại. |
| `GET /api/v1/media/{assetId}/content` | 2 SQL (+ disk I/O) | <= 3 | **ĐẠT** — 1 check trước I/O, 1 recheck sau I/O. |
| `GET /api/v1/search` & `/words?keyword=...` & `/characters?keyword=...` | 1–2 SQL (+1 scope) **NHƯNG FULL SCAN** | <= 5, warm p95 <= 200ms @ 20 users | **KHÔNG ĐẠT KHI MỞ RỘNG (`QA08-001`)** — xem mục 3. |
| `GET /api/v1/admin/levels/{id}/releases` | `2 + N` (+6 nếu có open draft) | N/A (Admin) | **N+1 QUERY (`QA08-008`)** — `ReleaseCommandServiceImpl.list()` gọi `enrich()` cho từng release. |

---

## 3. Phân tích chuyên sâu vấn đề Ranked Search (`QA08-001`)

Trong `JdbcCatalogRepository.java:178-242, 294-318`:
1. **Không có SQL text predicate:** `wordRows(q)` và `characterRows(q)` chỉ lọc theo `release_id`, `level_id`, `topic_id`, sau đó kéo **toàn bộ** từ vựng và chữ Hán đang publish (`LIMIT 100001`) về JVM.
2. **Chi phí CPU, RAM và JDBC Serialization:**
   - Ở quy mô 50.000 từ + ~5.000 chữ với 20 concurrent users: mỗi request kéo 55.000 dòng qua JDBC, chạy Jackson `ObjectMapper.readValue()` để parse JSON `readings` cho toàn bộ 5.000 chữ, chạy `Normalizer.normalize()` + regex `replaceAll` + `DictionaryRanking.match()` trên tất cả 55.000 bản ghi, rồi mới sort và cắt 20 phần tử của 1 trang (in-memory pagination).
   - Đây đồng thời là rủi ro **Resource Exhaustion / DoS** vì `/api/v1/search` là public API không yêu cầu đăng nhập.
3. **Tính đầy đủ của kết quả khi vượt ngưỡng:**
   - Nếu tổng số dòng vượt `MAX_CANDIDATES = 100_000`, `bound()` ném `ReleaseException(UNAVAILABLE)` -> HTTP **503 Service Unavailable** (`"Search scope exceeds current capacity; filter by level"`).
   - Ngay cả khi `LIMIT 100001` không có `ORDER BY`, việc cắt cứng 100.000 dòng làm mất tính hoàn chỉnh của tìm kiếm toàn cục.
4. **Hướng cải thiện kỹ thuật (không cần Redis/Elasticsearch):**
   - Tạo bảng derived search projection gắn theo `(release_id, entity_type, entity_id)` như chính `DICTIONARY_SEARCH_DESIGN.md:12,18` đã đề xuất: lưu sẵn `normalized_hanzi`, `normalized_traditional`, `pinyin_plain`, `pinyin_marked`, `normalized_meaning_vi` tại thời điểm `seal()` với B-tree index (`text_pattern_ops` cho prefix) và kiểm chứng bằng `EXPLAIN (ANALYZE, BUFFERS)` trên PostgreSQL 17 ở 504 / 10k / 50k từ.

---

## 4. Đánh giá Benchmark Harness & Data Pipeline Verifier Optimization (08.07)

- **`scripts/benchmark_catalog.py`:** Thiết kế tốt — chặn URL không phải loopback, tắt proxy và redirect (`NoRedirect`, `ProxyHandler({})`), có preflight kiểm tra đúng `releaseId` và fixture không rỗng, hỗ trợ warmup/steady, báo cáo `p50Ms`/`p95Ms`/`p99Ms`, `errorRate`, `statuses`, `meanResponseBytes`. Điểm hạn chế: chỉ đo HTTP latency từ client, chưa tích hợp thu thập SQL query count, `EXPLAIN ANALYZE`, CPU/JVM memory hay HikariCP pool metrics.
- **Task 07 Verifier Optimization (`data-pipeline/src/laoban_pipeline/character_verification.py`):**
  - Đã batch hóa `batch_character_lookup()` theo chunk 100 ký tự trên 3 pass riêng biệt (không cache xuyên pass), loại bỏ đọc trùng `word` và đọc trùng `audio` eligibility nhưng **vẫn giữ nguyên** việc kiểm tra byte hash, revision chính xác và recheck sau khi stream.
  - Đã thêm đo `performance.elapsedSeconds` và `performance.httpRequests` qua HTTPX event hook trong `client.py`.
  - Unit test `test_batch_lookup_is_bounded_and_fresh` PASS.
  - **Tồn đọng (`QA08-004`):** Chưa có kết quả đo thực tế before/after trên bộ dữ liệu 504 từ / 300 chữ (T0827 vẫn `Open`).
