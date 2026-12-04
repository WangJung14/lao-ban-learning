# Task 08.08-R07 — Performance Benchmark & Verifier Measurement

## Scope and evidence

QA08-001 / T0826 and verifier portion of QA08-004 / T0827. Do not close either finding solely on screening or synthetic transport results. T0830 (real HSK1 copy upgrade) remains R08. No production data or permissions changed.

### Catalog benchmark

Opt-in `CatalogPerformanceBenchmark` starts a fresh PostgreSQL 17 Testcontainer and actual Spring Boot HTTP server bound to loopback. One dataset per JVM/database (504/300/828, 10000/1000/19000, 50000/5000/95000 words/characters/links). It seeds a synthetic read-model release with a matching seal, rights and the actual V2 search projection builder. Direct fixture SQL deliberately bypasses full application publication validation; there are no media objects. It is not a publication or media performance benchmark. No real HSK1 is imported or distributed.

Nine scenarios: selective, broad, single-letter, absent and deep-page ranked search, vocabulary browse, word detail, character detail, reverse. 1/20 concurrent readers, independent closed-loop HTTP load per scenario. Measure actual elapsed time, request count, statuses, p50/p95/p99 of successful responses, success/attempt throughput, errors, payload size, SELECT/WITH counts using pg_stat_statements, JVM CPU time and heap snapshots, DB/index sizes, and projection construction time. The query count is an aggregate per attempt, not a maximum per HTTP request; no transaction-control statements counted. R03 additionally measures the repository-level history page at sizes 1/20/100. History fixture contains 99 unsealed retired releases and one sealed active release; this supplements, not replaces, R03 regression test with sealed rights and draft. EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) executes the actual ranked SQL and captured bind parameters, not a reconstructed simplified query. No forced scan/index configuration.

Workflow `.github/workflows/task08-performance.yml` runs a 2s/5s screening matrix on PR changes. Its artifacts and R07_RESULT logs are measured screening evidence, not full-duration NFR evidence. Full mode uses 30s warm-up + 120s steady for each scenario. The workflow has manual dispatch full mode (availability depends on workflow being registered on the default branch). The explicit local Maven command below works before merge. A clean regular CI remains required independently. On PR updates older benchmark jobs may be cancelled by concurrency policy.

Run from backend, with Docker available (each dataset creates and disposes its own PostgreSQL instance):
```powershell
foreach ($size in @(504, 10000, 50000)) {
    mvn -B "-Dtest=CatalogPerformanceBenchmark" "-Dr07.words=$size" "-Dr07.warm=30" "-Dr07.seconds=120" test
    if ($LASTEXITCODE -ne 0) { throw "Benchmark execution failed for $size" }
}
```
Do not use clean between datasets if preserving all reports. Reports: backend/target/r07/catalog-*.json. Capture hardware model/RAM, git HEAD, concurrent workloads and JVM settings with results. Warm targets at 20 clients: ranked search p95 <=200ms, details <=150ms, unexpected errors <1%; compare query count to budgets. Failures must be reported as such rather than hidden or treated as PASS because Maven completed. No cold-cache, DB process CPU, peak heap or authenticated media performance claim; those require separate runs. A successful smoke run does not prove all NFRs.

### Verifier measured comparison (synthetic transport)

GitHub run 47396835641, job 145264683446, commit a9789b8e118b517babd9219e7f302bc2734ff236. Baseline exact tree 9aa59488d723a5b4ea44092354fe588de4fd8b43. Both actual verifier implementations run against the same 504-word/300-character/828-link fixture and actual client/hash code via HTTPX MockTransport. Input preparation, context parsing and source mapping reconciliation are substituted with prevalidated fixture values; no network or server latency measured. All preview bytes are processed by the real streaming hash code, including deliberately changed audio bytes. Actual clean-fixture requests 10563 -> 7656 (-2907, -27.52%). Elapsed seconds 1.326394 -> 0.946210 in this run only. Lookup 900 -> 9, word 2520 -> 1512, asset metadata 3420 -> 2412, preview unchanged 804 -> 804. Both accepted clean scope (300/504/828), rejected revision drift (299/382/585), rejected hash mismatch (300/503/827). Drift requests 8731 -> 6313; hash mismatch 10555 -> 7650. Raw JSON artifacts retained by Actions for 14 days. See run logs for exact values.

Run `benchmark_verifier.py` separately with --source-root for each checked-out version and each --fault. Workflow compares acceptance verdict, verified counts and reduced clean request count. This measures only the verification stage under synthetic transport. Live full verifier elapsed/request evidence still requires the same quiescent restored QA draft, media and original task06 report, separate output folders, and the actual baseline code. No secret or real HSK1 report is committed. See the performance runbook and R08 plan.

## R06 carryover

Previous R06 CI had 184 tests / 182 pass / 1 fail / 1 skip; the failing sealed-rights regression omitted required nullable expectedDraftVersion. Commit 4032564 supplies it explicitly. Schema suite 2/2 passed, security 4/5 before fix. Confirm final CI; do not close on source alone.
