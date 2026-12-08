# R4.08.02 — Outage capacity evaluation and candidate selection

## Observed evidence (2026-12-08)

PR21 exact SHA 1ae2480c796ef06976690d3e97f658deea0c980f. Capacity run 48059964290: 6/6 jobs success; Project 48059964453: pipeline/admin/mobile success, backend formatting failure. Apply the exact pinned formatter diff to CatalogPerformanceBenchmark.java; recheck CI, not a waiver. PR20 FULL remains in progress at inspection.

Standard 50K, pool 5, 30 waves, 480 cold / 60 warm / 60 detail per cell:

| permits/wait ms | cold 200/480 | cold 503 | cold success P95 ms | warm P95 ms | detail P95 ms | elapsed s | cold 200/s |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2/0 | 60 | 420 | 426.27 | 222.19 | 358.72 | 8.86 | 6.78 |
| 3/0 | 92 | 388 | 375.95 | 182.78 | 257.73 | 7.65 | 12.02 |
| 4/0 | 124 | 356 | 763.02 | 548.87 | 457.72 | 17.95 | 6.91 |
| 2/250 | 119 | 361 | 580.18 | 265.40 | 304.62 | 13.51 | 8.81 |
| 3/250 | 185 | 295 | 465.51 | 184.24 | 144.86 | 12.55 | 14.74 |
| 2/500 | 270 | 210 | 653.58 | 130.54 | 160.41 | 19.04 | 14.18 |

Source jobs respectively 147455345656, 147455345585, 147455345718, 147455345521, 147455345600, 147455345823; R4_MIXED and R4_RESOURCE JSON from exact-head logs. All protected requests 120/120 per cell, zero connection timeouts, no OOM, SQL max 7 (cold success 5, cold rejection 1, warm 4, detail 7), zero SQL reference exceedance; DB peaks 69.3–70.3%, ES 74.7–75.3%. All six REFERENCES_NOT_MET. Throughput is successful cold requests divided by mixed burst elapsed time, not steady-state capacity.

## Candidate decision

Shortlist 3 permits / 250 ms (only cell meeting both protected P95 goals; 61.46% cold 503, 14.74 cold 200/s) and 2 permits / 500 ms (43.75% cold 503, 14.18 cold 200/s, detail misses 150 ms by 10.41 ms). The first is provisional balanced candidate, second is availability-oriented comparator; neither approved. Compared with 2/0, 2/500 halves rejection count but increases success P95 and elapsed time. 4/0 is not preferred (pool acquisition 58.999 ms mean, protected P95 misses); do not raise pool or permits blindly.

Repeat baseline and both candidates three times on independent CI runners (nine cells). Aggregate requires exact SHA, all nine successful evidence records, correct policy, protected 200s, zero timeouts and SQL references. Candidate must meet protected latency and memory references in every repeat; among those rank by lowest worst cold 503, then median rejection and median successful cold P95. If none qualify, no candidate. Cold 503 <=10% in every repeat is required for repeatable reference verdict; never turn a diagnostic pass into production approval. No newly approved cold success latency threshold. Independent runners are not paired same-runner validation; subsequent repeat/soak/slow-ES and actual HSK1/rights/independent QA required. No default config changes, merge, or deployment.

R4.08.02 reuses PR21 branch because old six-cell workflow completed; PR20 FULL remains untouched. Final consolidated exact-head Project/FULL/offline/mixed/resource plus capacity evidence must be rerun after candidate selection. Historical consolidated checker currently does not ingest the new capacity selection artifact; do not use its automatedEvidenceComplete alone as approval.
