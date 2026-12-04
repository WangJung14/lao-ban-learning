# Task 08.08-R02 — Dictionary Search Engine V2

Findings: QA08-001 / QA08-005. Status: implementation and regression source added; independent QA and measured T0826 remain required. Do not mark QA08-001 closed based solely on CI.

## Architecture

- `DictionaryRanking` exposes shared V2 normalized keys for Hanzi (NFC simplified/traditional), Pinyin plain, syllable-delimited tone Pinyin, and folded Vietnamese meanings including per-reading character meanings.
- Numbered Erhua (e.g. na3r, mian4tiao2r) binds r to the preceding syllable; a valid following r-initial syllable remains separate. Tone prefix only matches complete syllable keys. Ambiguous compact marked input falls back to plain. The bounded dynamic-programming parser retains at most two segmentations per offset; malformed numbered input retains digits.
- `V26__dictionary_search_projection.sql` creates release/version marker and per-revision channel keys. GIN array_ops indexes distinct 1-, 2-, 3-code-point grams (no extension requirement); literal strpos verifies candidates. Tone key matches equality/prefix only. The index is derived, not authority for visibility.
- `JdbcReleaseSearchProjection` builds from sealed release word/character revision membership in batches of 500. The marker is written last with digest and counts. Deferred FK, insert guard, immutable markers/keys, and DB activation guard protect atomic completion. Publication calls the outbound port within the same transaction after sealing and before switching active. Failure rolls back index, seal, membership, active switch and audit together.
- `V27__backfill_dictionary_search_projection` backfills existing managed seals (active and retired) without changing source revisions or rights. The local/test demo repeatable migration builds its explicitly allowed unsealed demo projection after the demo seed. Unknown legacy releases stay hidden. No HSK1 public distribution rights are inferred.
- Ranked search uses bound parameters, GIN candidate grams, literal substring checks, live visible-release joins and exact revision membership. Score / tie-breaking / dedup by (type, stable id) / count / LIMIT / OFFSET execute inside PostgreSQL. ResultSet maps only the selected page, at most 100 rows (plus an empty-page count row), rather than loading full catalog/100k candidates into JVM. No keyword-dependent LIMIT before dedup. Blank browse remains unchanged.
- Ranking scores/matchType and request/response schemas are unchanged except intended Erhua and syllable-boundary corrections. PostgreSQL UUID ordering is the canonical deterministic tie-break for equal scores; equal-score ordering may differ from Java's previous signed UUID comparator. Same request observes a repeatable-read snapshot in application services.
- Missing or inconsistent visible projection fails closed with 503 (no JVM full-catalog fallback). Text-rights changes remain live, and rollback reuses the target's versioned projection; search does not grant media rights. Demo membership drift is checked on ranked reads.

## Tests and verification

- `DictionaryRankingTest`: numbered Erhua, r-initial next syllable, 0/5 neutral, invalid digits, compact Pinyin, tone prefix vs xing, plain fallback.
- `DictionarySearchProjectionIntegrationTest`: seed synthetic V25 managed releases, migrate to V27, verify markers/counts, SQL ranking vs Java match-type oracle, per-reading character meaning, traditional Hanzi, cross-release revision selection, four pages / empty-page total, literal wildcards, immutable keys, rights revocation.
- `MediaUploadApiTest`: actual publish builds word and character projections; forced activation failure after prior retirement leaves no marker/keys/seal/snapshot/audit. Existing publish/rollback/revocation and API tests remain.
- Migration compatibility assertions now expect V27. Keep V1–V25 intact.

## Unclosed acceptance gates

- T0826: measured synthetic 504 / 10k / 50k with 1 and 20 concurrent users; actual query plans, p50/p95/p99, error rate, SQL count, CPU/JVM/DB resources, index size, build time. Use the performance runbook; no benchmark values claimed. GIN indexes may not be selected for unselective terms and SQL work still grows with matching rows. Do not claim DoS-proof or production-ready.
- Run fresh/upgrade migration on disposable QA DB, never directly on HSK1 source DB (T0830; now through V27). Retain rights and media baseline.
- Future normalization changes must create a new versioned index implementation and migration, not reinterpret version 2 keys in place; maintain reproducibility of V27 backfill.
- Independent QA must re-audit both findings and CI on final HEAD. PR remains Draft.

