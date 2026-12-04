# R07.10 — Elasticsearch architecture and technical spike

Status: isolated candidate; not production-ready. Baseline PR #14 at f42d5f1c25c0a2ec4dd9dbb0c60e7f79301a9f41. Project CI 47431396780 (4/4), performance 47431396792 (7/7 execution success; actual gate HOLD, 9/54 scenarios failed, no eligible pool). 50K/20-reader broad/single/deep P95 1082/1868/1572 ms versus 200 ms. Stop speculative SQL tuning.

## Architecture decision (proposed)

PostgreSQL is authoritative for visible releases, rights, immutable revision, seal, publication and hydration. Elasticsearch is a rebuildable derived index, not authorization or system of record. No Redis yet: only add after measured cache benefit, memory budget and invalidation review. No changes to application dependencies, API, DB migrations, publishing flow or production compose. Spike on separate branch.

Proposed runtime path: DB resolves eligible release + digest + normalizer/rank schema; verified ready generation selected; ES filters exact eligible scope BEFORE ranking; DB revalidates live visibility and pinned revisions before response. If revocation/state drift detected, discard entire ES result and retry bounded authoritative SQL or existing 503. Never post-filter a partial top-N or return stale totals. Global/topic dedup winner and exact count must be independently proven; global scope stays SQL initially. For arbitrary offset beyond ES result window, bounded SQL fallback initially (no silent cursor API change); if fallback cannot meet NFR, explicit contract/architecture review.

Future indexing: same-transaction DB outbox record (release, digest, generation, idempotency key); worker builds staging generation using committed immutable projection keys, checks every bulk result and count/checksum, refreshes, verifies and marks ready separately; CAS/generation fencing prevents stale worker overwrite; DB controls activation/rollback; retry with bounded backoff, DLQ, replay, restart and reindex; never require ES transaction to publish. Scoped immutable cache may later use exact release/digest/filter/page keys, but must never cache current rights.

## Implemented spike

- Java 21 Fixture.java compiles actual production SearchNormalizer and DictionaryRanking. Emits normalized keys and independent Java rank/page oracle; synthetic 504/10K/50K words plus characters and deliberately wrong-release/wrong-digest decoys. No production data.
- ES 8.19.26 isolated loopback, one shard, zero replicas, 1 GB JVM heap, 2 GB container cap. Per-entity document identity includes release, digest, type, stable ID, pinned revision; strict mapping. Literal keyword exact + wildcard prefix/contains; escape metacharacters. Constant-score dis_max with zero tie-break replicates MAX(2*score+simplified), deterministic score/type/UUID order; no BM25 or Chinese tokenizer assumptions. Tone exact/prefix only. Actual normalized arrays come from Java.
- Exact totals (track_total_hits=true), scope/type/topic tests, ordered ID and rank parity on first/middle/tail/empty pages within 10K window; reject offsets beyond window explicitly. No partial shard results or timeout accepted. Bulk create per-document status validated, refresh and count checked. Synthetic scope checks are NOT live authorization.
- 1/20 workers, 2s warmup + 5s screening per case (optional 120s measurement); selective/broad/single/missing/deep/topic; P50/P95/P99, throughput, errors, sample count, build time and index bytes; each successful sample must match exact oracle. Candidate requires 100 successes, 0 errors, P95 <=200ms for every 20-reader measured case. No merge verdict upgrade even if candidate. Direct ES latency excludes Spring, DB checks and hydration; not comparable as an end-to-end speedup against R07.09 HTTP. Fixed fixture mix, not realistic production distribution. No true cold-cache or memory/CPU profiling yet.
- CI job matrix runs separately per corpus. CI uploads JSON even if a measurement fails; unit tests plus real ES parity. No benchmark numbers claimed before actual run.

## Local run (PowerShell or bash, Docker + Python 3.11+ + JDK 21)

From repo root on spike branch:

```text
docker run --rm -d --name laoban-r0710 --memory=2g -p 127.0.0.1:19210:9200 -e discovery.type=single-node -e cluster.name=laoban-r0710-spike -e xpack.security.enabled=false -e "ES_JAVA_OPTS=-Xms1g -Xmx1g" docker.elastic.co/elasticsearch/elasticsearch:8.19.26
```

Wait for GET http://127.0.0.1:19210/ to return cluster name laoban-r0710-spike and version 8.19.26. Security disabled solely in disposable loopback test. Never expose externally or use production credentials. Docker host may need vm.max_map_count adjustment per Elastic docs.

```text
python -m unittest discover -s scripts/r0710 -p test_spike.py
python scripts/r0710/spike.py --words 504 --output .pipeline/r0710/504.json
python scripts/r0710/spike.py --words 10000 --output .pipeline/r0710/10000.json
python scripts/r0710/spike.py --words 50000 --output .pipeline/r0710/50000.json
docker stop laoban-r0710
```

Use fresh report paths each run; spike cleans its randomly named index. Never point this at real DB or ES. Full end-to-end acceptance needs matched same-runner PG/ES fixtures and identical resources, realistic mixed traffic, cold/hot, 30s/120s runs, API parity incl match labels, global/topic and arbitrary page, actual seal digest/content checks, authorization/revocation, outbox/rebuild/recovery, deployment capacity and cost, independent QA. Evaluate Redis separately with miss/hit ratio. Production adoption and R07.11+ subject to reviewed ADR and measured candidate.

References:
- https://www.elastic.co/guide/en/elasticsearch/reference/8.19/docker.html
- https://www.elastic.co/docs/reference/elasticsearch/mapping-reference/keyword
- https://www.elastic.co/docs/reference/query-languages/query-dsl/query-dsl-dis-max-query
- https://www.elastic.co/docs/reference/elasticsearch/rest-apis/paginate-search-results
