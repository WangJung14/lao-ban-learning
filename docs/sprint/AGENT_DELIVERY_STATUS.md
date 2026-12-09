# Lao Ban Learning — Trạng thái bàn giao và công việc còn mở
Ngày 09/12/2026. PO yêu cầu chuyển sang Coding Agent triển khai theo sprint, Tech Lead review tổng hợp. Đây là checkpoint bàn giao, không phải QA sign-off hay merge authorization.

## Baseline
- Nhánh làm việc: `feature/task09-r5-mvp-harness`. Parent trước commit tài liệu bàn giao: `43354ed5261d50e4fc177149889213efe303617c`. Agent lấy HEAD mới nhất sau commit tài liệu, kiểm tra diff/ancestry và working tree sạch; không dùng SHA parent như HEAD bắt buộc.
- PR #23 vẫn draft/chưa merge, runtime parent 6fe66c0ec04123bcaac7150333556d2370b56348. Không sửa PR #23, develop/main hoặc tạo nhánh rời không cần thiết.
- Benchmark source d23391839ed0618ef42db33aac54b65cdcacec60, run [48247783427](https://github.com/WangJung14/lao-ban-learning/actions/runs/48247783427), attempt 1. Healthy verdict artifact 16258765228; Fault verdict artifact 16259375418. Resource verdict [run 48248997812 / job 148114498263](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812/job/148114498263) trên parent tài liệu. 60/60 full cells, 72000 attempts, evidenceComplete=true, không thiếu artifact, combinedVerdict=PASS chỉ Control eligible. Đây là synthetic 504-word acceptance, không phải benchmark real HSK1.

## Trạng thái và evidence còn thiếu
| Công việc | Kết quả đã có | Việc còn lại |
|---|---|---|
| R5.01 | Migration/technical local PASS phạm vi đã thực thi, 32 Flyway rows thành công, 10/10 content hashes khớp | đối chiếu evidence local, QA độc lập |
| R5.02 | 504 words, 300 Han, 828 links, 504 default audio (461 native/43 TTS), 300 strokes; physical media 794/794 PASS; API verification full PASS | xác minh evidence thực tế; rights/linguistic clearance chưa có |
| R5.03 | Draft validation denied, public isolation 1623/1623, PG/demo search 1021/1021, ES synthetic integration 3/3 | real HSK1 còn DRAFT, actual eligible publication/search parity BLOCKED |
| R5.04 | 12 backend + 4 ZIP verifier tests PASS, synthetic ZIP verified; real media inventory 5.396 MiB | actual eligible HSK1 ZIP/download BLOCKED |
| R505-01/02 | PO approved criteria/matrix | giữ nguyên |
| R505-03/04R/04R2 | harness + proxy regression + runner lifecycle; full healthy retest passed | giữ evidence lỗi lịch sử, không tuyên bố đã cô lập từng nguyên nhân |
| R505-04 | 12/12 Healthy cells PASS cả hai policy | ghi vào consolidated verdict |
| R505-05 | 48/48 fault cells có evidence; Control PASS, Candidate FAIL | phân tích per-group worst và ghi nhận finding; không tối ưu Candidate chỉ để xanh |
| R505-06 | 60/60 resource evidence, cả hai PASS ngưỡng đã đo; Control PG 7.82%, ES 72.15%; Candidate PG 7.76%, ES 72.22% | PG CPU, isolated JVM RSS, PG post-load recovery peak chưa đủ; production sizing/independent QA HOLD |
| R505-07 | Chưa có consolidated report chính thức | đối chiếu raw verdict/metrics, đề xuất Control, giữ Candidate off |
| R5.06 | Chưa ký final acceptance | đối chiếu real/synthetic evidence, findings, exact-head QA và gate register |
| R4 50K | HOLD riêng | deferred scaling; không hạ tiêu chuẩn |
| D0/D1/G-INTEGRATION + per-feature gates | HOLD theo design freeze | phân biệt design-entry và runtime-release evidence; đề xuất amendment nếu có vòng phụ thuộc, chỉ người có thẩm quyền duyệt |

Local evidence được báo cáo từ D:\LaoBan-R5-QA và D:\LaoBan-Backups\r5-acceptance-20261209-110216. Các file gồm r502-db-coverage.txt, r502-media-integrity.csv, r502-semantic-integrity.txt, r502-api-20261209-112816/verify-coverage.json, r503-release-validation.json, r503-public-isolation-v2 evidence, r503-search-consolidated.json, r503-elasticsearch-integration.log, r504-offline-integration.log, r504-zip-verification.json, r504-real-media-size.txt. Đây là thông tin bàn giao từ các lần thực thi local, không phải file đã upload repo. Nếu không truy cập được, ghi NOT_VERIFIED/BLOCKED và yêu cầu evidence tối thiểu, không bịa hash hoặc test. Không upload raw corpus, credentials, private media. Draft id ace1789d-a392-41fe-92c2-390f039325a9; không phát hành hoặc tự chuyển quyền PENDING thành CLEARED.

## Khuyến nghị
Control là cấu hình đủ điều kiện synthetic MVP; giữ runtime mặc định và Candidate/fair admission tắt, không thêm Redis hay tối ưu 50K vô căn cứ. 2 GiB PG, 2 GiB ES, 768 MiB JVM heap, pool 5 là cấu hình benchmark, không phải sizing production. PO giao triển khai theo plan không đồng nghĩa chấp thuận thay đổi nghiệp vụ/rights/gate hoặc merge. S0 đã có báo cáo/tooling; báo cáo đó không phải QA sign-off hay gate approval. Batch kế tiếp được PO duyệt là Sprint 0.5 theo DEC-WF-04, chỉ thực hiện bounded evaluator/evidence tooling, BE-DESIGN candidate review, QA09 disposition và gate/DoR proposal. Không tự ký QA.


## DEC-WF-04 — Sprint 0.5 approval addendum (2026-12-09)

- PO đã phê duyệt Sprint 0.5 — Design Acceptance & Gate Unblocking.
- Authorized branch: `agent/sprint-0-5-design-acceptance`, tạo từ baseline `f965c1f2139c9298eb11455a009d955a4b49897d`.
- Detailed scope and execution order: [TASK_09_SPRINT_0_5_DESIGN_ACCEPTANCE_PLAN.md](TASK_09_SPRINT_0_5_DESIGN_ACCEPTANCE_PLAN.md).
- Agent execution rules updated in [AGENT_EXECUTION.md](AGENT_EXECUTION.md); master plan updated in [AGENT_MASTER_SPRINT_PLAN.md](AGENT_MASTER_SPRINT_PLAN.md).
- DEC-WF-04 authorizes Sprint 0.5 work only. It does not approve D0, D1, G-INTEGRATION, G-CORE, G-QUIZ, G-MEM, G-SECURITY, G-RECOVERY, G-RESOURCE, G-STROKE, G-MEDIA, G-ASSESS, G-SCOPE or any other gate.
- Learning runtime remains unauthorized; Candidate remains OFF; no merge/deployment/publication is authorized.
- Final status must be `READY_FOR_TECH_LEAD_REVIEW` or `HOLD`, never gate OPEN/APPROVED by Agent inference.

## DEC-WF-05 — Sprint 1 Experimental Candidate Handoff (2026-12-09)

- PO approved `DEC-WF-05`: experimental candidate implementation of Sprint 1 (`09E.02`, `09K.02`, `09M.02`, `09F.01`, `09H.01`) on isolated feature branch `feature/task09-sprint1-learning-definitions` branched from reviewed Sprint 0.5R baseline `f6306f3f03f5a924b6b44cd3430914d017cb3da2`, using synthetic fixtures and isolated Testcontainers PostgreSQL 17.
- Candidate implementation completed with additive migration `V31__learning_definitions_foundation.sql` (zero edits to `V1–V30`), pure-Java `com.laoban.learning.domain`, application services/ports, JDBC repositories, unit tests, PostgreSQL 17 fresh + V30→V31 upgrade + 15/15 AC integration tests, and ArchUnit verification.
- Detailed handoff report and consolidated blocker matrix: [TASK_09_SPRINT_1_COMPLETION_REPORT.md](TASK_09_SPRINT_1_COMPLETION_REPORT.md).
- Boundaries strictly preserved: zero learner-progress APIs, zero backend FSRS execution, zero publication/Sprint 2 APIs, zero edits to real HSK1 data or protected registers (`TASK_09_FINAL_DECISION_REGISTER.json`, `TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json`, `scripts/acceptance/batch-inventory.json`).
- All gates remain `HOLD`, search `Candidate` remains `OFF`, `Learning Runtime` remains `false`, Independent QA remains `NOT_SIGNED`, and exact-head remote CI remains `NOT_RUN` (`gh` CLI unavailable locally; Tech Lead to inspect remote Actions on pushed branch).
- Status: `READY_FOR_TECH_LEAD_REVIEW` (stopped after Sprint 1; Sprint 2 not started).
