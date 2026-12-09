# R07.16 + R07.17 — Paired API benchmark and final release acceptance

Status: implemented, exact-head functional and performance evidence pending. Consolidates verification rather than adding more tuning tasks. R07.15 run 47554482581 live recovery integration and all mapping matrix jobs succeeded at initial inspection; full backend was running. Do not infer final status without exact-head CI.

## Matched experiment
Reuse CatalogPerformanceBenchmark and existing sealed fixture/independent page oracles. One real Spring Boot HTTP server, same PostgreSQL17 Testcontainers DB, identical release and IDs, same Hikari pool, same runner and ES8.19.26 (1GB heap/2GB container), sequential PostgreSQL (outbox PENDING, reader returns SQL fallback) then Elasticsearch (same fixture indexed through actual worker and READY manifest). Reader enabled only in test; scheduler disabled. Cluster name/version guard before any ES mutation. PG baseline includes routing overhead and idle ES container; this is a matched hybrid-routing comparison, not a separate bare PG deployment or randomized/cold-cache study.

504/10K/50K words, 300/1000/5000 characters and 828/19000/95000 links. Five scoped searches selective/broad/single-letter/missing/deep, each engine at 1 and 20 concurrent readers. Deep within ES window is min(page 499, words/40), size 20; explicit beyond-window page 500 at 10K/50K. Global search, browse, word detail, character detail and reverse at 20 workers are unchanged SQL controls. Missing-generation outage: delete only exact disposable verified generation, assert HTTP result remains correct, measure SQL fallback while PENDING, rebuild and confirm a real ES request. Total 80 measured rows (26/27/27). Full warmup 30s + steady 120s per row by default; manual screening 2s/5s never qualifies for full acceptance. Default pool 5 (existing baseline), manual 10/15/20 available; same pool for both engines. Datasets run in parallel separate runners, comparisons within a dataset run sequentially.

Each measured response is compared byte-for-byte to the fixture's expected baseline response; independent oracle tests check broad and mixed-type first/deep/last/empty page ordering. Route counter deltas prove actual ES success for each scoped measured successful request; fallback cannot be passed off as ES speed. Non-ES control/baseline/outage rows must have no ES success. Record P50/P95/P99 (success and attempt), throughput, HTTP errors, response parity, aggregate SELECT count, pool utilization/connection timeout, JVM/DB CPU/memory, index size/build/rebuild/activation latency. End-of-run docker stats are snapshots, not peak RAM measurements.

## Gate
Final job depends on full Maven regression (FFmpeg), mapping matrix, real outbox/search/recovery integration, and all paired benchmark matrix jobs. Validate exact HEAD SHA, complete unique rows, data shape, durations, actual route count, parity and recovery flag. At least 100 successes per row, error rate <1%, zero pool timeouts, mean SQL calls <=5 search/list and <=8 detail, P95 <=200ms search and <=150ms detail at 20 workers. Preserve outage correctness/availability/SQL budget; outage latency recorded separately, not waived for healthy traffic. PG baseline P95 misses do not alone prevent scoped ES candidate; global and beyond-window healthy controls must meet search target for whole warm verdict. No fabricated result or silent reduction of scope. NFR failure produces HOLD (CI job can be green because evidence is valid); invalid/missing evidence fails job. SCOPED_WARM_TARGETS_MET is not full public API acceptance. Gate never authorizes merge automatically.

## Local reproducibility
Start the isolated loopback ES container from R07.10; PostgreSQL is managed by Testcontainers. From backend:
```
mvn -B -Dtest=CatalogPerformanceBenchmark -Dr0716.paired=true -Dr07.words=504 -Dr07.poolSize=5 -Dr07.warm=2 -Dr07.seconds=5 test
```
Use fresh target/r0716 output; no production database or content. Full CI is configured on spike branch; historical mapping comparison manual-only.

## Final release checklist (must not self-approve)
- [ ] Exact-head full CI and paired evidence, including non-accelerated routes and outage.
- [ ] Independent QA verifies acceptance, no known blocking defects, project CI on intended PR head including formatting and pipeline smoke.
- [ ] Real HSK1 upgrade/local verifier, 504 words/300 characters/828 links, 504 audio and 300 strokes preserved; inspect real manifests and rights.
- [ ] Cold-cache/startup, media metadata/authorization performance and per-request maximum SQL budget; full publication latency.
- [ ] Deployment resource budget, least-privilege credentials, private networking, outage capacity and recovery runbook; retain/purge orphan/revoked generations safely and review full periodic integrity audit.
- [ ] Explicit release decision; worker and reader stay disabled until approval. No automatic merge, no production V29 migration from CI.

Redis deferred pending actual end-to-end evidence. Global dedup/arbitrary deep remain SQL; if these block NFR, record exact failed controls and decide scope or remediation explicitly, not silently lower requirements. Once blockers resolved, close R07 and move to product learning functions instead of unbounded micro-optimization.
