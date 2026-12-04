# R07.01 — Eligible Release Scope & SQL Query Optimization

## Baseline

Source before change: d1db20b7802bd94069cd24fc1cb44a7eb2704d13. Project CI 47397480748: four jobs passed, 184 backend tests, 183 passed, one Windows-only skip. Performance screening run 47397480714 succeeded as an execution job, not an NFR verdict.

Local uploaded screening reports (Windows 11, Java 21, PG17.12, Hikari 5; 2s warmup / 5s measurement; exact source SHA not recorded): 54 scenarios. At 50k words, actual ranked SQL EXPLAIN totals were:

| Term | SQL execution ms | Root shared buffer hits | Rights-relation scan loops summed |
|---|---:|---:|---:|
| needleunique | 229.801 | 1829 | 4 |
| common | 1732.562 | 709089 | 50040 |
| a | 2962.594 | 1455694 | 100041 |
| deep | 1717.988 | 709089 | 50040 |

The previous query expanded the visibility view in candidate matching, membership checking, and hydration; one word-membership rights subplan ran 49,999 times for common and 99,999 times for a. This is repeated work within SQL, not an increase in JDBC round trips. Counts above sum Actual Loops across plan nodes scanning release_distribution_decisions; root buffer hits are non-unique accesses.

## Change

In JdbcRankedSearch, define eligible_releases AS MATERIALIZED from the existing visible_catalog_levels view, with optional release and level filters and a managed flag derived from the seal. The view remains the authority for active publication, archived level/curriculum, exact sealed digest current distribution decision, and narrowly scoped demo compatibility. It is evaluated within each ranked statement, not a materialized database view or cross-request cache. The existing preflight release scope (404) and projection readiness (503) statements remain unchanged. Application REPEATABLE_READ transaction remains unchanged.

Reuse that CTE in candidate retrieval, ranking membership and page hydration. Join raw release_words / release_character_revisions on release ID, stable entity ID and pinned revision. These tables' composite FKs guarantee revision existence. Character branch requires managed seal, preserving the original character view. Topic filtering still uses release_word_topics and exact word/character link revisions. After best and chosen, hydrate immutable revision rows by selected IDs, using the same eligible scope metadata. Keep all scoring, channel checks, literal recheck, dedup order, exact total and pagination rules. No migration, index, API contract or rights change.

## Regression and measurement

Expanded DictionarySearchProjectionIntegrationTest: ALL/WORD/CHARACTER, combined and conflicting scope, topic membership and reverse character topic match, rights revoke and restore, wrong digest clearance, archive and retire, unchanged pinned revision and existing Java ranking oracle/dedup. Capture actual SQL through JdbcTemplate and EXPLAIN ANALYZE; require exactly one rights scan loop for a scoped visible release. Benchmark records rightsScanLoops, executionMs, buffer/temp blocks for all five ranked plans; one scoped release permits zero (unused branch) or one scan loop, not one scan per candidate. Full original plan retained. No forced scan configuration.

Performance workflow now runs screening when ranked SQL or its integration test changes. Full 30s/120s benchmark remains pending; screening across separate runner allocations is indicative only. Compare local before/after using the same hardware, pool and inputs. No latency NFR marked passed on implementation alone.

## Follow-up boundary

R07.02 ranking/dedup candidate shape, R07.03 GIN pending list and selective access path, R07.04 projection build/transaction timeout, R07.05 history aggregation and R07.06 pool tuning remain separate. The R07.01 patch deliberately does not change the existing scores, exact totals or SQL statement count. No real HSK1 data used. PR #14 remains draft; QA08-001 open until measured NFR acceptance and independent QA.
