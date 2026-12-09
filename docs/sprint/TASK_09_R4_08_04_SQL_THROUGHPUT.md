# R4.08.04 — SQL fallback plan analysis and scoped work memory remediation

## Exact-head baseline (d33f7ddc7b7ba80f8771cd5fd28c850ae58f1eba)

Sustained run 48063511576: all 4 evidence jobs SUCCESS; all four REFERENCES_NOT_MET. 9600 HTTP attempts, protected 480/480 successes per cell, no pool timeouts, verified recovery. Project 48063511735 admin/mobile SUCCESS, backend and pipeline formatting FAIL (Java exact diff, Python test_verify_resource.py and verify_resource.py). Repeated capacity run 48063511521 nine workloads + evaluator SUCCESS; selection null, FURTHER_REMEDIATION_REQUIRED. Prior FULL on PR20 still running when inspected; leave intact.

| Fault/wait | cold 200/1920 | cold 503 | cold 200/s | ranking calls | ranking mean ms | ranking total ms | aggregate SELECT ms | temp written blocks |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| missing/0 | 240 | 1680 | 2.00 | 240 | 218.19 | 52365.82 | 54073.42 | 111555 |
| missing/500 | 795 | 1125 | 6.62 | 795 | 172.93 | 137477.30 | 139152.43 | 372245 |
| transport/500 | 1107 | 813 | 9.22 | 1107 | 117.05 | 129573.01 | 130444.33 | 512916 |
| slow/500 | 747 | 1173 | 5.96 | 747 | 188.92 | 141125.57 | 142854.34 | 351516 |

Jobs 147467663501, 147467663143, 147467663635, 147467663725 respectively. Ranking queryid 6941009072029562630 accounts for 96.84–99.33% of cumulative SELECT execution time (not wall time/CPU). Scoped EXPLAIN first page 104.87–158.74ms, deep 158.28–221.61ms; 49,999 actual Bitmap Heap Scan rows vs 136–149 estimated; GIN index actual 49,999 vs 544–591 estimated; 6400 shared hits, 0 read blocks, 372 temp reads/373 temp writes each captured plan. GIN is not missing; broad common prefix is unselective. Summary cannot identify a specific spilling node without detailed plan. CPU throttle counts and pool mean pending are low in some cells but not zero; ranking dominates measured SELECT duration, not proof all HTTP latency is SQL.

## Remediation candidate

Introduce opt-in search.sql.scoped-work-mem-mib (SEARCH_SQL_SCOPED_WORK_MEM_MIB, default 0 = no override). Only allow 8 or 16 MiB, require early admission enabled and 1–4 cold permits. Apply SET LOCAL work_mem after live authorization/projection/cache checks, only on an early-reserved managed scoped cache miss in a read-only repeatable-read transaction. No user-controlled SQL, global/session configuration, new migration, cache semantics, rank or pagination changes. Permit bounds tuned concurrent requests per instance, not total DB memory. PostgreSQL work_mem is per sort/hash operation, can multiply by plan nodes, workers and connections, and is not a hard cap. Actual cgroup limits and memory peaks remain required. One extra non-SELECT JDBC execution per tuned query is explicitly counted; no SELECT reference relaxation. Unadmitted, warm-cache, legacy, topic and non-transaction paths retain previous behavior. Transaction completion restores work_mem before connection reuse.

Test harness: observe actual applied metric within workload; baseline SHOW work_mem across all five pooled connections before measurement and after completion; explicit plan EXPLAIN ANALYZE BUFFERS SETTINGS under configured memory; actual HTTP result parity, per-request execution/SELECT counts, resource/SQL hot spots and recovery retained. New six-cell experiment: missing index and slow reader, each default/8/16 MiB, 120 paced waves, pool 5, two cold permits, wait 500ms, identical Standard caps and 50K data, total 14,400 planned requests. Distinct runners, not same-runner paired comparison. Existing 4-cell sustained and 9-repeat capacity workflows retain default memory. No optimized configuration approved yet.

Evaluation: compare ranking mean execution time, temp blocks per ranking call and plan settings, protected P95, successful cold throughput, 503 fraction, cgroup peak and throttling. Require observed memory application, reset and correctness before candidate selection. All original references (10% cold 503; warm 200ms; detail 150ms; memory <=80%; SELECT references) unchanged. Do not infer memory tuning fixes selectivity misestimation; next experiment may target planner estimates or ranking shape based on raw plan. No production default change, merge or deployment. Independent QA, actual corpus, final exact-head FULL/offline/mixed/resource and operational gates remain HOLD.
