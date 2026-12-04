# Task 08.07 — reproducible local benchmark

No actual latency numbers are claimed by this commit. Use a **synthetic authorized** fixture; real HSK1 must not be published merely to benchmark it. Record hardware, PostgreSQL version and pool size, revision SHA, data counts, cold/warm conditions. Repeat with 504, 10k and 50k vocabulary sizes; fixture generation and database query-count profiling still required.

```powershell
python scripts/benchmark_catalog.py --level-id <level-uuid> --release-id <release-uuid> --word-id <word-uuid> --character-id <char-uuid> --keyword xue --dataset-label synthetic-504 --environment "CPU/RAM; PG17; pool=5" --output .local-reports/catalog-504.json
```

Defaults: 1/20 clients, 30s warm-up, 120s steady per scenario. Output p50/p95/p99 for successful responses, HTTP status/error rate, count and mean response size. Not a load generator for production. Preflight refuses wrong active release or empty fixture queries. Run only on a quiescent local benchmark database; don't publish/rollback during run. No secrets. Keep results local.

Expected SQL statements (static code count, not instrumented measurements): browse 2 + optional scope check; search 1–2 candidate queries + optional scope check; word detail 6 + scope check; character detail 2 + scope check; reverse 4 + scope check; media content 2 authorization queries + file IO. No per-result database lookup. Browse/reverse now paginate in PostgreSQL. Ranked search still loads filtered candidates (up to 100k per type); before large dictionary deployment, benchmark and implement indexed normalized projection if needed. Task07 verifier HTTP batching and session reuse are still outstanding technical debt; do not alter integrity checks or old checkpoints. NFR gate remains open until measured.
