# Sprint 0.5 — Design Acceptance & Gate Unblocking

**Decision:** DEC-WF-04 — PO APPROVED  
**Approval date:** 2026-12-09  
**Approval record:** PO approved in the project conversation: “Mình duyệt DEC-WF-04. Hãy cập nhật GitHub, lập Sprint 0.5 chi tiết và giao Agent triển khai. Không tự mở gate khi chưa có phê duyệt.”  
**Delivery branch:** `agent/sprint-0-5-design-acceptance`  
**Baseline:** `feature/task09-r5-mvp-harness` @ `f965c1f2139c9298eb11455a009d955a4b49897d`  
**Status:** AUTHORIZED TO EXECUTE SPRINT 0.5 ONLY — ALL EXISTING GATES REMAIN HOLD

## 1. Mục tiêu

Sprint 0.5 chuẩn bị và hoàn thiện bằng chứng để Tech Lead, Security, Content Reviewer, Independent QA và PO có thể xem xét các gate còn mở. Sprint này xử lý:
1. Công cụ tổng hợp benchmark R505-07 và kiểm tra tính đúng đắn của kết quả từ dữ liệu gốc.
2. Các bằng chứng tài nguyên, nghiệm thu HSK1 thực tế và các bước cần Operator thực hiện trong môi trường local.
3. Tám task thiết kế BE-DESIGN đang ở trạng thái CANDIDATE.
4. Mười hai finding QA09 và các bằng chứng cần để đóng từng finding.
5. Bảng phân loại điều kiện vào thiết kế, điều kiện bắt đầu code và điều kiện nghiệm thu/phát hành.
6. Hồ sơ bàn giao tổng hợp để Tech Lead và các reviewer độc lập xem xét.

**Sprint 0.5 không phải Sprint triển khai Learning Runtime.** Kết quả mong đợi là tài liệu/fixture/test harness có thể kiểm tra lại, đề xuất kỹ thuật và hồ sơ READY_FOR_REVIEW. Không tự chuyển thành READY_TO_CODE.

## 2. Quyền hạn và giới hạn bắt buộc

DEC-WF-04 chỉ cho phép thực hiện Sprint 0.5. Không có quyền tự thay đổi bất kỳ trạng thái gate nào.

### 2.1 Các gate phải giữ nguyên

Các gate sau phải giữ đúng trạng thái hiện tại trong `TASK_09_FINAL_DECISION_REGISTER.json` và blocker register:

- D0 — HOLD
- D1 — HOLD
- G-INTEGRATION — HOLD
- G-CORE — HOLD
- G-QUIZ — HOLD
- G-MEM — HOLD
- G-SECURITY — HOLD
- G-RECOVERY — HOLD
- G-RESOURCE — HOLD

Các gate liên quan khác cũng tiếp tục HOLD: G-STROKE, G-MEDIA, G-ASSESS, G-SCOPE và mọi prerequisite được định nghĩa trong SRS/SDD/backlog. Không sửa register để biến PROPOSED thành APPROVED; không đánh dấu finding là CLOSED nếu chưa có bằng chứng và reviewer đủ thẩm quyền.

### 2.2 Không được làm

- Không sửa SRS, quyết định DEC/CR đã được PO duyệt, AC/NAC/BAC/INV hoặc ngưỡng benchmark để làm cho test PASS.
- Không tự chấp thuận gate amendment, không tự phê duyệt thiết kế, không ký Independent QA thay người độc lập.
- Không triển khai Learning Runtime, API runtime, migration mới, schema production, mobile, admin-web hoặc thay đổi feature flag.
- Không publish HSK1 thật, không chuyển quyền dữ liệu PENDING thành CLEARED, không cấp rights, không upload corpus/media riêng tư.
- Không thay đổi benchmark threshold, không giả lập kết quả Operator, không bỏ qua failed artifacts, không chạy lại benchmark chỉ để tìm kết quả xanh.
- Không merge vào `develop`/`main`, không deploy, không bật Candidate. Không sửa PR #23 hoặc các PR/branch ngoài phạm vi.
- Không force-push, không sửa historical migration V1–V30, không đưa credentials/secrets vào Git.

### 2.3 Được phép

- Đọc và đối chiếu tài liệu, code, lịch sử CI và artifact đã có.
- Sửa bounded test/evidence tooling thuộc R505 evaluator; bổ sung unit/mutation tests.
- Tạo fixture tổng hợp không chứa dữ liệu riêng tư.
- Hoàn thiện tài liệu thiết kế, ma trận bằng chứng, runbook, blocker register dạng bản đề xuất.
- Chuẩn bị lệnh/operator checklist cho bước chỉ chạy được trong môi trường local; nếu không truy cập được môi trường thì ghi BLOCKED_ENVIRONMENT và chỉ rõ bằng chứng cần Operator cung cấp.
- Tự kiểm thử, tự sửa lỗi trong phạm vi cho phép và bàn giao theo một lần tổng hợp.

## 3. Baseline đã xác minh

### 3.1 Git và PR

- Baseline branch: `feature/task09-r5-mvp-harness`
- Baseline SHA: `f965c1f2139c9298eb11455a009d955a4b49897d`
- Sprint 0.5 branch được tạo riêng từ đúng baseline trên: `agent/sprint-0-5-design-acceptance`
- PR #23 là draft, chưa merge; head của PR #23 là `feature/task09-r4-admission-fairness`, base `develop`. Không sửa PR #23.

### 3.2 Benchmark R505-07

Nguồn đã được bàn giao:
- Source benchmark run: [48247783427](https://github.com/WangJung14/lao-ban-learning/actions/runs/48247783427), attempt 1, source SHA `d23391839ed0618ef42db33aac54b65cdcacec60`.
- Resource run: [48248997812](https://github.com/WangJung14/lao-ban-learning/actions/runs/48248997812).
- Consolidated artifact: `r505-consolidated-verdict`, artifact ID `16262665740`.

Kết quả hiện tại chỉ là synthetic 504-word MVP screening:
- 60/60 cells, 72,000/72,000 attempts, raw paired schedules 60/60; evidenceComplete=true.
- Control đủ điều kiện synthetic MVP.
- Candidate không đủ điều kiện và phải OFF.
- 50K scale: HOLD.
- Real HSK1 acceptance: BLOCKED.
- Production sizing: HOLD.
- Independent QA: HOLD.
- Merge: HOLD.

Không diễn giải synthetic PASS thành real HSK1, production readiness hoặc merge approval.

### 3.3 Thiếu bằng chứng tài nguyên đã biết

Các khoảng trống đã được ghi nhận:
- PG CPU usage không có trong source benchmark artifacts.
- Isolated JVM peak RSS chưa được ghi; GNU time hiện chỉ cung cấp max RSS của tiến trình Maven được đo.
- PG memory.peak hiện bao phủ từ lúc container khởi động đến hết workload, chưa tách được peak trong các bước recovery sau tải.
- Real HSK1 publication/search parity/offline ZIP còn bị chặn bởi rights.
- Production sizing và 50K vẫn HOLD.

Agent phải xác minh lại trên artifact gốc. Không tự suy ra giá trị còn thiếu.

## 4. Phạm vi công việc và thứ tự thực hiện

### WP0 — Preflight, provenance và lưu trữ bằng chứng

**Việc cần làm**
1. Xác nhận branch mới bắt đầu từ đúng baseline SHA; working tree sạch trước khi sửa.
2. Kiểm tra ancestry và diff; không lấy commit cũ làm HEAD nếu branch đã tiến lên hợp lệ.
3. Thu thập metadata của các run/artifact nêu tại mục 3.2 và các artifact raw tương ứng.
4. Lưu manifest gồm run ID, attempt, source SHA, artifact ID, tên file, kích thước, checksum SHA-256 và thời hạn lưu nếu API cung cấp.
5. Không đưa raw corpus, media riêng tư hoặc secret vào repo.

**Đầu ra**
- `TASK_09_S05_EVIDENCE_PROVENANCE.md`
- `TASK_09_S05_ARTIFACT_MANIFEST.json`

**Điều kiện đạt**
- Có thể truy ngược mỗi kết luận benchmark đến đúng run, attempt, SHA và artifact.
- Artifact không truy xuất được phải ghi NOT_VERIFIED/BLOCKED, không thay bằng số liệu nhớ lại.

### WP1 — R505-07: gia cố consolidated evaluator

**Phạm vi code được phép:** chỉ `scripts/r505_consolidated/` và test/evidence docs liên quan. Nếu cần sửa ngoài phạm vi này, dừng và trình Tech Lead.

**Việc cần làm**
1. Đọc evaluator hiện tại và schema dữ liệu thô của source/resource artifacts.
2. Đối chiếu từng cell, scenario, client count, round, policy, release ID và schedule giữa dữ liệu gốc với verdict tổng hợp.
3. Bổ sung kiểm tra độc lập từ raw samples cho số lượng request, latency, success, controlled 503, unexpected responses, P95 của all attempts và P95 của successful requests theo từng group.
4. Kiểm tra lại điều kiện pass resource theo dữ liệu đo, memory cap, OOM/killed, release/cluster/container uniqueness và mapping performance-resource.
5. Không chỉ tin vào cờ `passed`, `policies` hoặc `eligiblePolicies` do report nguồn cung cấp; evaluator phải phát hiện trường hợp cờ PASS mâu thuẫn với dữ liệu gốc.
6. Bổ sung mutation/adversarial tests tối thiểu: thay latency/P95, số request, success/503, group bị thiếu, duplicate cell, schedule không paired, sai SHA/run ID, sai release ID, resource vượt ngưỡng, OOM nhưng gắn PASS, và cờ PASS bị giả mạo.
7. Chạy test/lint hiện có và CI trên exact final SHA. Giữ lại log/artifact thất bại.

**Không được**
- Thay đổi threshold benchmark, cách tính SLO đã được duyệt hoặc dữ liệu benchmark gốc.
- Chỉnh report đầu vào để làm evaluator xanh.
- Chạy lại 72,000 request nếu artifact gốc đủ; chỉ đề xuất benchmark mới khi chứng minh artifact thiếu/không hợp lệ và có phê duyệt.

**Đầu ra**
- Evaluator/test đã gia cố.
- `TASK_09_S05_R505_EVALUATOR_REVIEW.md`
- Bảng trước/sau: phát hiện được loại dữ liệu sai nào, test nào chứng minh điều đó.
- CI exact SHA và artifact.

**Điều kiện đạt**
- Các mutation test chứng minh evaluator fail-closed.
- Raw evidence đầy đủ và đúng provenance.
- Kết quả tổng hợp vẫn giữ nguyên nếu dữ liệu gốc hợp lệ; nếu thay đổi kết luận thì phải giải thích bằng bằng chứng, không tự đổi tiêu chuẩn.

### WP2 — R5.06 / Operator Acceptance và bằng chứng tài nguyên

**Việc cần làm**
1. Đối chiếu R5.01–R5.05 với report, machine-readable matrix và các file local được liệt kê trong `AGENT_DELIVERY_STATUS.md`.
2. Phân biệt rõ: synthetic vs real HSK1; inventory vs rights; draft vs eligible/published; local/test vs production.
3. Lập lệnh và checklist để Operator bổ sung PG CPU, isolated JVM RSS và PG recovery memory peak.
4. Rà soát runbook cho DB/media restore, Windows junction, package-size và real HSK1 local acceptance.
5. Xác định thao tác nào an toàn cho Agent, thao tác nào cần Operator; không chạm production DB, không publish, không grant rights.
6. Nếu không truy cập được các đường dẫn local (ví dụ `D:\LaoBan-R5-QA` hoặc backup path), ghi BLOCKED_ENVIRONMENT, nêu chính xác file/log/command output còn thiếu. Không tự tạo dữ liệu thay thế.

**Đầu ra**
- `TASK_09_S05_OPERATOR_ACCEPTANCE_MATRIX.md`
- Cập nhật runbook dưới dạng đề xuất; lệnh chạy có safety precheck, cleanup và expected output.
- Danh sách bằng chứng cần Operator cung cấp trong một phiên làm việc gộp.

**Điều kiện đạt**
- Mỗi dòng evidence có status, SHA, artifact/path, expected, actual, owner và next action.
- Các khoảng trống không thể chạy trong môi trường Agent được đánh dấu BLOCKED rõ ràng.

### WP3 — Tám task BE-DESIGN: hoàn thiện hồ sơ ứng viên để review

Thực hiện theo dependency gốc trong `TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md`. Không gộp hoặc đổi ID.

| Thứ tự | Task | Đầu ra tối thiểu |
|---|---|---|
| 1 | 09S.01 — Integration baseline and schema/lock inventory | Pinned migration tree, V10 filename/keys, route/writer/FK/lock inventory, integration SHA và các điểm thiếu; không sửa schema. |
| 2 | 09E.01 — Lexical target identity and primary-sense policy | Quy tắc một primary target, polysemy/contextual readings, coverage và fixture; trường hợp mơ hồ phải explicit blocked. |
| 3 | 09G.01 — Pinyin and reading normalization contract | Lexical/surface reading, tones/ü, NFC, tone-number variants và golden examples được Content Reviewer xem xét. |
| 4 | 09K.01 — Core quiz and rubric policy | Bốn prompt kinds, normalization, distractor/learned-pool, insufficient-options và test corpus; không tự chấm FSRS. |
| 5 | 09M.01 — FSRS library and scheduling policy spike | Candidate library/license/version, reference vectors (Again/relearning/same-day/upgrade), workload 504/10k và assumptions; không commit production setting/mobile code. |
| 6 | 09R.01 — Companion contract, trust and resource design spike | M1 definition delivery vs versioned alternative, exact offline pins, size/closure/staging budget, signature/rollback threat model. |
| 7 | 09S.02 — Freeze candidate core shared definitions contract | JSON Schema/OpenAPI candidate và Java/Python/TS golden vectors; IDs/revisions/semver/CAS/numeric rules; không learner-state endpoints, không thay API v1. |
| 8 | 09R.05 — Offline entitlement and native trust threat spike | Online JWT vs offline grant, device binding/time/reboot/rollback/rooted-device limitations, lease/revocation decision hoặc unresolved; không tuyên bố native proof nếu chưa có device test. |

**Quy tắc review**
- Mỗi task phải có trace tới FR/AC/NAC/BAC/INV/SDD tương ứng.
- Ghi rõ assumptions, alternatives, rejected options, unresolved questions, evidence và reviewer cần thiết.
- Được chuyển từ CANDIDATE sang READY_FOR_REVIEW khi hồ sơ đủ; không được chuyển thành APPROVED/READY_TO_CODE nếu chưa có reviewer/approver hợp lệ.
- Thiếu PO, Tech Lead, Security hoặc Content Reviewer thì ghi BLOCKED_REVIEW; không tự ký thay.
- Task 09R.05 chỉ là threat spike; không code mobile/native trong repo BE09.

**Đầu ra**
- Tám report/task artifact riêng hoặc một report chính có mục riêng và evidence link cho từng ID.
- Golden fixtures có thể chạy lại, không chứa nội dung có rights chưa rõ.

### WP4 — QA09-01 đến QA09-12: disposition và bằng chứng đóng finding

Tạo ma trận cho đủ 12 finding, không thay trạng thái gốc chỉ vì đã có research:

| Finding | Chủ đề cần giải quyết | Bằng chứng/đầu ra Sprint 0.5 |
|---|---|---|
| QA09-01 | Issuer/native trust boundary | Threat model, exact issuer/native boundary, security acceptance còn thiếu |
| QA09-02 | Package/resource acceptance | Actual package/resource evidence và protected device registry gaps |
| QA09-03 | HTTP response regression | Registered response regression và reviewer độc lập |
| QA09-04 | Persisted response generation | Producer/persistence path, evidence thực tế |
| QA09-05 | Response producer | Registered producer và reviewer độc lập |
| QA09-06 | Cross-domain transaction | Catalog + Learning ledger + canonical pins + approval transaction |
| QA09-07 | Membership/writer graph | Membership, writer/FK/trigger graph, scoped duty policy, DB least privilege |
| QA09-08 | Integration baseline | Exact-head combined required CI, local HSK1, independent QA |
| QA09-09 | Search fallback/performance | Live fallback limiter, cold/mixed/outage, per-request max SQL, resources và SLO |
| QA09-10 | Language/content | 407 syllable inventory, 14 Erhua, 21 NFC, collision/sense/options review và media linkage/rights |
| QA09-11 | Recovery | FSRS/event backup format, KDF/key review, DB/media restore, native recovery và NFR015 |
| QA09-12 | Attestation/key custody | Key custody/rotation/issuer/native atomic anchor và independent review |

Mỗi finding cần có: trạng thái hiện tại, severity, gate, evidence ref, gap còn lại, owner/approver, cách xác minh, và điều kiện đóng. Research PASS không đồng nghĩa CLOSED. Không thay các finding sang CLOSED nếu thiếu independent review.

**Đầu ra:** `TASK_09_S05_QA09_DISPOSITION_MATRIX.md` hoặc JSON tương đương, có đủ 12 dòng.

### WP5 — Gate mapping và Definition of Ready proposal

**Việc cần làm**
1. Rà soát D0, D1, G-INTEGRATION và các gate theo tính chất: design-entry, existing-baseline-entry, feature-entry, runtime acceptance, production/release.
2. Đề xuất cách tách bằng chứng thiết kế khỏi bằng chứng runtime/native/device/release để tránh dependency cycle.
3. Lập DoR riêng cho 09E.02, 09K.02, 09M.02, 09F.01 và 09H.01 theo task gốc.
4. Mỗi đề xuất phải chỉ ra: nội dung đang bị chặn, bằng chứng nào có thể thu thập trước khi code, bằng chứng nào chỉ có sau khi build/runtime, ai được quyền duyệt và tác động nếu không duyệt.
5. Đối chiếu toàn bộ dependency gốc và 86 task; không bỏ hard edge hoặc biến conditional scope thành bắt buộc.

**Đầu ra**
- `TASK_09_S05_GATE_PHASE_MAPPING_PROPOSAL.md`
- `TASK_09_S05_DOR_MATRIX.json`

**Ràng buộc quyết định**
- Đây chỉ là PROPOSAL.
- Không sửa trạng thái gate, không sửa Decision Register, không đánh dấu phase authorized.
- Chỉ PO/TL/Security/Independent QA/Content Reviewer đúng thẩm quyền mới có thể phê duyệt phần thuộc vai trò của họ.
- Nếu không được duyệt, giữ nguyên HOLD và nêu blocker.

### WP6 — Báo cáo tổng hợp và bàn giao

**Đầu ra bắt buộc**
- `TASK_09_SPRINT_0_5_FINAL_HANDOFF.md`
- `TASK_09_SPRINT_0_5_EVIDENCE_MATRIX.json`
- Các report WP0–WP5.
- Exact final SHA, danh sách commit/file thay đổi, test command/count, CI link, artifact ID.
- Findings severity, fix/rollback, residual risks.
- Ma trận từng task: PASS / FAIL / BLOCKED_POLICY / BLOCKED_DEPENDENCY / BLOCKED_ENVIRONMENT / BLOCKED_REVIEW / NOT_RUN / READY_FOR_REVIEW.
- Danh sách quyết định cần Tech Lead, Security, Content Reviewer, Independent QA và PO xem xét.

Không yêu cầu tất cả hạng mục phải PASS. Báo cáo trung thực và phân loại blocker chính xác là điều kiện hoàn thành.

## 5. Definition of Done của Sprint 0.5

Sprint 0.5 chỉ được đề xuất `READY_FOR_TECH_LEAD_REVIEW` khi:
1. Có đầy đủ provenance cho các nguồn đã truy xuất được; thiếu nguồn được đánh dấu rõ.
2. Evaluator có kiểm thử fail-closed và mutation tests; CI exact SHA đã chạy.
3. R5.06/operator evidence được đối chiếu; local-only evidence được chuyển thành một danh sách Operator cần cung cấp.
4. Tám BE-DESIGN task có hồ sơ review hoặc blocker cụ thể.
5. Đủ 12 QA09 finding trong disposition matrix.
6. Có gate mapping/DoR proposal nhưng tất cả gate status vẫn giữ nguyên.
7. Handoff có exact SHA, test/CI evidence, risk, rollback và danh sách người cần duyệt.
8. Không có thay đổi ngoài phạm vi, không merge và không deploy.

## 6. Trạng thái sau Sprint 0.5

Kết thúc Sprint 0.5 không tự động mở Sprint 1. Trạng thái sau bàn giao mặc định:
- Gate register: không thay đổi.
- Learning runtime authorization: false.
- Candidate default: OFF.
- Merge/deploy/production: không được phép.
- Sprint 1: BLOCKED cho tới khi các gate và DoR tương ứng được phê duyệt bằng quyết định rõ ràng.

## 7. Tài liệu chuẩn cần đọc

- `docs/sprint/AGENT_DELIVERY_STATUS.md`
- `docs/sprint/AGENT_MASTER_SPRINT_PLAN.md`
- `docs/sprint/AGENT_EXECUTION.md`
- `docs/sprint/TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md`
- `docs/sprint/TASK_09_FINAL_DECISION_REGISTER.json`
- `docs/sprint/TASK_09_PO_SCOPE_APPROVAL_ADDENDUM.md`
- `docs/sprint/TASK_09_D1_FINAL_API_SDD_DESIGN_ACCEPTANCE.md`
- `docs/sprint/TASK_09_FINAL_CONSOLIDATED_ACCEPTANCE_DESIGN_FREEZE.md`
- `docs/sprint/TASK_09_R505_07_CONSOLIDATED_VERDICT.md`
- `docs/sprint/TASK_09_R5_06_FINAL_ACCEPTANCE_REPORT.md`
- `docs/sprint/TASK_09_S0_GATE_DOR_AND_OPERATOR_RUNBOOK.md`
- `docs/sprint/TASK_09_S0_BLOCKER_AND_DOR_REGISTER.json`

**Final instruction:** Làm toàn bộ phần có thể làm an toàn trong một batch, tự kiểm thử, gom blocker và bàn giao một lần. Không hỏi PO từng lỗi nhỏ. Chỉ yêu cầu quyết định khi thực sự cần thẩm quyền PO hoặc khi có nguy cơ vượt phạm vi. Tuyệt đối không tự mở gate.
