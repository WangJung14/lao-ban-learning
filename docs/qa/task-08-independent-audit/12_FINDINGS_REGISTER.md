# 12. Independent Audit Findings Register

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Tổng số Findings:** **12** (P0 Critical: `0` | P1 High: `4` | P2 Medium: `6` | P3 Low: `2` | P4 Suggestion: `0`)
- **Merge Blockers:** **4** (`QA08-001`, `QA08-002`, `QA08-003`, `QA08-004`)

---

## QA08-001 – Ranked Search Loads Entire Visible Catalog into JVM Without SQL Text Filtering & Unmeasured Performance Gate
Severity: P1 – High
Category: Performance & Scalability / Resource Exhaustion
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/catalog/infrastructure/persistence/JdbcCatalogRepository.java:44,178-242,294-318`
- `docs/database/DICTIONARY_SEARCH_DESIGN.md:12,18`
- `docs/qa/TASK_08_PERFORMANCE_RUNBOOK.md:1-11`
Description:
Truy vấn tìm kiếm có xếp hạng (`/api/v1/search`, `/api/v1/words?keyword=...`, `/api/v1/characters?keyword=...`) không có bất kỳ điều kiện lọc văn bản (`WHERE`) nào tại PostgreSQL. `wordRows()` và `characterRows()` tải toàn bộ từ vựng và chữ Hán đang publish (tối đa `MAX_CANDIDATES = 100000` mỗi loại) về JVM, giải mã JSON `readings` cho toàn bộ chữ Hán, rồi chuẩn hóa và chấm điểm trong bộ nhớ trên từng request. Ngoài ra, chưa có kết quả benchmark 504 / 10k / 50k và `EXPLAIN (ANALYZE, BUFFERS)` nào được thực thi (T0826).
Expected Behavior:
PostgreSQL lọc ứng viên theo chỉ mục chuẩn hóa (derived release-scoped search projection như thiết kế tại `DICTIONARY_SEARCH_DESIGN.md:12,18`), không full-scan toàn bộ catalog vào JVM trên mỗi request công khai, và đạt mục tiêu p95/SQL budget đã đo đạc tại 504 / 10k / 50k từ với 1 và 20 concurrent users.
Actual Behavior:
Mỗi request tìm kiếm không có bộ lọc `levelId` kéo toàn bộ `visible_catalog_words` và `visible_catalog_characters` vào JVM (tối đa 100.000 dòng mỗi loại), thực hiện in-memory ranking/pagination, và ném HTTP `503` nếu tổng số bản ghi vượt 100.000.
Steps to Reproduce:
1. Đọc `JdbcCatalogRepository.wordRows()` (lines 178–198) và `characterRows()` (lines 223–235).
2. Quan sát `filter()` chỉ thêm điều kiện `release_id`, `level_id`, `topic_id`, hoàn toàn không truyền `keyword` xuống SQL.
3. Gọi `GET /api/v1/search?keyword=xue` trên bộ dữ liệu 10k–50k từ với 20 concurrent users.
Technical Root Cause:
Chưa triển khai derived search projection table gắn theo release trong PostgreSQL; dồn toàn bộ lọc văn bản và xếp hạng lên JVM.
Business Impact:
Khi mở rộng từ điển vượt HSK1 (HSK2–HSK6 / 10k–50k từ), thời gian phản hồi và mức tiêu thụ CPU/RAM tăng tuyến tính theo kích thước toàn bộ từ điển trên mỗi request public, tạo rủi ro DoS (OWASP API4) và lỗi 503 khi vượt ngưỡng 100k.
Evidence:
`JdbcCatalogRepository.java:44,178-198,223-242`; `TASK_08_08_ACCEPTANCE.md:60` (T0826 Open).
Recommended Fix:
Triển khai bảng derived search projection bất biến theo release (xây dựng nguyên tử trong `seal()` với các cột chuẩn hóa Hanzi/Traditional/Pinyin plain/Pinyin tone/Vietnamese và B-tree index phù hợp), dùng SQL lọc tập ứng viên trước khi chấm điểm tinh trong Java, và chạy `scripts/benchmark_catalog.py` + `EXPLAIN (ANALYZE, BUFFERS)` trên bộ synthetic 504 / 10k / 50k từ.
Regression Test Required:
Benchmark report đo đạc thực tế 504/10k/50k + integration test xác minh không full-scan và không trả 503 ở quy mô mục tiêu.
Merge Blocker: YES

---

## QA08-002 – Legacy Demo Draft Adoption Not Blocked in `LevelServiceImpl.draft()` (Violates Policy D3)
Severity: P1 – High
Category: Business Logic / Data Integrity
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/content/application/service/LevelServiceImpl.java:66-86`
- `backend/src/main/java/com/laoban/content/infrastructure/persistence/JdbcLevelRepository.java:145-178`
- `docs/sprint/TASK_08_BUSINESS_REQUIREMENTS.md:59`
- `docs/database/CATALOG_RELEASE_DESIGN.md:34`
Description:
Chính sách D3 (`TASK_08_BUSINESS_REQUIREMENTS.md:59`) và thiết kế (`CATALOG_RELEASE_DESIGN.md:34`) quy định rõ không cho phép tạo/adopt managed draft từ legacy demo release (`"do not allow demo draft adoption/publish/rollback via managed API"`). Tuy nhiên `LevelServiceImpl.draft()` không kiểm tra xem active release hiện tại có phải unsealed legacy release hay không.
Expected Behavior:
`POST /api/v1/admin/levels/{id}/drafts` phải từ chối (`409 Conflict`) nếu level đang có active `PUBLISHED` release thuộc loại unsealed legacy (chưa có `catalog_release_seals` với `kind='MANAGED'`).
Actual Behavior:
`LevelServiceImpl.draft()` cho phép tạo managed draft mới, và `JdbcLevelRepository.createDraft()` (lines 160–165) thậm chí còn chứa nhánh `UNION ALL` sao chép topic từ unsealed legacy release, tạo ra một managed draft mồ côi không bao giờ publish được (vì `ReleaseCommandServiceImpl.publish()` sau đó chặn thay thế legacy active release ở line 219).
Steps to Reproduce:
1. Gọi `POST /api/v1/admin/levels/00000000-0000-4000-8000-000000000002/drafts` với token ADMIN và `version: "demo-2"`.
2. Hệ thống trả `201 Created` và tạo managed draft sao chép dữ liệu demo, trái với D3.
Technical Root Cause:
Thiếu kiểm tra trạng thái sealed/MANAGED của active release trước khi gọi `levels.createDraft(...)` trong `LevelServiceImpl.draft()`.
Business Impact:
Vi phạm chính sách cô lập legacy demo, tạo trạng thái dữ liệu nửa vời (draft mở nhưng không thể publish) trên môi trường local/test.
Evidence:
`LevelServiceImpl.java:67-86`; `JdbcLevelRepository.java:160-165`; `ReleaseCommandServiceImpl.java:219-222`.
Recommended Fix:
Kiểm tra trong `LevelServiceImpl.draft()`: nếu level đang có `PUBLISHED` release nhưng không có seal `kind='MANAGED'`, ném `ContentException.conflict("Legacy release cannot be adopted into a managed draft")` và gỡ bỏ nhánh `UNION ALL` sao chép legacy topic trong `JdbcLevelRepository.createDraft()`.
Regression Test Required:
API integration test gọi `POST /api/v1/admin/levels/{demoLevelId}/drafts` xác nhận trả `409 Conflict` và không tạo dòng mới trong `content_level_drafts`.
Merge Blocker: YES

---

## QA08-003 – Incomplete Concurrency & Fault Injection Test Coverage (T0810 Worker Execute Overlap & CC-02/06/07/08/09/13/15)
Severity: P1 – High
Category: Transaction & Concurrency / Automated Testing
Confidence: High
Status: Open
Affected Files:
- `backend/src/test/java/com/laoban/media/MediaUploadApiTest.java:1078-1171,1254-1296`
- `docs/qa/TASK_08_08_ACCEPTANCE.md:9,44`
Description:
Các kịch bản concurrency trọng yếu trong Phase 05 chưa được kiểm thử đầy đủ. Cụ thể: trong T0810 (`assertActiveImportBlocksPublication`), test chủ động gọi `importExecution.fail(claim, "QA08_SYNTHETIC_CLAIM")` thay vì để worker thực sự chạy `importExecution.execute(claim)` ghi từ vựng chồng lấn với `publish()`. Các kịch bản CC-02 (edit vocabulary vs publish), CC-06 (media rights revoke vs publish), CC-07 (text rights revoke vs publish), CC-08 (rollback vs publish), CC-09 (2 admin rollback đồng thời), CC-13 (lỗi ghi audit log) và CC-15 (2 level publish đồng thời) chưa có test tự động. Ngoài ra, T0801 và T0810 chỉ dùng `CountDownLatch` ở điểm bắt đầu HTTP request, chưa đảm bảo 2 transaction thực sự chồng lấn tại điểm khóa DB.
Expected Behavior:
T0810 phải kiểm chứng thực tế `importExecution.execute()` chồng lấn với `publish()` (không orphan job, không partial snapshot); các kịch bản tranh chấp cốt lõi (CC-02, CC-06, CC-07, CC-08, CC-09, CC-13) phải có bài test tự động xác minh cả HTTP status lẫn trạng thái DB/snapshot/audit sau khi kết thúc.
Actual Behavior:
Mới kiểm thử T0801 (start barrier), T0803 (forced activation failure) và T0810 một phần (queued/claimed gate + apply vs publish race).
Steps to Reproduce:
Kiểm tra `MediaUploadApiTest.java:1085-1105` (dòng 1096 gọi `importExecution.fail`) và tìm kiếm test cho CC-02/06/07/08/09/13/15 trong toàn bộ `backend/src/test`.
Technical Root Cause:
Test concurrency được bổ sung gấp trong giai đoạn 08.08 và nhồi vào một phương thức E2E lớn thay vì xây dựng suite kiểm thử concurrency chuyên biệt có đồng bộ hóa ở tầng DB/transaction.
Business Impact:
Rủi ro tiềm ẩn race condition, partial state hoặc regression khóa ở những đường tranh chấp chưa được thực thi kiểm chứng.
Evidence:
`MediaUploadApiTest.java:1089-1097,1124-1171,1254-1296`; `TASK_08_08_ACCEPTANCE.md:9,44`.
Recommended Fix:
Tạo `ReleaseConcurrencyIntegrationTest` riêng, dùng 2 kết nối/thread với điểm đồng bộ rõ ràng để kiểm thử: (1) worker `execute()` vs `publish()`, (2) vocabulary/draft edit vs `publish()`, (3) media rights revocation vs `publish()`, (4) text rights revocation vs `publish()`, (5) `rollback()` vs `publish()` & concurrent `rollback()`, (6) forced audit-log failure rollback.
Regression Test Required:
`ReleaseConcurrencyIntegrationTest` chạy xanh trên PostgreSQL 17 Testcontainers.
Merge Blocker: YES

---

## QA08-004 – Local HSK1 Migration Integrity Acceptance (T0830) and Verifier Optimization Measurement (T0827) Unexecuted
Severity: P1 – High
Category: Data Integrity / Release Acceptance Gate
Confidence: High
Status: Open
Affected Files:
- `docs/qa/TASK_08_08_ACCEPTANCE.md:60-64,79`
- `docs/qa/TASK_08_PERFORMANCE_RUNBOOK.md:1-11`
Description:
Chưa có bằng chứng thực thi nâng cấp V20 -> V24 trên bản sao dữ liệu HSK1 thực tế (504 từ vựng, 461 native + 43 TTS = 504 default audio, 300 chữ Hán, 828 liên kết từ–chữ) để bảo đảm không mất hoặc sai lệch dữ liệu từ Task 01–07 (T0830). Đồng thời, tối ưu hóa Task 07 verifier (`character_verification.py` batching 100 ký tự) mới có ước lượng tĩnh và unit test, chưa có số đo thực tế before/after về số HTTP request và thời gian chạy kèm kiểm chứng phát hiện drift/hash mismatch (T0827).
Expected Behavior:
Trước khi merge vào `develop`, phải chạy kiểm thử nâng cấp V20 -> V24 trên bản sao disposable của dữ liệu HSK1 (không chạm DB thật, không publish dữ liệu HSK1 thật khi chưa cleared rights) xác nhận bảo toàn đúng baseline 504/461/43/300/828, và chạy đo đạc thực tế verifier mới so với baseline cũ.
Actual Behavior:
Cả T0827 và T0830 đều đang ở trạng thái `Open` / `NOT_TESTED`.
Steps to Reproduce:
Đối chiếu `docs/qa/TASK_08_08_ACCEPTANCE.md:61,64` và kiểm tra báo cáo đo đạc thực tế.
Technical Root Cause:
Quy trình operator-local UAT trên bản sao DB thật chưa được thực hiện trong giai đoạn phát triển PR #14.
Business Impact:
Không có bằng chứng trực tiếp xác nhận migration V21–V24 và verifier mới an toàn 100% trên dữ liệu thật của dự án.
Evidence:
`docs/qa/TASK_08_08_ACCEPTANCE.md:61,64,79`; `docs/qa/TASK_08_PERFORMANCE_RUNBOOK.md:11`.
Recommended Fix:
Sao lưu DB và media local -> khôi phục vào một QA DB riêng biệt -> chạy Flyway V21–V24 -> chạy verifier để xác nhận bảo toàn toàn bộ 504 từ, 504 default audio (461 native / 43 TTS), 300 chữ, 828 links và ghi nhận số đo `performance.httpRequests` / `elapsedSeconds` thực tế.
Regression Test Required:
Biên bản Local UAT (lưu riêng nội bộ, không commit dữ liệu thật lên repo public).
Merge Blocker: YES

---

## QA08-005 – Numbered Pinyin Fails on Erhua Suffix (`na3r`, `mian4tiao2r`) & `PINYIN_TONE_PREFIX` Ignores Syllable Boundaries
Severity: P2 – Medium
Category: Dictionary & Search Logic
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/catalog/domain/DictionaryRanking.java:14,73-99,173-184`
- `docs/database/DICTIONARY_SEARCH_DESIGN.md:11,15`
Description:
(1) `DictionaryRanking.NUMBERED` (`([a-zü]+)([0-5])`) yêu cầu toàn bộ chuỗi kết thúc bằng chữ số `0-5`, khiến truy vấn numbered Pinyin có hậu tố erhua như `na3r` (`哪儿`) hoặc `mian4tiao2r` (`面条儿`) thất bại kiểm tra `end == key.length()` và rơi về so khớp literal `"na3r"`, không tìm thấy từ `nǎr` / `miàntiáor`.
(2) `PINYIN_TONE_PREFIX` (lines 177–184) dùng `target.marked().startsWith(py.marked())` thuần túy mà không kiểm tra ranh giới âm tiết, khiến truy vấn `xi1` (`xī`) khớp `PINYIN_TONE_PREFIX` (750 điểm) với `xīng` (`星`) dù khác âm tiết.
Expected Behavior:
Hỗ trợ nhận diện hậu tố `r` đi liền sau âm tiết hợp lệ có số thanh điệu (ví dụ `na3r` -> `nǎr`); `PINYIN_TONE_PREFIX` chỉ khớp khi ranh giới âm tiết trùng khớp (hoặc xếp hạng thấp hơn ở mức plain contains).
Actual Behavior:
`na3r` không khớp `nǎr` (score = 0); `xi1` khớp `xīng` với score = 750 (`PINYIN_TONE_PREFIX`).
Steps to Reproduce:
Gọi `DictionaryRanking.match("na3r", "哪儿", null, List.of("nǎr"), List.of("ở đâu"))` -> trả score 0; gọi `DictionaryRanking.match("xi1", "星", null, List.of("xīng"), List.of("ngôi sao"))` -> trả score 750.
Technical Root Cause:
Regex `NUMBERED` không cho phép tùy chọn hậu tố `r` sau chữ số thanh điệu, và `marked` xóa toàn bộ dấu cách phân tách âm tiết trước khi so sánh `startsWith`.
Business Impact:
Trải nghiệm tìm kiếm Pinyin bằng số cho các từ có âm uốn lưỡi (erhua — phổ biến ngay từ HSK1 như `哪儿`, `一点儿`) trả kết quả rỗng; xếp hạng prefix thanh điệu có thể đẩy từ sai âm tiết lên cao.
Evidence:
`DictionaryRanking.java:14,82-99,173-184`.
Recommended Fix:
Cập nhật parser numbered Pinyin cho phép hậu tố `r` sau âm tiết có thanh điệu (nhưng không coi `r` là âm tiết độc lập), và lưu danh sách ranh giới âm tiết (hoặc phân tách bằng dấu cách chuẩn) để kiểm tra `PINYIN_TONE_PREFIX` theo đúng ranh giới âm tiết.
Regression Test Required:
Bổ sung unit test trong `DictionaryRankingTest` cho `na3r` vs `nǎr`, `mian4tiao2r` vs `miàntiáor`, và `xi1` vs `xīng` / `xīguā`.
Merge Blocker: NO

---

## QA08-006 – Cross-Module Coupling (`catalog -> release.domain`, `release.infra -> media.port.out`) & Missing `release` ArchUnit Rules
Severity: P2 – Medium
Category: Architecture & Modular Monolith Boundaries
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/catalog/api/DictionaryController.java:6-7`
- `backend/src/main/java/com/laoban/catalog/application/service/DictionaryServiceImpl.java:7-8`
- `backend/src/main/java/com/laoban/catalog/infrastructure/persistence/JdbcCatalogRepository.java:10-12`
- `backend/src/main/java/com/laoban/release/infrastructure/storage/LocalReleaseMediaIntegrity.java:3-5`
- `backend/src/test/java/com/laoban/architecture/ModuleArchitectureTest.java:19-168`
Description:
Module `catalog` import trực tiếp `ReleaseException`, `PublicRelease` và `Counts` từ `com.laoban.release.domain`. Module `release.infrastructure.storage.LocalReleaseMediaIntegrity` import trực tiếp outbound port `com.laoban.media.application.port.out.MediaStorage` của module `media`. Đồng thời `ModuleArchitectureTest` chưa có ArchUnit rule kiểm soát ranh giới của module `release` hoặc phát hiện circular dependency giữa các feature packages.
Expected Behavior:
Các module giao tiếp qua `application.port.in` hẹp hoặc shared contract rõ ràng; không phụ thuộc trực tiếp vào `port.out` của module khác; ArchUnit kiểm soát đầy đủ mọi feature module và chặn vòng lặp.
Actual Behavior:
`catalog` phụ thuộc trực tiếp vào domain/exception của `release`; `release.infrastructure` phụ thuộc vào `media.application.port.out`; `ModuleArchitectureTest` không kiểm tra `release`.
Steps to Reproduce:
Kiểm tra các câu lệnh `import` ở các file nêu trên và đọc `ModuleArchitectureTest.java`.
Technical Root Cause:
Tái sử dụng trực tiếp class của module khác cho nhanh thay vì tách port/DTO riêng cho từng bounded context.
Business Impact:
Tăng độ kết dính giữa các module trong Modular Monolith, gây khó khăn khi tách hoặc refactor độc lập `catalog`, `release`, `media` về sau.
Evidence:
`DictionaryController.java:6-7`, `LocalReleaseMediaIntegrity.java:3-5`, `ModuleArchitectureTest.java:19-129`.
Recommended Fix:
Đưa `MediaStorage` verification thành một `port.in` hẹp của `media` (ví dụ `MediaObjectIntegrityService`), tách DTO/exception công khai về `catalog.domain`/`catalog.application.model`, và bổ sung ArchUnit rules cho `release` + `slices().matching("com.laoban.(*)..").should().beFreeOfCycles()`.
Regression Test Required:
Cập nhật `ModuleArchitectureTest` và chạy `mvn -B test -Dtest=ModuleArchitectureTest`.
Merge Blocker: NO

---

## QA08-007 – Rollback Revalidation Computes Canonical Content Digest Against Mutable `levels` Table Instead of `published_level_snapshots`
Severity: P2 – Medium
Category: Database Design / Snapshot Immutability
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/release/infrastructure/persistence/JdbcReleaseValidationRepository.java:180-202,360-384`
- `backend/src/main/java/com/laoban/release/application/service/ReleaseCommandServiceImpl.java:255-264`
Description:
Khi thực hiện `rollback()`, `ReleaseCommandServiceImpl` lấy `historic` draft rồi gọi `check(d)` -> `validation.candidate(d)`. Truy vấn tính `canonicalContent` trong `candidate(d)` đọc `l.code` và `l.curriculum_id` trực tiếp từ bảng `levels` (mutable) thay vì từ `published_level_snapshots` (bất biến).
Expected Behavior:
Rollback kiểm tra digest của một snapshot đã seal phải đọc metadata đã đóng băng từ `published_level_snapshots` và `published_topic_snapshots`.
Actual Behavior:
Đọc `l.code`, `l.curriculum_id` từ bảng `levels` và `d.*` từ `content_level_drafts` / `content_topic_drafts`. Hiện tại chưa gây lỗi vì chưa có API sửa `levels.code` hoặc `levels.curriculum_id`, nhưng bất kỳ thay đổi mã level/curriculum nào trong tương lai sẽ làm `target.contentDigest().equals(report.contentDigest())` thất bại vĩnh viễn cho mọi retired release.
Steps to Reproduce:
1. Publish release 1, publish release 2.
2. Cập nhật `levels.code` trong DB (nếu có tính năng sửa code level về sau).
3. Gọi rollback về release 1 -> `report.contentDigest()` khác `target.contentDigest()` -> trả `422 Unprocessable Entity`.
Technical Root Cause:
Tái sử dụng chung method `candidate(Draft)` của luồng draft validation cho cả luồng rollback sealed snapshot.
Business Impact:
Rủi ro hỏng khả năng rollback toàn bộ lịch sử release nếu `levels.code` hoặc `curriculum_id` được phép chỉnh sửa trong tương lai.
Evidence:
`JdbcReleaseValidationRepository.java:182-183,200-201,360-384`; `ReleaseCommandServiceImpl.java:255-264`.
Recommended Fix:
Tách truy vấn `sealedCandidate(UUID releaseId)` đọc trực tiếp từ `published_level_snapshots`, `published_topic_snapshots`, `release_character_revisions`, `release_words` cho luồng rollback.
Regression Test Required:
Integration test xác minh rollback đọc đúng từ snapshot tables.
Merge Blocker: NO

---

## QA08-008 – N+1 Query Pattern in Admin Release History Listing (`ReleaseCommandServiceImpl.list`)
Severity: P2 – Medium
Category: Performance / Query Efficiency
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/release/application/service/ReleaseCommandServiceImpl.java:106-132,292-303`
- `backend/src/main/java/com/laoban/release/infrastructure/persistence/JdbcReleaseValidationRepository.java:288-357`
Description:
`GET /api/v1/admin/levels/{id}/releases` chạy 1 query `count`, 1 query `ADMIN` (chứa sẵn 5 correlated subqueries cho mỗi release), sau đó trong `ReleaseCommandServiceImpl.list()` lặp qua từng release gọi `enrich(release)` -> thực hiện thêm `N` truy vấn `validation.rights(release.id(), digest)` (mặc dù query `ADMIN` đã lấy `rights`!) và nếu có open draft thì chạy thêm toàn bộ 6 truy vấn `validation.candidate(d)` chỉ để tính lại digest.
Expected Behavior:
Trang danh sách release của ADMIN chạy số lượng SQL hằng số (<= 3 truy vấn), lấy luôn `decision_id` và `offline_allowed` trong 1 query `LEFT JOIN LATERAL`.
Actual Behavior:
Phát sinh `2 + N` (hoặc `8 + N`) truy vấn SQL cho mỗi trang lịch sử release (tối đa `size = 100` -> >100 SQL queries/request).
Steps to Reproduce:
Đọc `ReleaseCommandServiceImpl.java:296-298` gọi `result.items().stream().map(this::enrich).toList()` và `enrich()` ở lines 106–132.
Technical Root Cause:
Tái sử dụng helper `enrich()` (vốn phục vụ `GET /releases/{id}` đơn lẻ) bên trong vòng lặp `list()`.
Business Impact:
Giảm hiệu năng trang quản trị lịch sử release khi số lượng release tăng lên.
Evidence:
`ReleaseCommandServiceImpl.java:106-132,292-303`; `JdbcReleaseValidationRepository.java:288-309`.
Recommended Fix:
Dùng `LEFT JOIN LATERAL` trong query `ADMIN` để lấy luôn `decision_id`, `status`, `offline_allowed` của quyết định mới nhất cho các sealed release; chỉ tính candidate digest cho open draft (tối đa 1 bản ghi/level).
Regression Test Required:
Integration test đếm số SQL statements khi gọi `GET /api/v1/admin/levels/{id}/releases` với nhiều release.
Merge Blocker: NO

---

## QA08-009 – Missing `BEFORE DELETE` Trigger on `catalog_releases` & Unchecked Direct SQL `closed_at` Update on Unsealed Drafts
Severity: P2 – Medium
Category: Database Design / Direct SQL Integrity
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/resources/db/migration/V21__catalog_release_foundation.sql:109-120`
- `backend/src/main/resources/db/migration/V24__release_version_labels.sql:2-37`
Description:
(1) `managed_release_activation_guard` chỉ gắn `BEFORE UPDATE ON catalog_releases`, không có `BEFORE DELETE`. Thiết kế (`CATALOG_RELEASE_DESIGN.md:23`) yêu cầu `"immutable level/version and no delete"`. Hiện tại chỉ dựa gián tiếp vào khóa ngoại (FK), nên một dòng `catalog_releases` chưa bị tham chiếu vẫn có thể bị `DELETE` trực tiếp bằng SQL.
(2) `guard_managed_draft_history()` (`V21:109-118`) cho phép `UPDATE content_level_drafts SET closed_at = now()` trên một `DRAFT` chưa có `catalog_release_seals`, khiến draft bị đóng vĩnh viễn không thể chỉnh sửa cũng không thể publish.
Expected Behavior:
Direct SQL không thể `DELETE` trên `catalog_releases` và không thể đóng `content_level_drafts` (`closed_at IS NOT NULL`) khi `catalog_release_seals` chưa tồn tại.
Actual Behavior:
Hai thao tác direct SQL trên không bị trigger chặn.
Steps to Reproduce:
1. Tạo 1 dòng `catalog_releases` không có FK tham chiếu rồi chạy `DELETE FROM catalog_releases WHERE id=?` -> thành công.
2. Trên open draft chưa seal, chạy `UPDATE content_level_drafts SET closed_at = now() WHERE release_id=?` -> thành công, làm hỏng draft.
Technical Root Cause:
Trigger V21/V24 chưa bao phủ `BEFORE DELETE ON catalog_releases` và thiếu kiểm tra `EXISTS(SELECT 1 FROM catalog_release_seals ...)` khi `NEW.closed_at IS NOT NULL`.
Business Impact:
Thao tác SQL sai sót của operator hoặc script bảo trì có thể tạo trạng thái dữ liệu không hợp lệ ở tầng DB.
Evidence:
`V21__catalog_release_foundation.sql:109-120,133-134`; `V24__release_version_labels.sql:2-37`.
Recommended Fix:
Thêm migration mới (ví dụ `V25`, **không sửa V21–V24 nếu đã merge**) bổ sung trigger `BEFORE DELETE ON catalog_releases` (hoặc chặn xóa mọi release) và kiểm tra `IF OLD.closed_at IS NULL AND NEW.closed_at IS NOT NULL AND NOT EXISTS (SELECT 1 FROM catalog_release_seals WHERE release_id = OLD.release_id) THEN RAISE EXCEPTION ...` trong `guard_managed_draft_history()`.
Regression Test Required:
Bổ sung test direct SQL trong `CatalogReleaseFoundationMigrationTest`.
Merge Blocker: NO

---

## QA08-010 – Remaining Automated Test Gaps in Security, Negative Search, Pagination & Media States (T0817, T0818, T0821, T0823, T0825)
Severity: P2 – Medium
Category: Automated Testing / Security & Functional Coverage
Confidence: High
Status: Open
Affected Files:
- `backend/src/test/java/com/laoban/media/MediaUploadApiTest.java:939-978`
- `docs/qa/TASK_08_08_ACCEPTANCE.md:51-59`
Description:
Một số test case quan trọng trong kế hoạch T0801–T0830 còn thiếu kiểm chứng runtime:
- **T0817:** Chưa test HTTP E2E cho SQL wildcards (`%`, `_`), SQL injection (`' OR 1=1 --`) và control characters (`\u0000`).
- **T0818:** Chưa có test 3 trang đồng điểm (deterministic tie-break) và cross-release dedup count.
- **T0821:** Chưa test HTTP E2E cho public media ở trạng thái `ARCHIVED`, `REJECTED`, `PENDING`, `RETIRED`-only.
- **T0823:** Chưa test token của ADMIN bị chuyển sang `INACTIVE`/soft-delete bị chặn trên release endpoints, và chưa test profile production (`!local & !test`) chặn các release admin endpoints mới.
- **T0825:** Mới test `DELETE` trên 6 bảng snapshot; chưa test `INSERT` và `UPDATE` (bao gồm chuyển `release_id`) trên toàn bộ 6 bảng.
Expected Behavior:
Các kịch bản biên về bảo mật, phân trang, trạng thái media và bất biến SQL đều có automated regression test độc lập.
Actual Behavior:
Chỉ mới có một phần nhỏ trong `MediaUploadApiTest`.
Steps to Reproduce:
Kiểm tra `MediaUploadApiTest.java:939-978` và tìm kiếm các kịch bản trên trong `backend/src/test`.
Technical Root Cause:
Chưa hoàn thiện đầy đủ test matrix 08.08 trước khi mở review.
Business Impact:
Nguy cơ hồi quy âm thầm ở các tình huống biên về quyền truy cập, phân trang và ràng buộc dữ liệu.
Evidence:
`MediaUploadApiTest.java:939-978`; `docs/qa/TASK_08_08_ACCEPTANCE.md:51-59`.
Recommended Fix:
Bổ sung các test case còn thiếu vào các test class tách riêng theo từng nhóm chức năng.
Regression Test Required:
Các test case bổ sung cho T0817, T0818, T0821, T0823, T0825 chạy xanh trên PostgreSQL 17 Testcontainers.
Merge Blocker: NO

---

## QA08-011 – Clean Code Violations & Monolithic Repository / Test Classes
Severity: P3 – Low
Category: Clean Code & Maintainability
Confidence: High
Status: Open
Affected Files:
- `backend/src/main/java/com/laoban/release/application/service/ReleaseCommandServiceImpl.java:5-14,138,165`
- `backend/src/main/java/com/laoban/catalog/infrastructure/persistence/JdbcCatalogRepository.java:1-704`
- `backend/src/main/java/com/laoban/release/infrastructure/persistence/JdbcReleaseValidationRepository.java:1-502`
- `backend/src/test/java/com/laoban/media/MediaUploadApiTest.java:650-1525`
Description:
Nhiều file Java mới vi phạm quy chuẩn Clean Code tại `AGENTS.md`: sử dụng wildcard imports (`import java.util.*;`, `import ...port.out.*;`), khai báo nhiều biến trên một dòng (`String version = ..., reason = ...;`), điều khiển luồng `if (...) throw ...;` không dấu ngoặc nhọn, trùng lặp vòng lặp xác minh media giữa `ReleaseCommandServiceImpl` và `ReleaseValidationServiceImpl`, và nhồi ~15 kịch bản E2E vào một method duy nhất (`MediaUploadApiTest.managedPublishDictionaryMediaRollbackAndRevocation`, >800 dòng kể cả helper).
Expected Behavior:
Tuân thủ `AGENTS.md`: explicit imports, one statement per line, hàm ngắn có tính gắn kết cao, không trùng lặp logic và test method cô lập từng kịch bản.
Actual Behavior:
Wildcard imports, multi-declaration lines, God Test method và Repository lớn (704 và 502 dòng).
Steps to Reproduce:
Kiểm tra trực tiếp các dòng mã được liệt kê ở trên.
Technical Root Cause:
Ưu tiên tốc độ hoàn thiện tính năng và chỉ chạy Google Java Format thay vì kiểm tra style ngữ nghĩa (explicit imports, tách method/class).
Business Impact:
Giảm khả năng đọc, khó bảo trì và khó khoanh vùng nguyên nhân khi test E2E thất bại.
Evidence:
`ReleaseCommandServiceImpl.java:5-14,82-88,138,165`; `ReleaseValidationServiceImpl.java:56-63`; `MediaUploadApiTest.java:700-1525`.
Recommended Fix:
Thay wildcard imports bằng explicit imports, tách khai báo biến thành từng dòng, trích xuất helper dùng chung cho media integrity verification, tách `JdbcCatalogRepository` / `JdbcReleaseValidationRepository` theo từng port, và tách `MediaUploadApiTest` thành các test class độc lập.
Regression Test Required:
`mvn -B clean verify` và `bash scripts/check-java-format.sh` đều xanh.
Merge Blocker: NO

---

## QA08-012 – Untracked Local Scripts Failing Ruff & Runtime OpenAPI Payload Schema Validation Gap
Severity: P3 – Low
Category: Repository Hygiene & API Contract Testing
Confidence: High
Status: Open
Affected Files:
- `data-pipeline/review_strokes.py` (untracked)
- `data-pipeline/review_strokes_batch.py` (untracked)
- `backend/src/test/java/com/laoban/ContentApiContractTest.java:55-183`
Description:
(1) Trong working tree local tồn tại 2 file untracked (`data-pipeline/review_strokes.py`, `data-pipeline/review_strokes_batch.py`) bị lỗi `ruff check .` (E701/E702). Dù không nằm trong git commit (tracked `src/` và `tests/` đều pass Ruff 100%), nếu vô tình `git add .` sẽ làm gãy CI `pipeline` job.
(2) `ContentApiContractTest` xác minh khớp danh sách route/method giữa OpenAPI, Controllers và Postman, nhưng chưa kiểm chứng runtime JSON response body của 18 endpoint Task 08 đối chiếu với OpenAPI component schemas (T0829 partial).
Expected Behavior:
Working tree sạch (không để script nháp vi phạm lint trong thư mục source); contract test xác minh cả cấu trúc payload runtime tối thiểu cho các endpoint chính.
Actual Behavior:
`ruff check .` báo lỗi trên 2 file untracked; `ContentApiContractTest` chỉ kiểm tra route/method parity.
Steps to Reproduce:
Chạy `git status` và `cd data-pipeline; .\.venv\Scripts\python.exe -m ruff check .`.
Technical Root Cause:
Script hỗ trợ review thủ công của Task 07 còn lưu trong working tree; contract test chỉ mới kiểm tra `RequestMappingHandlerMapping`.
Business Impact:
Rủi ro vô tình commit file lỗi lint; khả năng lệch schema JSON giữa DTO thực tế và OpenAPI mà route-parity test không phát hiện.
Evidence:
Output `git status` và `ruff check .` trong đợt audit này; `ContentApiContractTest.java:55-183`.
Recommended Fix:
Chuyển 2 script untracked ra ngoài thư mục repo (hoặc vào thư mục ignored local) và bổ sung JSON schema/field assertions cho runtime payload trong contract tests.
Regression Test Required:
`ruff check .` xanh trên working tree sạch; `ContentApiContractTest` xanh.
Merge Blocker: NO
