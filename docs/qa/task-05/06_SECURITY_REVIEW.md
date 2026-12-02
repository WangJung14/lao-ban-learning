# 06. Security Review — Task 05

## 1. Phạm vi và Phương pháp đánh giá
- Đối tượng: 16 API Media & Content Integration dưới `/api/v1/admin`, [SecurityConfiguration.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/shared/security/SecurityConfiguration.java), [LocalMediaStorage.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/storage/LocalMediaStorage.java), [LocalMediaStaging.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/storage/LocalMediaStaging.java), [StrictMediaUploadCodec.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/validation/StrictMediaUploadCodec.java), [JdbcMediaRepository.java](file:///d:/Lao-Ban-Learning/backend/src/main/java/com/laoban/media/infrastructure/persistence/JdbcMediaRepository.java).
- Thực nghiệm tự động trên môi trường cô lập qua [MediaSecurityAuditTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/qa/MediaSecurityAuditTest.java), [MediaStorageRecoveryAuditTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/qa/MediaStorageRecoveryAuditTest.java), và [MediaUploadAndCodecAuditTest.java](file:///d:/Lao-Ban-Learning/backend/src/test/java/com/laoban/media/qa/MediaUploadAndCodecAuditTest.java).

---

## 2. Kết quả kiểm tra theo Nhóm lỗ hổng

| Nhóm kiểm tra | Kết quả | Chi tiết quan sát thực tế |
|---|---|---|
| **Authentication & RBAC (16 API)** | **PASS** | Guest (không token) và JWT giả mạo/hỏng bị chặn `401 Unauthorized` trên đủ 16 route. Role `USER` bị chặn `403 Forbidden`. |
| **Revoked / Demoted / Suspended ADMIN** | **PASS** | Dù giữ JWT `ADMIN` còn hạn, khi bị hạ quyền xuống `USER` hoặc chuyển `SUSPENDED` trong `identity_users`, mọi API media (kể cả `GET`) đều gọi `audit.requireAdmin(actor)` (`FOR SHARE`) và trả `401`/`403` (`AUDIT_FORBIDDEN`). |
| **IDOR / BOLA (Upload Ownership)** | **PASS** | ADMIN B gọi `GET /uploads/{id}`, `PUT /uploads/{id}/content`, `POST /uploads/{id}/complete` của ADMIN A đều trả `404 Not Found` (không để lộ sự tồn tại upload của actor khác). |
| **CSRF & Production Isolation** | **PASS** | Hệ thống dùng Bearer JWT (`STATELESS`), không dùng cookie session; profile `!local & !test` kích hoạt `SecurityConfiguration.production` với `anyRequest().denyAll()` (chỉ mở public catalog & `/actuator/health`); cả 3 Media controllers và services chỉ bật khi `@Profile("local \| test")` và `media.storage.enabled=true`. |
| **SQL Injection** | **PASS** | Mọi truy vấn `JdbcMediaRepository` sử dụng PreparedStatement tham số hóa `?`; filter `sha256` kiểm tra regex `[0-9a-f]{64}` ở cả service và repository. Probe `?sha256=' OR 1=1--` trả `400` không lộ chi tiết SQL. |
| **Path Traversal (POSIX / Key)** | **PASS** | `StorageKey` bắt buộc `sha256` khớp `[a-f0-9]{64}`; tên file staging & final do server sinh, bỏ qua hoàn toàn tên file từ client. |
| **Windows NTFS Junction / Reparse Point** | **FAIL (`MEDIA-QA-003`)** | **Lỗ hổng High**: `LocalMediaStorage.checkDirectory` và `LocalMediaStaging.directory` kiểm tra `!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)`. Trên Windows 11 NTFS, `isDirectory(..., NOFOLLOW_LINKS)` trả về **`true`** cho Directory Junction (`mklink /J`), dẫn tới file được ghi trực tiếp ra ngoài `media.storage.root` (`QA_PROBE_WINDOWS_JUNCTION_BYPASSED=true`). |
| **Unsafe File Upload — Image Polyglot** | **FAIL (`MEDIA-QA-005`)** | `StrictMediaUploadCodec.image` chỉ gọi `ImageIO` đọc frame 0, không kiểm tra phần dữ liệu dư sau PNG `IEND` hay JPEG `EOI`. File PNG/JPEG gắn kèm payload `<?php echo 'polyglot'; ?>` vẫn được chấp nhận (`QA_PROBE_PNG_TRAILING_ACCEPTED=true`, `QA_PROBE_JPEG_TRAILING_ACCEPTED=true`). |
| **Stored XSS Risk — Stroke JSON** | **FAIL (`MEDIA-QA-005`)** | `StrictMediaUploadCodec.stroke` chỉ kiểm tra `isTextual() && !isBlank()`, chấp nhận `"strokes": ["<script>alert(1)</script>"]` và các trường không xác định (`QA_PROBE_STROKE_NON_SVG_ACCEPTED=true`). Nếu admin-web/mobile render chuỗi `strokes` không escape đúng cách vào SVG/DOM sẽ có nguy cơ Stored XSS. |
| **Decompression Bomb & Resource Exhaustion** | **PASS (có lưu ý)** | Header kích thước ảnh (`width <= 4096`, `height <= 4096`, `width*height <= 16M`) được kiểm tra **trước** `reader.read(0)`. Giới hạn stream `readBounded` chặn payload vượt quá 512 KiB / 2 MiB / 5 MiB (`413`). Lưu ý heap tối đa ~64 MB/request khi decode ảnh 16M pixels đồng thời. |
| **Preview MIME Confusion & Cache** | **PASS** | `GET /media/{id}/preview` trả chính xác MIME (`audio/mpeg`, `image/png`, `image/jpeg`, `image/webp`, `application/json`), kèm `Cache-Control: no-store` và `X-Content-Type-Options: nosniff`. |
| **Error Leakage & Stack Traces** | **PASS (trừ lỗi 500 `MEDIA-QA-004`)** | Các lỗi `MediaException` không lộ đường dẫn tuyệt đối của filesystem. Tuy nhiên lỗi `\u0000` và JSONB expansion (`MEDIA-QA-004`) gây unhandled `DataIntegrityViolationException` (`500`). |
| **Mass Assignment** | **PASS** | Upload declaration whitelist chính xác 8 fields (`StrictMediaUploadCodec.FIELDS`); các DTO controller dùng Java `record` immutable với validation chặt chẽ. |

---

## 3. Khuyến nghị bảo mật bắt buộc
1. Sửa `LocalMediaStorage` và `LocalMediaStaging` để chặn mọi reparse point / Windows Junction (kiểm tra `BasicFileAttributes.isSymbolicLink() || attrs.isOther()` với `LinkOption.NOFOLLOW_LINKS`, kết hợp đối chiếu `toRealPath()` nằm trong `root.toRealPath()`).
2. Bắt/chặn `\u0000` trong `StrictMediaUploadCodec.decode` trước khi xuống PostgreSQL và chặn lỗi `DataIntegrityViolationException` chung ở lớp exception handler để tránh rò rỉ 500.
3. Chặn trailing bytes sau `IEND`/`EOI` của PNG/JPEG và kiểm tra cú pháp SVG path (`^[MmLlHhVvCcSsQqTtAaZz0-9.,+\-\s]+$`) cùng whitelist top-level keys (`strokes`, `medians`, `radStrokes`) cho `HANZI_WRITER_JSON`.
