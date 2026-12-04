# 06. Dictionary & Search Audit

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Cơ chế chuẩn hóa tiếng Trung / Pinyin / tiếng Việt, xếp hạng (Ranking v1), phân trang, deduplication, reverse dictionary, release-scoped search, negative inputs và SQL wildcard handling.
- **Phương pháp:** Kiểm tra trực tiếp `DictionaryRanking.java`, `CatalogSearch.java`, `SearchNormalizer.java`, `JdbcCatalogRepository.java`, đối chiếu với `docs/database/DICTIONARY_SEARCH_DESIGN.md` và kết quả chạy `DictionaryRankingTest`, `CatalogSearchTest`, `SearchNormalizerTest`, `MediaUploadApiTest`.

---

## 1. Đánh giá các kịch bản đầu vào tìm kiếm tiếng Trung

| Search input | Mục đích | Hành vi thực tế trong `DictionaryRanking` | Đánh giá |
|---|---|---|---|
| `学习` | Simplified Chinese | NFC exact -> score **1000** (`HANZI_EXACT`, `simplified=true`) | **PASS** |
| `學習` | Traditional Chinese (nếu được ghi nhận) | NFC exact trên `traditional` -> score **1000** (`HANZI_EXACT`, `simplified=false`, xếp sau Simplified nếu hòa) | **PASS** |
| `xué xí` | Pinyin có dấu | Bỏ khoảng trắng -> `xuéxí`, `explicit=true` -> score **950** (`PINYIN_TONE_EXACT`) | **PASS** |
| `xue xi` | Pinyin không dấu | `plain="xuexi"`, `explicit=false` -> score **900** (`PINYIN_PLAIN_EXACT`) | **PASS** |
| `xue2xi2` | Numbered Pinyin | Regex `([a-zü]+)([0-5])` + `SYLLABLES` -> `xuéxí`, `explicit=true` -> score **950** (`PINYIN_TONE_EXACT`) | **PASS** |
| `lǜ` | Umlaut có dấu | Bảo toàn `ü`, không fold sang `u` -> khớp `lǜ` (**950**), không khớp `lu` (**0**) | **PASS** |
| `lv4` | Alternate Pinyin (`v` -> `ü`) | `.replace('v', 'ü')` -> `lü4` -> `lǜ` (**950**) | **PASS** |
| `lu:4` | Alternate Umlaut (`u:` -> `ü`) | `.replace("u:", "ü")` -> `lü4` -> `lǜ` (**950**) | **PASS** |
| `học tập` | Vietnamese meaning | `SearchNormalizer.normalize` (NFD bỏ dấu, `đ -> d`, lowercase) -> `hoc tap` (**850** `VI_EXACT`) | **PASS** |
| `妈妈` | Repeated characters | `ReleaseValidation` và `JdbcCatalogRepository.detail()/related()` bảo toàn cả 2 position `0` và `1` (đã test E2E với `龦龦` trong `MediaUploadApiTest`) | **PASS** |
| `银行` / `行走` | Polyphonic character | `word_character_links` lưu contextual `reading` theo từng từ; `detail()` chọn `meaningVi` theo đúng `l.reading` trong mảng JSON `readings` | **PASS (code)** / **Thiếu test E2E** |
| `哪儿` / `面条儿` | Erhua (`r`) | Với marked/plain Pinyin (`nǎr`, `nar`), chuỗi so khớp literal hoạt động. **Tuy nhiên với numbered Pinyin (`na3r`, `mian4tiao2r`)**, regex `([a-zü]+)([0-5])` thất bại vì hậu tố `r` không kết thúc bằng chữ số `0-5` -> rơi về literal `"na3r"` (**KHÔNG khớp** `nǎr`) (`QA08-005`). | **PARTIAL (`QA08-005`)** |

---

## 2. Phân tích Ranking, Prefix, Pagination, Dedup & Reverse Dictionary

1. **Tone-aware Prefix (`PINYIN_TONE_PREFIX`) không theo ranh giới âm tiết (`QA08-005`):**
   - Trong `DictionaryRanking.java:177-184`, `literal(py.marked(), target.marked(), 950, 750, 0, "PINYIN_TONE", false)` chỉ dùng `value.startsWith(q)`.
   - Ví dụ: truy vấn `xi1` (`xī`) sẽ khớp prefix với `xīng` (`星`) ở mức **750 (`PINYIN_TONE_PREFIX`)**, dù `xī` không phải là âm tiết đầu của `xīng` (vi phạm `DICTIONARY_SEARCH_DESIGN.md:15`: *"prefix checks boundary-aware tone key"*).
2. **Thứ tự xác định (Deterministic Ordering) & Deduplication:**
   - `RANK` comparator (`JdbcCatalogRepository.java:165-172`): `score DESC -> simplified DESC -> type (WORD < CHARACTER) -> level_order ASC -> level_id ASC -> entity_id ASC`. Hoàn toàn khớp thiết kế!
   - Deduplication: `seen.add(h.item().type() + ":" + h.item().id())` sau khi đã sắp xếp, chọn bản ghi có điểm cao nhất rồi theo thứ tự ưu tiên level.
   - **Thiếu sót test (`QA08-010`):** Chưa có bài test tích hợp 3 trang đồng điểm và cùng từ xuất hiện trên nhiều level với revision khác nhau (T0814, T0818).
3. **Reverse Dictionary (`/api/v1/characters/{id}/words`):**
   - Đã sửa lỗi nối SQL từ commit `6ad364c`; đếm và phân trang trong PostgreSQL (`DISTINCT ON (p.word_id)`), sau đó lấy batch `word_character_links` trong 1 query cho các `word_id` của trang hiện tại -> không có N+1 query!
   - Giữ đúng ngữ cảnh `character_revision_no` của release được chọn (hoặc canonical release khi unscoped).
4. **Release-scoped Search & Negative Inputs:**
   - `requireScope(releaseId)` kiểm tra `EXISTS(SELECT 1 FROM visible_catalog_levels WHERE release_id=?)` -> trả `404` nếu `releaseId` thuộc draft, retired, restricted hoặc không tồn tại.
   - Unknown `levelId` / `topicId` hợp lệ về mặt UUID trả `200 OK` với danh sách rỗng (`totalElements: 0`).
   - Wildcards `%`, `_`, `' OR 1=1 --`: Vì không dùng SQL `LIKE` mà so khớp chuỗi literal trong Java (`equals`/`startsWith`/`contains`), hoàn toàn miễn nhiễm SQL Injection và wildcard expansion. Tuy nhiên thiếu bài test HTTP E2E cho `%`, `_`, `' OR 1=1 --` (`QA08-010`).
5. **Rủi ro kiến trúc tìm kiếm (`QA08-001`):**
   - `wordRows()` và `characterRows()` không lọc văn bản tại PostgreSQL mà tải toàn bộ visible catalog (tối đa 100.000 dòng/loại) vào JVM. Xem chi tiết tại `08_PERFORMANCE_REVIEW.md`.
