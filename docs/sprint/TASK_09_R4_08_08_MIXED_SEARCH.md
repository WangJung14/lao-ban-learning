# R4.08.08 — Mixed search, cache pollution and single-flight regression

## Prior exact-head evaluation

PR22 14b7e3e96a858e5c4cc210c622bdea57ae5c351b. Window retest 48073044228 4/4 SUCCESS; single-flight run 48073044102 4/4 SUCCESS. Project 48073044073 admin/mobile/pipeline success, backend formatter failure only (job 147500754703: final boundary assertion indent). Apply actual diff. No prior full Maven verify on that SHA; new CI required.

| Run/fault | Window | Flight | Cold 200/1920 | 503 | Ranking calls | Cold success/s | Warm/detail P95 ms | Diagnostic |
|---|---|---|---:|---:|---:|---:|---|---|
| Window/missing | off | off | 1096 | 824 | 1096 | 9.13 | 39.91/73.07 | not met |
| Window/missing | on | off | 1864 | 56 | 693 | 15.53 | 39.86/109.71 | met |
| Window/slow | off | off | 986 | 934 | 986 | 7.88 | 44.64/86.26 | not met |
| Window/slow | on | off | 1598 | 322 | 690 | 12.79 | 55.71/122.77 | not met |
| Flight/missing | on | off | 1702 | 218 | 694 | 14.18 | 67.35/117.53 | not met |
| Flight/missing | on | on | 1920 | 0 | 385 | 16.00 | 41.39/139.99 | met |
| Flight/slow | on | off | 1716 | 204 | 673 | 13.75 | 66.14/108.17 | not met |
| Flight/slow | on | on | 1920 | 0 | 384 | 15.43 | 45.91/85.70 | met |

All 8 evidence valid, 36 boundary checks each matrix, 19,200 measured HTTP attempts total, 0 pool timeouts, recovery verified, no OOM. Single-flight ON followers 1296 per cell (1295/1296 released, one timeout missing; all released slow); no interruptions/bypasses. DB peaks ~69.8%, ES ~74–75.4%. Ranking/cold-success ~0.20, compared with baseline 1.0. Independent runners, single common term and adjacent pages, not proof of arbitrary query throughput. Diagnostic references are not production approval. Candidate unchanged.

## New workload

Reuse PR22 branch (previous runs completed). Six cells missing/slow x baseline (window/flight off), window only, window+flight. Standard 50K synthetic sealed release, pool 5, 2 cold permits, 500 ms bounded admission wait, default work_mem and guard/stats off; 120 paced closed-loop waves with 20 clients each. Per cell 1920 search attempts plus 240 warm common page zero and 240 detail. Mixed search per 16 attempts: 6 adjacent common pages (720), 4 deterministic scattered common pages (480), 3 narrower synthetic terms (360), 2 distinct absent terms (240), 1 alternating Han/pinyin-like term (120). Scattered page sequence deterministic modular arithmetic, not probabilistic user traffic. Requests termed cold are non-protected, not necessarily cache misses. 14,400 measured HTTP attempts; separate diagnostic requests not included. Keep per-request status, keyword/segment, SQL counts and elapsed; segment P95, success/503 and independent accounting. Common uses original independent fixture oracle; every other successful search uses same-database legacy scoped SQL full JSON comparison; detail compares known payload. Require parity for all successful search requests, including warm. No workload retries; do not protect hot page artificially from eviction. No selection solely on aggregate cold 503.

## Pollution and rights
Add fixed-tag eviction/oversize counters to existing bounded cache; no cache size or policy changes. Workload must exercise eviction. After boundary checks before recovery, read selective needleunique, then 80 distinct empty-result keys and verify at least 17 evictions; replay original payload identical and exactly one additional ranking call. This tests LRU pressure including negative cache entries, not real byte-size heap cap. After recovery and plan diagnostics, force reader transport failure, warm scoped request and prove one cache hit, append real RESTRICTED decision for matching digest; verify zero visible releases and four concurrent requests started after commit (two explicit 404, two global 200 with zero total/items). Disposable fixture only; no production rights changes. Restore fault proxy healthy; restricted fixture destroyed with container. This covers post-commit visibility, not in-flight revocation linearizability, multi-release visibility transitions or multi-instance behavior. No production runtime change other than low-cardinality metrics, no default change, migrations or policy promotion.

## Gates
Retest Project, original window and single-flight, new mixed six-cell workflow on exact head. Evidence verifier requires all segments and raw status counts, every successful search parity, workload evictions, replay and restricted release checks, existing exact SHA, recovery, SQL count, no pool timeout/OOM, protected status and diagnostic references (503 <=10%, warm <=200ms, detail <=150ms, DB/ES <=80%). New verifier negative fixture covers raw mismatch, pollution reload and rights. Pending actual CI; no claim of performance or security acceptance until executed. Independent runner comparisons not same-runner paired; random mixed workload synthetic and short. Remaining real HSK1, full exact-head regression, independent QA, multi-release/revocation races, operational capacity, retention and final approval HOLD.
