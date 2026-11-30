# Architecture baseline — 2026-12-01

Tên Lao Ban Learning, UI 老板, repository public, Java 21. Kế thừa System Design v0.3 (Hanzi Master): 130 FR, 27 NFR, 37 screen (33 MVP). Spring Boot modular monolith, PostgreSQL (Supabase chỉ host), R2, Expo/SQLite, React Admin, Python pipeline. Guest lookup, learner authentication, local-only progress, FSRS, admin publishing. Lộ trình TBD. Không dùng home server.

## Quyết định còn mở
Identity: phương thức login, email verification/reset, admin bootstrap, refresh/logout, offline lifetime, xóa tài khoản. FSRS: version, card granularity, retention, learning steps, mastery. Data: chuẩn HSK, stable IDs, quyền phân phối, TTS voice/license, coverage stroke. Deployment: cloud provider/free limits, iOS signing. Database và API draft cần review trước migration nghiệp vụ.

Không phát hành dataset Hanzii công khai trước xác minh giấy phép. Không mua cloud trong Sprint 0.
