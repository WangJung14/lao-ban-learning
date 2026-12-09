# R505-05 — Fault Injection & Recovery

2026-12-09. Implementation candidate; gate and execution pending. No runtime, production defaults, real HSK1 DB, media rights or original R4 harness changes.

## Predecessor and exact lineage

Healthy source 6d8202acbd3448adc904bb196f04b00f89d71f9b, workflow run 48243475828. Initial checkpoint: Java 6/6 and Python 6/6 passed; formatting passed; both healthy and missing smoke pairs passed with 100 attempts per arm. Healthy full matrix was still executing. Earlier transient remote failure is retained, root cause unknown. Do not infer Healthy full PASS from smoke.

A dedicated workflow on the existing R505 branch verifies the new commit is descended from the healthy source and that all differences are limited to the R505-05 workflow, evaluator/tests and this document. It reads the pinned workflow status and exact-head artifact, requiring a complete Healthy PASS for at least one policy. If the predecessor is still running, the CI prerequisite job checks status for a bounded period; no duplicate Healthy benchmark. No fault matrix if prerequisite or evaluator tests fail. Neither a green workflow nor a successful smoke automatically implies performance PASS.

## Matrix

4 scenarios (missing index, transport outage, slow 2500ms proxy, recovered healthy after rebuild) x 2 client counts x 3 rounds x 2 policies = 48 measured cells, 57,600 planned requests, excluding setup/recovery probes. Same existing R505 synthetic fixture, identical paired schedules and runner limits, independent fresh JVM/PG/ES per arm. 240/120 seconds minimum for 5/10 client cells. Missing-index removal affects only the generated disposable index; transport/slow are loopback proxy modes. Recovery measurement is after observed recovery, not during transition.

During faults verify exact result parity on every HTTP 200; accept only controlled RELEASE_UNAVAILABLE 503 on cold-intent requests, <=10% per cold group AND aggregate, 0% protected warm/detail; no other error. Recovery uses healthy thresholds and 0% 503 for all groups. P95 on all attempts and successful attempts independently, <=1000ms cold in fault, <=500ms cold recovered, <=200ms warm, <=150ms detail; >=100 samples each group each cell. No connection timeouts. Missing index proof requires definitive missing_index, not_ready fallback and new READY generation; transport/slow require remote failure and no missing index; all fault arms prove real ES routing resumed. Probe <=45s is the existing harness guard, not an approved production recovery SLA. Recovery cell must route every search through ES. No retries to erase failed samples.

## Evidence

Independent evaluator recomputes raw groups, validates exact SHA, 1200 samples per cell, unique wave/slot, group proportions, elapsed, paired schedules, fresh release and ES cluster UUID, route proof, recovery probe and Maven status. Only a policy passing all healthy and fault cells is eligible; resource review and human QA remain separate. Missing/failed prerequisites or artifacts HOLD. The evaluator depends on Java harness correctness classification (503 problem code and search oracle), not on actual raw response bodies. Cold-intent uniqueness is not verified cache-miss semantics. Full real HSK1 and merge remain HOLD. Keep predecessor and new artifacts.
