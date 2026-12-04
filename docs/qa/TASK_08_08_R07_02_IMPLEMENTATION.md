# R07.02 — Ranking, JOIN & Deduplication Optimization

## Baseline

R07.01 b64a982: Project CI 47419966971 four jobs success, 184 tests, zero failures/errors, one Windows-only skip. Rights loop integration assertion = 1. 50k screening job 145345767149 was cancelled by the subsequent branch update, but logs contain the five plans and completed search scenarios. All five plans recorded one rights scan loop. At 50k/20 workers, R07.01 P95 selective 1513.99ms, broad 3150.58ms, single letter 4996.26ms, missing 73.52ms, deep 3285.29ms; error rate zero in those scenarios. Ranked SQL execution 149.599/424.411/614.251/181.201/441.222ms respectively; root buffer hits 1800/158702/330010/1861/158702. Broad and deep still exceed NFR. These are short runs on different CI runner allocations, not controlled final comparisons.

## Implementation

- Materialize normalized nonempty needles and their gram arrays once per statement, rather than computing grams per candidate. Preserve GIN containment and literal strpos / starts_with recheck.
- Reduce matching search key rows by exact (release_id, entity_type, entity_id, revision_no) with MAX of a compact integer rank_key = 2*score + simplified. This preserves lexicographic score/simplified ordering. Positive scores uniquely identify match type in the existing ranking table; labels derived from the same needles score constants, DISTINCT removes duplicate labels, and attached only after pagination. No text label carried through large aggregate/sort.
- Keep eligible_releases materialized, projection marker join, exact word/character membership and managed guard, and topic filters. Never aggregate across releases before applying eligibility and topic constraints.
- Explicit release scope has at most one membership revision per stable ID/type by primary key; skip global DISTINCT ON sort. Global queries retain original winner order across releases (score, simplified, level order, level ID, release ID). Final page order remains score, simplified, entity type descending, level order, level ID, stable ID.
- Exact total remains count of deduplicated winners, including empty/out-of-range pages. Materialize winners for count and page; hydrate only chosen rows. No approximate count, early candidate cap, keyset-only contract, migration or persistent cache.
- Existing score constants and normalizer version unchanged. Future ranking changes must preserve unique mapping from positive score/simplified pair to match label (or explicitly revise the rank representation). The scoped fast path relies on the existing release membership PK and pinned revision check.

## Regression

Extend DictionarySearchProjectionIntegrationTest with independent exhaustive fixture oracle: all known membership/revision rows, dual-script match, multiple readings, later release with higher score vs earlier release tie, 14 keywords, 3 types, 5 scopes, page size 2, final empty page, compare full totals and ordered type/ID/release/revision/match label. Existing R07.01 live rights/archival/topic assertions and actual plan loop assertion remain. Check scoped SQL uses aggregation and omits global DISTINCT ON. Existing API tests remain. No new runtime dependencies.

CI and screening results must be checked on exact final HEAD. Do not interpret implementation alone as NFR pass; compare on same hardware and profile in R07.07. R07.03 GIN access path/pending-list, R07.04 build, R07.05 history, R07.06 pool and R07.07 final benchmark remain. PR 14 draft; QA08-001 remains open.
