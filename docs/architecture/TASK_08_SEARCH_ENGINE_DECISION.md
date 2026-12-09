# ADR proposal — Search engine and immutable cache after R07.09

Status: proposed architecture spike if PostgreSQL screening still fails; not production rollout. User approved Redis/Elasticsearch as next option rather than indefinite SQL tuning. PostgreSQL remains authoritative for publication, immutable revisions, release seals, rights, media and audit. Current SQL stays correctness oracle and controlled fallback.

## Decision gate

- Complete R07.09 exact-head screening first. If no eligible pool or a heavy latency-targeted case fails, start isolated R07.10 search engine spike. If screening passes, full benchmark and all remaining acceptance evidence still required.
- Compare PG-only, PG + Redis immutable result cache, PG + Elasticsearch, and optionally combined under identical synthetic datasets, realistic mixed queries (hot/cold, varied cardinalities, both scoped and global/topic), same resource budget and machine. 504/10K/50K, 1/20 readers; cold miss and warm hit separately; 30s/120s acceptance, existing P95/error and SQL budgets, at least 100 successes per scenario, build/rebuild time, memory/CPU/connection budget, operational cost. Cache hit ratio is measured, never assumed. No production recommendation without capacity and provider limits.
- Choose simplest architecture satisfying targets and correctness. Redis cannot solve worst-case cache miss; Elasticsearch does not guarantee the required ranking, exact totals or deep random-page semantics. Don't add both by default if one suffices.

## Elasticsearch read model

A deterministic per-release derived index/document representation, keyed by release ID + digest + normalizer/ranking version + stable entity type/ID + pinned revision. Use the same Java normalized values; prove literal Hanzi, Pinyin tone/plain and VI match/score semantics rather than using default BM25 as replacement. Store topic membership only from sealed snapshot. Validate index checksum/manifest counts and all bulk results, including failures; build idempotently. Use committed outbox/worker or explicitly reviewed equivalent after authoritative DB commit. Index refresh and readiness are separate from commit; no assumption of cross-store atomic transaction. Only route a query to a verified complete projection for an eligible release/digest. DB live visibility check before using any search result, exact allowed release set in query (not post-filtering top N); DB hydration verifies pinned revision. If index missing/stale/partial, bounded SQL fallback or existing 503; do not return incomplete totals. Revocation/archive/retire and rollback must take effect through authoritative DB visibility, not index refresh alone. Index worker retries, DLQ/replay and reindex with idempotent generation handling.

For scoped unique entity documents, test exact count using track_total_hits=true. Global dedup by stable ID across releases with rank-dependent winner cannot rely on raw hits.total or collapse count; design and prove separately. Existing random page/size contract allows deep offsets: default Elasticsearch result window is limited, search_after/PIT supports sequential deep navigation, not arbitrary offset directly. Preserve existing contract via verified equivalent or bounded PG fallback; any cursor API change needs explicit contract review. No silent total approximation, truncation or pagination change.

## Redis cache

Cache immutable candidate/page/total data only, keyed by schema/normalizer/rank version, release ID+digest, normalized query, exact type/level/topic/filter, page and size (global eligible-set fingerprint if ever proven). Never cache live authorization decisions, draft/media rights, signed URLs or user credentials. Check current DB scope before cache read/response and hydrate against pinned snapshot where required; revoked releases must not be served even if old keys remain. TTL, explicit memory budget/eviction, bounded payload and concurrency/single-flight protection; tolerate miss/eviction/outage without permission bypass or unbounded SQL stampede. Do not put Redis in publication transaction.

## POC exit conditions

Independent ranking oracle and complete page/total parity, topic and cross-release tests, exact rights and wrong-digest regression, stale/out-of-order outbox/retry, rebuild and restart, partial bulk failure, revoke while cached/indexed, rollback, cache outage and search-engine outage. Verify full NFR, deployment sizing/cost and operational ownership. New dependencies, migrations, production rollout and contract changes require reviewed SDD/ADR; isolate POC on separate branch/profile.

References: https://www.elastic.co/docs/api/elasticsearch/operation/operation-search ; https://www.elastic.co/docs/reference/elasticsearch/rest-apis/paginate-search-results ; https://www.elastic.co/docs/reference/elasticsearch/rest-apis/refresh-parameter ; https://redis.io/docs/latest/develop/reference/eviction/ .
