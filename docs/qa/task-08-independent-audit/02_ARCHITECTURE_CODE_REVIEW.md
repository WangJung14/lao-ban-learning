# 02. Architecture & Clean Code Review

- **Audited Commit SHA:** `6e9b50b75e5d0e4166f30eecc1a64f6579fc52b4`
- **Phạm vi:** Đánh giá kiến trúc Modular Monolith / Clean Architecture, Dependency Rule, SOLID, Transaction Boundary và Clean Code trên toàn bộ diff PR #14 (`origin/develop...HEAD`).
- **Phương pháp:** Đọc trực tiếp toàn bộ các lớp chính mới và bị chỉnh sửa thuộc `catalog`, `release`, `media`, `content`, `shared/security`, cùng `ModuleArchitectureTest.java`.

---

## 1. Đánh giá Dependency Rule & Module Boundaries

| Tiêu chí kiểm tra | Kết quả | Chi tiết & Bằng chứng |
|---|---|---|
| Controller có chứa Business Logic không? | **ĐẠT** | `CatalogController`, `DictionaryController`, `PublicMediaController`, `ReleaseCommandController`, `ReleaseValidationController` đều mỏng, chỉ parse input/DTO và ủy quyền sang service interface. `PublicMediaController` xử lý HTTP header (`ETag`, `Cache-Control`, `If-None-Match`, `304`), đúng trách nhiệm tầng Web/API. |
| Controller có inject implementation trực tiếp không? | **ĐẠT** | Tất cả 23 business controller đều inject đúng 1 interface thuộc `..application.port.in`, được bảo vệ bởi `ModuleArchitectureTest.businessControllersInjectOnlyInputInterfaces()`. |
| Application Service có phụ thuộc Infrastructure không? | **ĐẠT** | `CatalogServiceImpl`, `DictionaryServiceImpl`, `ReleaseCommandServiceImpl`, `ReleaseValidationServiceImpl`, `PublicMediaServiceImpl` chỉ phụ thuộc port interfaces (`port.in` / `port.out`) và domain models. |
| Domain có phụ thuộc Spring / JDBC / HTTP không? | **ĐẠT** | `ReleaseValidation`, `ReleaseCommands`, `ReleaseException`, `DictionaryRanking`, `CatalogSearch` là Pure Java, được kiểm tra bởi `ModuleArchitectureTest.domainIsFrameworkIndependent`. |
| Repository có xử lý nghiệp vụ vượt quá trách nhiệm không? | **CẦN CẢI THIỆN** | `JdbcCatalogRepository` (704 dòng) trực tiếp thực hiện ranking, deduplication và pagination trong JVM (`hits()`, `slice()`), lẫn lộn trách nhiệm truy xuất dữ liệu (persistence) với điều phối truy vấn/xếp hạng (application). |
| Circular Dependency giữa các module? | **KHÔNG PHÁT HIỆN** | Hướng phụ thuộc hiện tại là `catalog` -> `release.domain`, `release.infrastructure` -> `media.application.port.out` + `media.domain`, `release.application` -> `audit.application.port.in`. Không có vòng lặp, nhưng có **vi phạm ranh giới đóng gói module** (`QA08-006`). |
| Transaction Boundary đặt đúng tầng Application? | **ĐẠT** | Toàn bộ `@Transactional` nằm ở tầng `application.service` (`REPEATABLE_READ` cho read/validation, default `READ COMMITTED` cho `PublicMediaServiceImpl` để recheck sau I/O, `timeout = 120` cho `publish`/`rollback`/`validate`). |

---

## 2. Phân tích chi tiết các lớp trọng điểm

### 2.1 `JdbcCatalogRepository` (704 dòng)
- **Cohesion & Coupling:** Đảm nhiệm cùng lúc 2 outbound port (`CatalogRepository`, `DictionaryRepository`), quản lý 9 truy vấn công khai khác nhau, JSON deserialization (`ObjectMapper`), in-memory ranking/dedup (`hits()`, `RANK`, `BROWSE`), và ánh xạ `PublicRelease` thuộc module `release`.
- **Vấn đề:**
  1. Phụ thuộc trực tiếp vào `com.laoban.release.domain.ReleaseCommands.PublicRelease`, `ReleaseException`, `ReleaseValidation.Counts` (`QA08-006`).
  2. Trộn lẫn SQL persistence với logic điều phối ranking/slicing trong JVM (`QA08-001`, `QA08-011`).
- **Đề xuất refactor (chưa thực hiện):** Tách `JdbcDictionaryRepository` riêng khỏi `JdbcCatalogRepository`; đẩy logic ranking/dedup về `DictionaryServiceImpl` hoặc đẩy text-filtering xuống PostgreSQL indexed projection; dùng DTO/exception thuộc `catalog` thay vì `release.domain`.

### 2.2 `JdbcReleaseValidationRepository` (502 dòng)
- **Cohesion & Coupling:** Triển khai đồng thời cả `ReleaseValidationRepository` (read-only) và `ReleaseCommandRepository` (locking, sealing, rights append, switchActive).
- **Vấn đề:**
  1. Tên class gây hiểu nhầm vì chứa toàn bộ lệnh ghi (`seal`, `switchActive`, `appendRights`, `label`, `lockLevel`, `lockAssets`).
  2. Query `ADMIN` (lines 288–309) có 5 correlated subqueries trên mỗi dòng release.
  3. `candidate()` (lines 180–202) đọc `l.code` và `l.curriculum_id` từ bảng `levels` mutable ngay cả khi được gọi từ `rollback()` (`QA08-007`).
- **Đề xuất refactor:** Tách thành `JdbcReleaseValidationRepository` (read/candidate) và `JdbcReleaseCommandRepository` (locks/writes).

### 2.3 `CatalogServiceImpl` (49 dòng) & `DictionaryServiceImpl` (46 dòng)
- **Đánh giá:** Gọn, sạch, transaction boundary `readOnly = true, isolation = REPEATABLE_READ` hợp lý.
- **Vấn đề nhỏ:** `DictionaryServiceImpl` import `com.laoban.release.domain.ReleaseException` và `PublicRelease` (`QA08-006`); dùng wildcard import `import java.util.*;` và `import org.springframework.transaction.annotation.*;` (`QA08-011`).

### 2.4 `ReleaseCommandServiceImpl` (304 dòng) & `ReleaseValidationServiceImpl` (66 dòng)
- **Đánh giá:**
  - `ReleaseCommandServiceImpl` có luồng khóa nhất quán (`actor -> curriculum -> level -> release -> assets`), phân tách rõ `label`, `rights`, `publish`, `rollback`, `get`, `list`.
  - **Vấn đề 1:** Logic xác minh media integrity (`for (var asset : candidate.assets())`) bị **trùng lặp nguyên vẹn** giữa `ReleaseCommandServiceImpl.check()` (lines 82–88) và `ReleaseValidationServiceImpl.validate()` (lines 56–63).
  - **Vấn đề 2:** `ReleaseCommandServiceImpl.list()` gọi `this::enrich` cho từng phần tử -> N+1 query (`QA08-008`).
  - **Vấn đề 3:** Vi phạm Clean Code quy định tại `AGENTS.md`: wildcard imports (`port.out.*`, `ReleaseCommands.*`, `java.util.*`), khai báo 2 biến trên 1 dòng (`String version = ..., reason = ...;` ở line 138, 165), `if (...) throw ...;` không dùng dấu ngoặc nhọn `{}` (`QA08-011`).

### 2.5 `PublicMediaServiceImpl` (64 dòng)
- **Đánh giá:** Rất tốt về cohesion, bảo mật và transaction semantics. Dùng `ObjectProvider<MediaStorage>` để fail-closed (503) khi storage chưa bật; xác minh `sizeBytes` + SHA-256 trong bộ nhớ có giới hạn (`readNBytes(sizeBytes + 1)`); recheck eligibility trong `READ COMMITTED` sau khi đọc file.

### 2.6 `LocalReleaseMediaIntegrity` (55 dòng)
- **Vấn đề kiến trúc (`QA08-006`):** Nằm ở `release.infrastructure.storage` nhưng trực tiếp import `com.laoban.media.application.port.out.MediaStorage` (outbound port nội bộ của module `media`). Đúng chuẩn Modular Monolith nên giao tiếp qua một `port.in` hẹp của module `media` (ví dụ `MediaIntegrityPort` hoặc `MediaObjectVerificationService`) thay vì inject trực tiếp outbound port của module khác.

### 2.7 `MediaUploadApiTest` (1,525 dòng)
- **Vấn đề (`QA08-011`):** Trở thành God Test Class. Phương thức `managedPublishDictionaryMediaRollbackAndRevocation` cùng các helper kéo dài hơn 800 dòng, gộp chung ~15 kịch bản độc lập (publish, rollback, search, media 304/503, concurrent publish, forced rollback, import race, immutability, negative search). Khi một bước đầu lỗi, toàn bộ các bước kiểm thử phía sau không chạy được.
- **Đề xuất refactor:** Tách thành các class test độc lập theo domain (`ReleaseLifecycleApiTest`, `ReleaseConcurrencyApiTest`, `DictionaryPublicApiTest`, `PublicMediaApiTest`).

---

## 3. Lỗ hổng ArchUnit (`ModuleArchitectureTest.java`)

`ModuleArchitectureTest.java` đã cập nhật danh sách controller mới (`ReleaseValidationController`, `ReleaseCommandController`, `DictionaryController`, `PublicMediaController`), nhưng **chưa bổ sung**:
1. Quy tắc biên cho module `release` (ví dụ `release` không phụ thuộc `..media.application.port.out..` hoặc `..content.infrastructure..`).
2. Quy tắc `catalog` không phụ thuộc `..release..` (hoặc chỉ qua shared kernel / port rõ ràng).
3. Quy tắc kiểm tra vòng lặp giữa các feature package (`slices().matching("com.laoban.(*)..").should().beFreeOfCycles()`).

---

## 4. Kết luận Architecture & Clean Code

Kiến trúc tổng thể đi đúng hướng Hexagonal / Modular Monolith và giữ được tính thuần khiết của tầng Domain. Tuy nhiên còn các điểm cần xử lý về coupling giữa `catalog`/`release`/`media` (`QA08-006`), trùng lặp logic verify media, N+1 ở `list()` (`QA08-008`), và tuân thủ Clean Code / tách nhỏ God Test (`QA08-011`).
