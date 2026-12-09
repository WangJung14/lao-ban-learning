# R4.08.05 — Query memory evaluation and cardinality remediation

## Exact-head evidence
Baseline SHA 605aabe24a1546fd0d29ef2d316a33ad89ddc8f9. Work memory run 48068022220: 6/6 evidence-valid, all REFERENCES_NOT_MET. Sustained run 48068021937: 4/4; repeated capacity run 48068021919: 9 workload + evaluator success. Project 48068021995: admin/mobile pass; backend/pipeline fail formatting. Exact Java diff applied for repository Value annotation and benchmark metric; extra blank line removed from Python test. Revalidation pending.

| Fault | Work mem MiB (0=default 4) | Cold ok/1920 | Cold 503 | Cold ok/s | Ranking mean ms | Ranking temp written blocks | DB peak |
|---|---:|---:|---:|---:|---:|---:|---:|
| missing | 0 | 809 | 1111 | 6.74 | 169.08 | 378032 | 69.77% |
| missing | 8 | 799 | 1121 | 6.65 | 172.03 | 0 | 69.78% |
| missing | 16 | 828 | 1092 | 6.89 | 163.08 | 0 | 69.84% |
| slow | 0 | 1085 | 835 | 8.69 | 120.00 | 504710 | 69.75% |
| slow | 8 | 794 | 1126 | 6.35 | 170.83 | 0 | 69.82% |
| slow | 16 | 788 | 1132 | 6.29 | 175.20 | 0 | 69.83% |

Jobs 147483347379, 147483347546, 147483347567, 147483346747, 147483347659, 147483347526 respectively. Warm/detail protected requests all successful, zero connection timeouts, settings reset 4MB across all connections. 8/16 MiB eliminated observed spill, not a repeatable improvement in throughput; no approval, default stays 0. Broad bitmap heap scan actual 49999 vs estimate 140–148. Different CI runners; do not infer causal regression or benefit solely from these single cells.

## Candidate 1: equivalent scoped existence guard
Feature search.sql.scoped-exists-guard (SEARCH_SQL_SCOPED_EXISTS_GUARD), false by default. For explicit release without topic (including singleton optimization), scoped_projection is already constrained to the same bound release_id, so retain k.release_id=? and replace redundant scalar equality with EXISTS(SELECT 1 FROM scoped_projection). Empty scope still yields no rows; marker, digest, visibility, level, managed/legacy membership, GIN and literal substring verification, rank, dedup, hydration, exact total, page ordering and other query shapes unchanged. No user-controlled SQL and no approximate results. Candidate is logically motivated but not demonstrated to improve estimates; independent regression and plan verification required.

## Candidate 2: test-only statistics
Disposable PostgreSQL: ALTER COLUMN SET STATISTICS 1000 for grams/key_value/channel/release_id, CREATE STATISTICS r4_key_scope_stats (mcv, dependencies) on release_id, normalizer_version, channel, entity_type, ALTER STATISTICS SET STATISTICS 1000, ANALYZE. Record catalog evidence. No migration; statistics may not improve GIN/strpos selectivity, and analysis cost must be considered before deployment.

## Factorial screening
Four cells default/exists x default/extended statistics. Identical missing-index sustained fixture 50K, 120 waves, 20 HTTP attempts per wave, Standard 2 GiB/2 CPU DB, pool 5, early limit 2, wait 500ms, work memory default, 9600 total planned requests. SQL stats prove guard branch exercised (or absent). Each cell compares both SQL guard variants on same disposable database after workload, 45 result-page equality cases (five terms including literal wildcard chars, all/word/character, first/deep/out-of-range). Four actual EXPLAIN ANALYZE BUFFERS SETTINGS plans for first and deep broad pages under each guard retained; post-workload diagnostics, not same-runner throughput comparison. Extended statistics factorial cells on independent runners. Evidence verifier rejects missing statistics, wrong guard and incomplete parity. Resource caps, correctness, existing latency/503/SELECT references unchanged; production HOLD regardless of evidence-valid status. No claimed improvement before results. No new production defaults or migration. Final exact-head project/FULL/offline/mixed/resource and independent QA still required.
