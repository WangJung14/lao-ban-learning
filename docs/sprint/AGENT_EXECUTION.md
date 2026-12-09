# Coding Agent — Execution instructions
Repo WangJung14/lao-ban-learning. Branch `feature/task09-r5-mvp-harness`. Đọc [trạng thái bàn giao](AGENT_DELIVERY_STATUS.md), [Master Sprint Plan](AGENT_MASTER_SPRINT_PLAN.md) và các tài liệu nguồn trong plan. PO yêu cầu coding agent triển khai theo batch, tổng hợp báo cáo khi hoàn tất phần được phép.

## Preflight
Fetch remote, kiểm tra current head/clean tree và ancestry từ parent `43354ed5261d50e4fc177149889213efe303617c`. Commit bàn giao chỉ thêm ba file AGENT_*.md. Nếu baseline đã bị thay đổi ngoài dự kiến, báo blocker, không ghi đè. Dùng branch được giao, không merge/rebase/force push. Không mở phase/gate bằng chính kết luận của Agent.

## S0 — thực hiện ngay
- S0-01 R505-07: lấy artifacts exact run 48247783427 attempt 1 source d23391839ed0618ef42db33aac54b65cdcacec60, resource run 48248997812. Kiểm tra đủ 12 healthy + 48 fault cells, paired schedules, 1200 attempts/cell, raw group verdict, worst P95 all-attempt và success, controlled 503 aggregate/từng segment, correctness/route/recovery, resource caps và missing evidence. Không chạy lại 72000 request nếu evidence đủ. Đề xuất Control nếu đúng evidence; Candidate off, 50K HOLD. Viết TASK_09_R505_07_CONSOLIDATED_VERDICT.md.
- S0-02 R5.06: đối chiếu R5.01–R5.05, local evidence paths trong status, real HSK1 vs synthetic, migration/bytes/coverage/draft isolation/release/search/ZIP. Không publish thật, grant rights, upload media/private corpus hoặc chạm DB thật. File chưa truy cập => NOT_VERIFIED/BLOCKED. Ghi rõ PG CPU, peak RSS riêng JVM và PG recovery peak chưa đủ. Viết TASK_09_R5_06_FINAL_ACCEPTANCE_REPORT.md + machine-readable matrix (gate, status, expected, actual, SHA, artifact, gap, owner, next action).
- S0-03 D0/D1/G-INTEGRATION và 12 QA09 findings: canonical digest, writer lock/fence, duty separation, language/rights/security/native trust/restore, independent QA. Xác định DoR cho E.02/K.02/M.02/F.01/H.01. Nếu dependency cycle, đề xuất gate phase mapping rõ reviewer/approval; không tự sửa gate. Chuẩn bị một session local duy nhất cho evidence thật cần operator. Không code Learning Runtime khi chưa đủ entry.
- S0-04: báo cáo, evidence matrix, blocker register, đề xuất Control và S1 readiness. Không tự ký QA. Chỉ docs và bounded test/evidence tooling; runtime changes phải thuộc task đã được mở đúng gate.

## S1 trở đi
Thực hiện theo master plan và dependency/AC chính thức của 09A.08. Trước mỗi task tự kiểm tra entry; chỉ code khi có evidence về gate đã chấp thuận và phase được phép. Được làm liền mạch tất cả task eligible, tự sửa lỗi thông thường, tự test; không yêu cầu PO duyệt từng commit. Task bị chặn thì không code phần phụ thuộc, tiếp tục phần độc lập được phép. Nếu toàn bộ phần còn lại bị chặn, kết thúc batch với báo cáo blocker cụ thể; không tuyên bố hoàn tất toàn dự án. Không tự hạ gate để hoàn thành tất cả sprint.

## Ngưỡng khóa
5/10 clients, 3 independent rounds, >=120s, >=100/group; healthy cold P95<=500ms, fault cold<=1000ms, warm<=200ms, detail<=150ms; all-attempt và successful P95 riêng; healthy 0% 503, fault cold <=10% mỗi nhóm và aggregate, warm/detail 100%, 0 wrong response/OOM/timeouts; PG/ES peak <=80% caps. Không đổi SRS, DEC, AC, feature flags hoặc rights. Không auto merge, production release, native/device QA giả, public HSK1 publish, sửa historical migrations hoặc upload secrets.

## Handoff duy nhất sau batch
Tổng hợp Sprint/task PASS/FAIL/BLOCKED/NOT_RUN, exact final SHA, commits/files/schema/API, AC mapping, actual test commands/counts & CI links, findings/severity, fixes/rollback, residual risks, các quyết định TL/PO cần duyệt. Push đúng branch nếu được cấp quyền, không merge. Để Tech Lead review tổng hợp; independent QA và approval giữ riêng. Nếu không thể push, trả patch. Không giả kết quả CI hoặc review.
