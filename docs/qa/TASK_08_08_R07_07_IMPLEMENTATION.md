# R07.07 — Performance Regression & Final Benchmark

## Actual baseline and current verdict

R07.06 HEAD 689419342343fe389ab52c35f40d44ccf08841e0; Project CI 47426433237 passed 4/4, 187 backend tests, 186 passed, one Windows-only skip, zero failures/errors. Performance run 47426433203: all three Catalog jobs and verifier passed execution; pool sweep cancelled by subsequent source update after pool 5 and 10 finished. Do not claim all four pool sizes measured.

Measured warm screening (2s/5s), 20 readers, pool 5, separate GitHub runners:

| Scenario | 504 P95 ms | 10K P95 ms | 50K P95 ms |
|---|---:|---:|---:|
| Selective | 63.78 | 61.69 | 153.77 |
| Broad | 73.40 | 470.84 | 2830.70 |
| Single letter | 108.97 | 556.58 | 3734.74 |
| Missing | 33.54 | 33.75 | 56.96 |
| Deep page | 65.51 | 399.46 | 3059.22 |
| Word detail | 45.59 | 43.30 | 83.17 |
| Character detail | 26.12 | 23.46 | 35.36 |

15/21 latency-targeted scenarios meet P95; 6 fail (broad, single letter, deep at 10K and 50K). These are screening figures, not a final NFR pass. 50K heavy scenarios have fewer than 100 attempts, making tail estimates weak. All 20-reader scenarios measured in those logs had zero errors. 50K build 45704 ms, 220000 keys/440 INSERT statements; not real publication latency.

Same-runner partial pool comparison, 50K, 20 readers, job 145368227968:

| Scenario | Pool 5 P95 ms | Pool 10 P95 ms | Pool 5 mean acquire ms | Pool 10 mean acquire ms |
|---|---:|---:|---:|---:|
| Selective | 142.08 | 113.33 | 56.60 | 29.15 |
| Broad | 1643.93 | 1832.52 | 992.40 | 684.59 |
| Single letter | 2319.74 | 2413.29 | 1376.64 | 901.66 |
| Deep | 1843.35 | 1834.46 | 1081.13 | 700.97 |
| Word detail | 70.30 | 65.26 | 30.76 | 18.17 |

Broad throughput 13.16 vs 12.68 successes/sec; single letter 9.01 vs 9.25. Pool 10 reduced wait but increased hold time (broad 374.22 -> 765.77 ms; single letter 541.06 -> 1048.21 ms). Do not infer pool 15/20 results. No selected production pool, retain default DB_POOL_SIZE=5. Broad/deep/single-letter SQL work remains a bottleneck. R07.07 verdict HOLD; not close QA08-001. No full-duration run until screening identifies a defensible candidate, or QA explicitly requests a diagnostic full run.

## Final gate implementation

scripts/evaluate_task08_performance.py reads the downloaded workflow artifact directories, verifies source SHA, dataset shape, exact 54 catalog and 20 sweep scenarios (no duplicates/missing), pool, mode and durations, actual status counts, latency ordering, throughput, error rate, SQL mean counts, pool metrics, GIN pending list, build/insert counts, five ranked query plans, history query budget, and verifier comparison with baseline 9aa5948 and both fault injections. Recomputes criteria from measured values, never trusts precomputed flags. Minimum 100 successful requests per scenario is a conservative screening/evidence sufficiency rule (not original NFR). Error rate <1%, zero connection timeouts, warm 20-client p95 search <=200ms, word/character detail <=150ms, mean SQL budgets 5/8/5. Browse/reverse have no invented latency targets. Does not assert per-request max SQL budget from aggregate mean. No fabricated throughput SLA. Synthetic unit-test fixture numbers are only for testing the validator, never evidence.

SCREENING always returns warm verdict HOLD even when every measured target passes; invalid/missing evidence fails the gate. FULL returns nonzero for failed criteria or no eligible matching pool; successful full warm verdict does not authorize merge. Every result records mergeVerdict HOLD and remaining evidence. Actual report written to final-performance-verdict artifact, including each failed scenario and its reasons. Workflow checks out exact PR head SHA, sets R07_SOURCE_SHA from git rev-parse HEAD; independent job downloads artifacts from same run and validates SHA. Concurrency group per SHA prevents new revision cancelling evidence from an older revision; avoid excessive concurrent runs. Workflow dispatch accepts explicit pool 5/10/15/20 and mode, if workflow is available on default branch; do not merge just to enable dispatch.

## Local reproduction and acceptance

Keep synthetic databases isolated, no HSK1 rights changes. Run full only after identifying candidate. Example from backend with Docker, chosen pool substituted after review:
```powershell
$env:R07_SOURCE_SHA = (git rev-parse HEAD).Trim()
$pool = 5 # illustrative only, not an approved new pool
foreach ($size in @(504,10000,50000)) {
    mvn -B "-Dtest=CatalogPerformanceBenchmark" "-Dr07.words=$size" "-Dr07.poolSize=$pool" "-Dr07.warm=30" "-Dr07.seconds=120" test
    if ($LASTEXITCODE -ne 0) { throw "Full measurement failed: $size" }
}
```
Record machine, commit, PostgreSQL settings and resource headroom. Do not run other heavy processes. To use the gate locally, mirror the artifact paths catalog-{size}-evidence/r07/catalog-{size}[-pool-N].json, pool-sweep-evidence/r07/catalog-50000-pool-N.json, verifier-before-after-evidence/comparison.json from matching SHA. Run python scripts/evaluate_task08_performance.py --root <artifact-root> --sha <exact-head> --mode FULL --pool <pool> --output <report-path> from repository root. No full-duration measurements performed by this change.

## Remaining acceptance evidence
T0826 warm full 54 cases, controlled baseline/after hardware, cold cache, media metadata performance <=150ms and <=3 SQL, per-request SQL budget evidence, representative deployment resource/connection budget and full publication latency. T0827 live before/after on restored QA copy, synthetic transport already measured with equal integrity verdict and reduced requests. T0830 real local data preservation 504 default audio (461/43), 300 characters, 828 links, V28 or final schema, no rights clearance merely for test. Independent QA exact final head and GO verdict. If screening still fails, investigate SQL candidate aggregation and broad-result exact-count/sort costs rather than relaxing NFR or increasing pool blindly. PR #14 remains draft.
