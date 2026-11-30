# 老板 · Lao Ban Learning

Ứng dụng học tiếng Trung cho Android/iOS, tra cứu công khai, học cần đăng nhập, FSRS offline và Admin Web. Sprint 0 là nền tảng, không phải bản production.

## Kiến trúc
Mobile (Expo/SQLite) và Admin Web (React/Vite) → REST API Spring Boot Java 21 → PostgreSQL; R2 cho multimedia. Python chuẩn bị nội dung. Supabase chỉ hosting PostgreSQL. Không self-host tại nhà.

## Phát triển
Đọc [quy tắc](AGENTS.md), [backlog](docs/sprint/SPRINT_0.md) và [quyết định](docs/architecture/DECISIONS.md). Các scaffold đang ở trạng thái kiểm thử; xem hướng dẫn từng thư mục. Không đưa dữ liệu crawl hoặc secret lên GitHub.
