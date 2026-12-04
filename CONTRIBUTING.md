# Đóng góp

Tạo branch từ develop: feature/*, fix/*, chore/*, docs/*. Conventional Commits. PR nhỏ, liên kết task, mô tả phạm vi, cách kiểm thử, rủi ro; yêu cầu review trước merge. Không force-push main/develop. Không ghi đè migration đã áp dụng. Không đưa dữ liệu chưa cấp phép hoặc secrets vào commit.

## Java Clean Code

- Java 21; indent 4 spaces (AOSP), one statement per line, multiline method bodies, consistent whitespace and import order. Use Google Java Format 1.25.2; do not compress controllers, services, repositories or tests into one-line blocks.
- Keep business validation in domain/application services, controllers thin, JDBC in infrastructure, constructor injection through ports/interfaces. Name methods by intent, extract duplicated logic, and use focused regression tests.
- Run `bash scripts/check-java-format.sh` from the repository root. CI checks the normalized Task 08 files plus Java files changed by a PR without rewriting them. Older untouched files are not reformatted wholesale. For formatting locally, run the same pinned formatter with `--aosp --replace` on changed Java files. Python uses the existing Ruff check and format gate.
- Formatter success is not a substitute for review: assess transaction boundaries, authorization, validation, algorithmic complexity and failure paths. Require all four CI jobs to pass on the reviewed HEAD before merge.
