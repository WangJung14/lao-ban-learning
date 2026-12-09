# R07.03 — GIN Index Optimization & Query Execution Plan

## Baseline

R07.02 badc13b5a9eaa52083ca208e58229f942317d63f: Project CI 47421329758 green 4/4, 184 tests, 183 passed, one Windows-only skip. 504 and 10000 screening jobs succeeded. 50000 job 145350491841 cancelled by branch update after search scenarios; rightsScanLoops=1 for all five plans, P95 1432.364/3037.826/3675.419/83.941/3024.483 ms for selective/broad/single-letter/missing/deep, respectively, no request errors in those measured scenarios. SQL execution 148.355/429.777/462.831/179.038/463.431 ms. Pending list not recorded in prior reports: cause is a hypothesis, not established.

## Decisions

- V28 is additive, retains V26 stored generated grams, search keys, marker, seals and indexes. Serialize index policy change with projection writes using SHARE ROW EXCLUSIVE lock, drain pending list using pg_catalog.gin_clean_pending_list, then fastupdate=off on dictionary_search_grams_idx. Ordinary SELECT remains compatible with the explicit lock; schedule migration during maintenance and measure lock/cleanup duration on a restored copy. Flyway role must own the index or be superuser; no runtime role elevation, no production pgstattuple dependency.
- Read-heavy immutable projection with publication batches motivates testing fastupdate off. It may increase write/build time: record this tradeoff and do not assume production publication meets its timeout. R07.04 addresses build path. No VACUUM inside transaction, no database-global parameter changes, no forced enable_seqscan or work_mem.
- New SQL function dictionary_search_query_grams uses all distinct longest grams (length min(3, character_length)) of each nonempty normalized needle. The stored key function is unchanged. Literal occurrence implies every longest gram occurs, so this is a safe necessary condition. It can yield false positives; strpos and tone starts_with still required. Explicit release predicate on keys is redundant with eligible_releases but gives optimizer direct scope constraint. No ranking or eligibility changes. Existing GIN and B-tree scope index remain; evaluate new indexes only from measured evidence.
- PostgreSQL 17 references: https://www.postgresql.org/docs/17/gin.html ; https://www.postgresql.org/docs/17/sql-createindex.html ; https://www.postgresql.org/docs/17/functions-admin.html ; https://www.postgresql.org/docs/17/pgstattuple.html .

## Upgrade and regression

Integration fixture migrates to V25, seeds two managed releases, migrates V26, prevents autovacuum on isolated search key table, backfills V27, verifies nonempty pending list, records canonical MD5 of full search keys (including stored grams), projection markers and seals, applies V28, asserts identical fingerprint, zero pending tuples and fastupdate off. Query grams regression includes 1/2/3+ characters, repeated grams, CJK/supplementary Unicode, combining marks, wildcard punctuation, empty string and false positive (abcXbcd vs abcd). Existing independent Java ranking oracle, topic/level/release scope, exact total, revocation and rights plan loops remain. Latest migration assertions updated to 28; earlier target versions remain unchanged.

## Measurement

Benchmark test-only pgstattuple reports pending pages/tuples and index bytes after build, after ANALYZE, before/after HTTP load. Default fastupdate off asserts zero pending tuples. Plan summaries include exact GIN/B-tree/heap scan node type, index name, rows/loops, estimates, buffer hits, filters/rechecks, lossy blocks. Keep all actual EXPLAIN ANALYZE output. Do not force GIN usage for common terms; planner may legitimately select sequential scan. Full NFR remains unchanged.

Optional isolated diagnostic: run identical dataset with -Dr07.ginFastUpdate=true and with default false; compare output catalog-50000-fastupdate-on.json and catalog-50000.json. Both use V28 query-only grams and identical fixture logic; option changes only index policy before seeding, never real DB. Same machine/profile, record pending list and projectionBuildMs; repeated runs recommended. This isolates index policy approximately (separate DB instances, no guaranteed identical scheduler/cache); old policy may have empty pending list due autovacuum. Do not compare a forced dirty index to a normal clean production workload as if equivalent.

```powershell
mvn -B "-Dtest=CatalogPerformanceBenchmark" "-Dr07.words=50000" "-Dr07.warm=2" "-Dr07.seconds=5" "-Dr07.ginFastUpdate=true" test
mvn -B "-Dtest=CatalogPerformanceBenchmark" "-Dr07.words=50000" "-Dr07.warm=2" "-Dr07.seconds=5" test
```

Performance workflow automatically triggers on V28. Use CI screening first; full 30s/120s local same-hardware acceptance R07.07. No production data touched; QA08-001 remains open. Verify final HEAD CI and measured build time before approving rollout. R08 upgrade UAT target now V28 or later final migration.
