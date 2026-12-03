# Quy tắc phát triển Lao Ban Learning

- Java 21, Spring Boot modular monolith; không thay backend bằng BaaS. Mobile Expo TypeScript, SQLite; Admin React/Vite; Python pipeline.
- Guest chỉ tra cứu/nghe mẫu/xem nét; học, quiz, viết tương tác, FSRS yêu cầu tài khoản. Đồng bộ nhiều thiết bị chưa thuộc MVP.
- Không áp đặt lộ trình 14 ngày, ngưỡng mastery, FSRS parameters, hoặc thời hạn offline chưa duyệt.
- Không triển khai schema nghiệp vụ/API cuối cùng trước review các draft. Giữ Screen ID và FR ID. Public catalog chỉ từ snapshot phát hành; revision bất biến; tiến độ tách theo account và stable ID.
- Mọi API bảo vệ phải kiểm tra quyền server; không đưa secrets, token, dữ liệu cá nhân, dữ liệu Hanzii hoặc media chưa được cấp phép vào repository public. Dùng synthetic fixture.
- Không tự mua dịch vụ, deploy production hoặc merge main. Tạo feature branch/PR; ghi rõ test thực sự đã chạy và các blocker. Không bypass CI.
- UI hiển thị 老板, Modern Chinese Minimalism; token gốc giữ tại design system; không sao chép thương hiệu Duolingo.

- Backend-first (2026-12-01): giữ nguyên mobile/ và admin-web/ cho đến khi backend/API được nghiệm thu; mỗi module có OpenAPI, Postman và automated tests. CI frontend hiện hữu vẫn chạy, không bypass.

- Mỗi nghiệp vụ là một commit nhỏ theo format `feat : login`, `fix : ...`; commit bao gồm implementation, JUnit tests và contract liên quan; CI không bypass; không gộp toàn bộ module vào một commit.

- Backend package-by-feature: mỗi module nghiệp vụ có api, application (port/in service interfaces, port/out adapter contracts, service implementations, model), domain (business rules/value objects), infrastructure (persistence/security/mail). Controller constructor inject input interface; không inject implementation, repository, JdbcTemplate hay mailer. SQL/JWT encoding/SMTP nằm trong adapters. Application sở hữu transaction, domain không phụ thuộc Spring. ArchUnit kiểm tra ranh giới khi CI. Không tạo interface vô nghĩa cho helper nội bộ hoặc probe không có nghiệp vụ.

- Clean code: one statement per line, explicit imports, meaningful names, readable indentation, small cohesive functions, no compressed one-line control flow. Python uses Ruff lint/format and unittest. Review formatting before push. Never bypass failing checks.
