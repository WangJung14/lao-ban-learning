# R07.13 — Elasticsearch Search, Ranking & Pagination

Status: opt-in scoped implementation candidate, pending exact-head CI. R07.12 run 47552118465: live PostgreSQL/Elasticsearch outbox integration and three mapping jobs passed; full backend 187 tests, 2 media failures from FFmpeg fixture, 1 skipped. Provision FFmpeg as in Project CI; no tests disabled. No production rollout.

## Routing and scope
Reader defaults disabled, independent credentials from writer. Explicit managed release only, nonblank keyword, type WORD/CHARACTER/ALL, optional level/topic, from+size <= 10000. Query authoritative visible_catalog_levels, matching immutable managed seal, V2 projection counts and READY outbox manifest. Validate concrete generation name; no alias, wildcard index selection, or user-supplied URL. Legacy/demo, unready/missing/invisible release, global/level-only queries, browse and deep arbitrary offset use original SQL. Global dedup remains PostgreSQL (not approximate ES collapse/cardinality); exact count preserved; existing API unchanged. No cursor API invented.

## Query and hydration
Use Java DictionaryRanking normalized keys and R07.11.01 No CJK keyword/wildcard ranking. Constant_score and dis_max tie_breaker=0, literal wildcard escaping, tone exact/prefix only, score=2*weight+simplified. Scope/version filters mandatory. Exact track_total_hits; order score desc, type desc, entity UUID asc. Reject partial/timed-out results, inexact totals, count/page inconsistencies, duplicate entity, invalid score/order/identity/digest/version/topic or wrong physical index. Request only identity metadata; hydrate page in at most two SQL queries over visible pinned rows with the existing topic membership predicates. Recompute Java ranking/match label from authoritative revision and reading meanings; discard entire page if any missing/mismatched row. Recheck manifest after hydration. HTTP connection 500ms, request 2s, ES timeout 1500ms, no redirects, HTTPS/API key for remote endpoint. Remote/integrity failures -> whole-query SQL fallback, never partial results. Interrupted thread -> unavailable. No user content from ES returned directly.

## Important limits
Existing DictionaryServiceImpl REPEATABLE_READ transaction is retained for consistent SQL snapshots. Both manifest checks inside that transaction see the same PostgreSQL snapshot, not an independent post-network fresh snapshot; revocation committed mid-request can therefore be visible only to the next request. Fresh authorization after network, transaction/pool occupancy under load, circuit breaker/backpressure, index health/drift recovery and robust runtime telemetry remain R07.15/R07.16 blockers. Reader remains disabled until reviewed. READY and write block support trusted worker/index integrity, but per-query page verification cannot prove ES did not omit unseen hits or fabricate an empty total after remote corruption. No global ES dedup or arbitrary deep offset implementation; SQL correctness fallback may miss latency target. No migration or production configuration changes.

## Evidence
New unit tests query scope/window and exact/partial responses. Live integration uses existing real PostgreSQL V25->V29 fixture and ES worker, direct adapter presence assertions (no silent fallback) plus routed DTO equality against authoritative SQL for Hanzi, Pinyin, Vietnamese, wildcard literals, missing/empty pages, type/topic, distinct pinned revisions, global/deep fallback, endpoint failure, retired isolation. Existing test fixtures synthetic; full CI and mapping screening still required. Further fault injection for malformed metadata, partial bulk, concurrent revocation and 50K API-level latency remain open. Run:
```
cd backend
mvn -B -Dtest=ElasticsearchRankedSearchTest test
mvn -B -Dtest=DictionarySearchProjectionIntegrationTest -Dr0712.live=true test
```
Live test needs disposable R07.10 ES loopback container, PostgreSQL Testcontainers. No production traffic. Merge HOLD.
