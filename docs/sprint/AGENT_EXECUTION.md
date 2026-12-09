# Coding Agent — Execution instructions
Repo WangJung14/lao-ban-learning. Current authorized branch `agent/sprint-0-5-design-acceptance`. Đọc [trạng thái bàn giao](AGENT_DELIVERY_STATUS.md), [Master Sprint Plan](AGENT_MASTER_SPRINT_PLAN.md) và các tài liệu nguồn trong plan. PO yêu cầu coding agent triển khai theo batch, tổng hợp báo cáo khi hoàn tất phần được phép.

## Preflight
Fetch remote, kiểm tra current head/clean tree và ancestry từ baseline `f965c1f2139c9298eb11455a009d955a4b49897d`. Branch Sprint 0.5 được tạo riêng từ baseline này; không dùng nhầm branch hoặc PR #23. Nếu baseline/ancestry thay đổi ngoài dự kiến, báo blocker, không ghi đè. Dùng đúng branch được giao, không merge/rebase/force push. Không mở phase/gate bằng chính kết luận của Agent.

## Sprint 0.5 — DEC-WF-04 (current authorized batch)
Đọc và làm theo toàn bộ [Sprint 0.5 Design Acceptance Plan](TASK_09_SPRINT_0_5_DESIGN_ACCEPTANCE_PLAN.md). PO đã duyệt Sprint 0.5 ngày 09/12/2026; phê duyệt này **không** phải gate approval.

Thứ tự batch: WP0 provenance/artifact archive → WP1 independent fail-closed R505 evaluator + mutation tests → WP2 R5.06/operator acceptance evidence → WP3 tám BE-DESIGN candidates theo dependency → WP4 QA09-01..12 disposition → WP5 gate phase mapping/DoR proposal → WP6 final handoff.

Chỉ sửa bounded evaluator/test/evidence tooling trong `scripts/r505_consolidated/` và tài liệu/fixtures thuộc phạm vi. Không triển khai runtime/API/migration/mobile/admin, không thay SRS/DEC/AC/threshold/rights, không publish dữ liệu, không bật Candidate, không merge/deploy. Các gate trong Decision Register và blocker register phải giữ nguyên HOLD. Không đánh dấu finding CLOSED hoặc task APPROVED nếu chưa có reviewer/approver đúng thẩm quyền. Nếu cần thao tác local không có trong môi trường Agent, ghi BLOCKED_ENVIRONMENT và chuẩn bị đúng lệnh/evidence cho Operator; không giả kết quả.

Bàn giao khi mọi phần an toàn đã làm xong; task bị chặn ghi rõ blocker/owner/evidence cần có. Verdict cuối chỉ được là READY_FOR_TECH_LEAD_REVIEW hoặc HOLD; tuyệt đối không ghi gate OPEN/APPROVED. Không yêu cầu PO review từng commit thông thường.

## S0 — historical handover (previous batch)
S0 đã có báo cáo R505-07/R5.06 và gate/DoR runbook; các báo cáo đó chưa phải independent QA sign-off, design freeze hay merge approval. Không chạy lại S0 thay cho Sprint 0.5 trừ khi WP0 chứng minh artifact/provenance thiếu hoặc sai.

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
