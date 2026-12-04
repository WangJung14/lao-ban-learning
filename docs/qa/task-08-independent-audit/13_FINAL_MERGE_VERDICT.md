# 13. Final Merge Verdict & Quality Scorecard

- **Repository:** `https://github.com/WangJung14/lao-ban-learning`
- **Branch:** `feature/public-catalog-dictionary` (PR #14 -> `develop`)
- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Merge Base (`origin/develop`):** `9aa59488d723a5b4ea44092354fe588de4fd8b43` (29 commits, 76 files changed, +16,975 / -4,131 lines)
- **Audit Scope:** Task 08.01 – 08.08 (Public Catalog, Release Management, Character Catalog, Dictionary & Search, Public Media, Performance/Offline Contract, Integration Testing & QA)

---

## 1. Quality Scorecard (Thang điểm 100)

| Hạng mục | Điểm đạt | Điểm tối đa | Giải thích & Bằng chứng |
|---|---:|---:|---|
| **Business Requirements** | **7.5** | 10 | 9/18 BR đạt `PASS`, 8/18 `PARTIAL`, 1/18 `FAIL` (`BR-08-018`). Vi phạm chính sách D3 do `LevelServiceImpl.draft()` vẫn cho phép adopt legacy demo draft (`QA08-002`). |
| **System Design & Architecture** | **8.0** | 10 | Kiến trúc Modular Monolith / Hexagonal và tầng Domain thuần Java giữ vững. Bị trừ điểm do coupling `catalog -> release.domain`, `release.infra -> media.port.out` và thiếu ArchUnit rules cho `release` (`QA08-006`). |
| **Clean Code & SOLID** | **7.0** | 10 | Code rõ ràng về luồng nghiệp vụ và đã qua Google Java Format, nhưng còn wildcard imports, multi-var declarations, braceless control flow, lặp vòng verify media và God Test / Repository lớn (`QA08-011`). |
| **Database Design** | **8.5** | 10 | V21–V24 thiết kế chặt chẽ: composite FKs, partial unique open draft, append-only rights, `pg_current_xact_id()`, upgrade V20->V24 bảo toàn `content_import_jobs` FK. Trừ điểm vì thiếu `BEFORE DELETE ON catalog_releases`, unchecked `closed_at` direct SQL (`QA08-009`), và rollback digest đọc bảng `levels` mutable (`QA08-007`). |
| **Transaction & Concurrency** | **10.5** | 15 | Thứ tự khóa toàn hệ thống nhất quán (`actor -> curriculum -> level -> release -> media_assets`), không phát hiện deadlock; T0803 atomic rollback chứng minh rất thuyết phục. Trừ điểm do thiếu test worker `execute()` chồng lấn thật với `publish()`, thiếu CC-02/06/07/08/09/13/15 (`QA08-003`), và giữ DB lock trong lúc đọc file I/O. |
| **Security** | **12.5** | 15 | Allowlist tường minh, `FOR SHARE` active-admin check trong DB, production chain fail-closed, 404 đồng nhất chống rò rỉ, chống stale 304, chống symlink & Windows NTFS junction đã xác minh thực tế trên Windows (`0.222s` PASS). Trừ điểm do bề mặt DoS trên public `/search` (`QA08-001`) và thiếu runtime test cho inactive admin & prod profile (`QA08-010`). |
| **Performance & Scalability** | **3.5** | 10 | Browse/reverse/detail SQL count đều nằm trong ngân sách, verifier batching hợp lý. Trừ điểm nặng vì ranked search tải tới 100k dòng/loại vào JVM không có SQL text predicate (`QA08-001`), chưa chạy benchmark 504/10k/50k & `EXPLAIN ANALYZE` (`QA08-004`), và N+1 trong admin release list (`QA08-008`). |
| **Automated Testing** | **7.5** | 10 | Thực thi thực tế **151/151 Backend PASS (0 skipped trên Windows)** + **166/166 Data Pipeline PASS** + Ruff sạch trên tracked files. Trừ điểm do còn 20 `PARTIAL` và 3 `NOT_TESTED` trong ma trận T0801–T0830 (`QA08-003`, `QA08-004`, `QA08-010`) và God Test `MediaUploadApiTest`. |
| **API Contract** | **4.0** | 5 | Cả 6 file OpenAPI/Postman/JSON Schema parse hợp lệ, 0 broken `$ref`, 0 duplicate `operationId`, 100% route parity với Controllers. Trừ điểm vì chưa có runtime JSON payload schema validation (`QA08-012`). |
| **Documentation & Maintainability** | **4.5** | 5 | Bộ tài liệu thiết kế, test plan, runbook, self-review rất đầy đủ, trung thực về giới hạn và trạng thái mở. Trừ 0.5 điểm do 2 file script untracked lỗi Ruff trong workspace (`QA08-012`). |
| **TỔNG CỘNG** | **73.5** | **100** | *Điểm số chỉ phản ánh chất lượng tổng quan; 4 Merge Blockers quyết định verdict cuối cùng.* |

---

## 2. Final Merge Verdict

```text
Repository: https://github.com/WangJung14/lao-ban-learning
Branch: feature/public-catalog-dictionary
Audited Commit SHA: 6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4
Audit Scope: Task 08.01 – 08.08
Total Findings: 12
Critical: 0
High: 4
Medium: 6
Low: 2
Suggestions: 0
Tests Executed: 317 (Backend: 151, Data Pipeline: 166)
Tests Passed: 317 (Backend: 151, Data Pipeline: 166)
Tests Failed: 0
Tests Errors: 0
Tests Skipped: 0
Tests Blocked: 0 (Note: 3 QA matrix gates T0818/T0826/T0830 are NOT_TESTED due to missing test/fixture/local UAT)
Requirements Passed: 9
Requirements Partial: 8
Requirements Failed: 1
Requirements Not Tested: 0
Quality Score: 73.5 / 100
Merge Blockers: QA08-001, QA08-002, QA08-003, QA08-004
Final Verdict: REQUEST CHANGES
```

**Lý do chọn `REQUEST CHANGES` (không phải `GO FOR MERGE`):**
Mặc dù nền tảng kỹ thuật của Task 08 rất tốt (toàn bộ 151 backend tests và 166 pipeline tests đều chạy xanh trên Windows + PostgreSQL 17 Testcontainers, bao gồm test Windows NTFS junction, cơ chế Public Media và atomic rollback T0803 rất vững chắc), vẫn tồn tại **4 Merge Blockers mức P1 (High)** gồm 2 vấn đề mã nguồn/kiến trúc (`QA08-001` full-table scan search vào JVM, `QA08-002` chưa chặn adopt legacy demo draft trong `LevelServiceImpl.draft()`) và 2 lỗ hổng kiểm thử/nghiệm thu bắt buộc (`QA08-003` thiếu concurrency overlap tests đặc biệt là worker `execute()` vs `publish()`, `QA08-004` chưa chạy local HSK1 migration acceptance T0830 và đo đạc verifier T0827).

---

## 3. Danh sách công việc Developer cần xử lý (Theo thứ tự ưu tiên)

### Ưu tiên 1 — Bắt buộc trước khi Merge (Merge Blockers — P1)

1. **`QA08-002` — Chặn adopt legacy demo draft (`LevelServiceImpl.draft()`):**
   - **Files:** `LevelServiceImpl.java:66-86`, `JdbcLevelRepository.java:145-178`.
   - **Nguyên nhân:** Không kiểm tra xem active release của level có phải unsealed legacy release hay không trước khi tạo managed draft.
   - **Hướng giải quyết:** Kiểm tra nếu active `PUBLISHED` release không có `catalog_release_seals (kind='MANAGED')` -> ném `409 Conflict`; gỡ bỏ nhánh `UNION ALL` copy legacy topic trong `createDraft()`.
   - **Regression Test:** Integration test gọi `POST /api/v1/admin/levels/{demoLevelId}/drafts` kỳ vọng `409 Conflict`.

2. **`QA08-001` — Triển khai Indexed Search Projection tại PostgreSQL & Chạy Benchmark 504 / 10k / 50k (T0826):**
   - **Files:** `JdbcCatalogRepository.java:178-242,294-318`, migration mới (`V25+`), `scripts/benchmark_catalog.py`.
   - **Nguyên nhân:** `wordRows()` / `characterRows()` không lọc text tại SQL, tải tới 100.000 dòng/loại vào JVM trên mỗi request public.
   - **Hướng giải quyết:** Tạo bảng derived search projection bất biến theo release (populate nguyên tử trong `seal()` với các cột chuẩn hóa + B-tree index), lọc tập ứng viên bằng SQL trước khi ranking trong Java; sinh synthetic fixture 504 / 10k / 50k và đo thực tế p50/p95/p99 + `EXPLAIN (ANALYZE, BUFFERS)`.
   - **Regression Test:** Benchmark report thực tế (1 & 20 concurrent users) + SQL query-count & EXPLAIN verification.

3. **`QA08-003` — Hoàn thiện Concurrency & Fault Injection Test Suite (T0810 & CC-02/06/07/08/09/13/15):**
   - **Files:** Tách test mới `ReleaseConcurrencyIntegrationTest.java` (thay vì nhồi thêm vào `MediaUploadApiTest.java`).
   - **Nguyên nhân:** T0810 gọi `importExecution.fail()` thay vì chạy `execute()` chồng lấn thật với `publish()`; thiếu test cho edit vs publish, media/text rights revoke vs publish, rollback vs publish, concurrent rollback, và audit-log failure rollback.
   - **Hướng giải quyết:** Xây dựng test 2 luồng/2 kết nối với điểm đồng bộ rõ ràng xác minh cả HTTP status lẫn trạng thái DB (`catalog_releases`, `catalog_release_seals`, `content_audit_logs`, `content_import_jobs`).
   - **Regression Test:** `ReleaseConcurrencyIntegrationTest` PASS trên PostgreSQL 17 Testcontainers.

4. **`QA08-004` — Thực thi Local HSK1 Upgrade Acceptance (T0830) & Đo đạc Verifier Before/After (T0827):**
   - **Files:** `docs/qa/TASK_08_08_ACCEPTANCE.md`, `docs/qa/TASK_08_PERFORMANCE_RUNBOOK.md`.
   - **Nguyên nhân:** Chưa có bằng chứng nâng cấp V20 -> V24 trên bản sao dữ liệu HSK1 (504 từ, 461 native + 43 TTS audio, 300 chữ, 828 links) và chưa đo `httpRequests`/`elapsedSeconds` thực tế của verifier mới.
   - **Hướng giải quyết:** Sao lưu DB/media -> khôi phục vào QA DB riêng -> migrate V21–V24 -> chạy verifier đối chiếu toàn vẹn baseline (không publish HSK1 thật khi chưa cleared rights) và lưu biên bản UAT nội bộ.
   - **Regression Test:** Biên bản Local UAT xác nhận bảo toàn 504/461/43/300/828 và kết quả đo T0827.

### Ưu tiên 2 — Nên sửa sớm trong đợt chỉnh sửa hoặc PR tiếp theo (P2 – Medium)

5. **`QA08-005` — Sửa Numbered Pinyin Erhua (`na3r`, `mian4tiao2r`) & Syllable-Boundary `PINYIN_TONE_PREFIX`** (`DictionaryRanking.java` + `DictionaryRankingTest.java`).
6. **`QA08-007` — Tách `sealedCandidate()` cho Rollback đọc từ `published_level_snapshots`/`published_topic_snapshots`** (`JdbcReleaseValidationRepository.java`).
7. **`QA08-008` — Xóa N+1 trong `ReleaseCommandServiceImpl.list()` bằng `LEFT JOIN LATERAL`** (`ReleaseCommandServiceImpl.java`, `JdbcReleaseValidationRepository.java`).
8. **`QA08-009` — Bổ sung trigger `BEFORE DELETE ON catalog_releases` và chặn đóng unsealed draft trực tiếp bằng SQL** (migration mới `V25+`).
9. **`QA08-006` — Giảm cross-module coupling (`catalog -> release.domain`, `release.infra -> media.port.out`) & bổ sung ArchUnit rules cho `release` + cycle check** (`ModuleArchitectureTest.java`).
10. **`QA08-010` — Bổ sung các test matrix còn thiếu cho T0817 (wildcards/SQLi), T0818 (3-page tie-break), T0821 (ARCHIVED/REJECTED/PENDING/RETIRED), T0823 (inactive admin & prod profile), T0825 (INSERT/UPDATE guards)**.

### Ưu tiên 3 — Cải thiện bảo trì (P3 – Low)

11. **`QA08-011` — Dọn Clean Code (`AGENTS.md`: explicit imports, one statement per line, tách trùng lặp verify media, tách God Test `MediaUploadApiTest`)**.
12. **`QA08-012` — Dọn 2 file untracked `review_strokes*.py` khỏi working tree & bổ sung runtime JSON payload schema check trong `ContentApiContractTest`**.
