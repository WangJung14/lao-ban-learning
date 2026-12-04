# R07.06 — Connection Pool & Benchmark Tuning

## Baseline
R07.05 HEAD bd92d285e0c903413a8fdec29738e21d53c57c16. 50K admin repository baseline-shape page sizes 1/20/100: median 7.196/48.276/227.623ms, one SQL per page; mixed history 3.562/27.003/27.064ms. These are five warmed samples per configuration, not load-test P95. Original local 100-page result 1261.27ms is from different hardware/conditions. Catalog 50K job recorded history evidence before cancellation from new branch push; not a complete job pass. Project CI still requires completion, including two corrected R07.04 fault fixtures and R07.05 history oracle.

## Scope
Benchmark only: isolated PostgreSQL Testcontainers, prod profile/loopback HTTP, 50K synthetic words, 20 closed-loop readers, five scenarios: selective, broad, single-letter, deep search and word detail. A separate CI job runs fixed-size Hikari pools 5,10,15,20 sequentially on the same runner, each in a fresh JVM/container. Use 2s warmup, 5s measurement per scenario for screening; order is fixed, not randomized. Independent JVMs and warmups limit carryover but scheduling/thermal differences remain. Default 18-scenario-per-dataset benchmark retains 5 connections and 1/20 users. Explicit benchmark overrides apply only in test context. Production maximum pool size remains DB_POOL_SIZE (default 5); no service configuration, timeout, migration or API changes.

## Instrumentation
- Use existing Micrometer Hikari acquisition/usage timers and connection timeout counter, difference of count and total time before/after each scenario. Report mean acquisition/usage time, acquisitions and timeout count; not acquisition percentiles.
- Sample Hikari active/idle/pending/total every 50ms; report mean, sampled maxima, fraction of samples with pending threads. Sampling can miss short spikes. Wait for full fixed pool before benchmark and require idle/pending zero over multiple observations after warmup and after load; post-load drain reported separately (not included in measured request throughput).
- Preserve successful-response latency P50/P95/P99, throughput and error rate. Also record attempted-request P95, classify client IOException/HTTP timeout by exception type, never store sensitive response content. SQL counts/execution time via pg_stat_statements after drain; excludes diagnostic queries. Summed SQL execution duration is not CPU time.
- Optional cgroup CPU/memory measurements via isolated DB container, v2 with v1 fallback; null if unsupported. CPU is whole container delta including drain and diagnostic overhead, memory is snapshots not peak. JVM CPU/heap measurements retained. No production endpoint exposure or new dependency.
- Dedicated sweep output catalog-50000-pool-{5,10,15,20}.json and pool-comparison.json. CI records all 20 scenario measurements and only identifies screening candidates that meet existing latency/error targets, zero pool timeouts, at least 100 attempts per scenario. No candidate is a valid measurement outcome. A short screening cannot certify NFR or set production defaults.

## Decision rule
Choose smallest pool that meets the full latency/error/throughput targets under representative workload, verify CPU/memory/connection headroom, compare acquisition pressure versus SQL execution cost. More connections can increase contention. If broad search fails even with low acquisition wait, profile SQL rather than increasing connections. Budget pool per instance after reserving DB admin/migration/other service connections and accounting for provider/proxy limits. Final deployment requires actual database limits and load profile; no unmeasured production configuration changes.

## Local reproduction (only when needed)
From backend with Docker, same machine and no competing work. Preserve outputs; compare repeated runs with reversed order to reduce bias. Screening:
```powershell
foreach ($pool in @(5,10,15,20)) {
    mvn -B "-Dtest=CatalogPerformanceBenchmark" "-Dr07.words=50000" "-Dr07.poolSweep=true" "-Dr07.poolSize=$pool" "-Dr07.warm=2" "-Dr07.seconds=5" test
    if ($LASTEXITCODE -ne 0) { throw "Pool sweep failed: $pool" }
}
```
Use 30/120s for acceptance runs with chosen candidate, all three dataset sizes and full scenario matrix (omit poolSweep). Record exact git HEAD and hardware/DB settings. Synthetic data has no media objects or full publication validation. R07.07 and R08 remain required. PR #14 stays draft.
