# R07.11.01 — Mapping performance regression and analyzer optimization

Status: controlled experiment implemented; exact-head measurements pending. R07.11 baseline dca0cf0f31384e78f40fd16ef157beb0f54a8c30, run 47435179772, functional 4/4, 155 parity checks and 30 mapping checks. 50K/20 readers P95 selective/broad/single/missing/deep/topic 25.318/75.168/97.541/17.506/204.119/49.558 ms; 35/36 screening rows met criteria, 50K verdict NO_SCREENING_CANDIDATE. R07.10 was faster on a different runner, not evidence of causality. Deep offset 9980, not arbitrary beyond-window pagination.

## Experimental design
One 50K fixture and Java normalization/oracle, same runner, ES 8.19.26, one primary, zero replica, 1GB heap/2GB container cap. Sequential fresh indices, no concurrent workloads inside runner, same bulk batching/refresh settings, no force merge. Two rounds in opposite variant and scenario orders to reduce JIT, cache and order bias; not statistically independent or true cold-cache evidence. 2s warmup + 5s screening, 20 readers, six scenarios each round. 60 main measurement rows, 12 separate metadata diagnostic rows; each request validates exact total and ordered IDs/score/revision/scope with Java oracle. Record fixture hash, source SHA, host CPU count, build time, primary bytes, document/segment counts, latency/throughput/errors. Profile broad/single/deep separately, after timed runs, never include profile overhead in P95. Raw per-shard profile trees saved in JSON.

| Variant | Change |
| --- | --- |
| r0710 | Historical prototype, original schema/filter and synthetic decoys; context only, never eligible |
| r0711 | Current canonical mapping, full scope filters, unchanged query |
| no_cjk | Same versioned documents, same full scope and query; remove unused CJK text multi-fields only |
| native_prefix | no_cjk mapping, replace escaped wildcard prefix with literal native keyword prefix; contains stays wildcard field |
| keyword_only | no_cjk, no duplicate wildcard fields, use keyword prefix and escaped wildcard contains on keyword values |

Native prefix uses literal unescaped normalized text; contains still escapes backslash, star, question mark. Both maintain exact/prefix/contains weights, tone exact/prefix only, max-score dis_max and tie order, exact total, strict mapping and complete scope. Candidate variants retain all release/digest/level/schema/rank/normalizer/type/topic filters. Additional four wrong-version/level decoys test isolation. For no-CJK variants, run standalone built-in CJK analyzer token checks; no auxiliary field used in ranking. keyword_only adapts wire documents in test harness only; real Java mapper is unchanged until adoption review.

Metadata diagnostic: on the same R07.11 index, both full and reduced filter queries exclude the same four explicitly injected decoy IDs. Reduced omits only schema/rank_version/level filters while retaining release/digest/normalizer/type/topic. This is an artificial clean-scope counterfactual for estimating filter overhead, NOT a valid production query or eligible candidate. All real candidate queries must still pass full decoy isolation; never remove security/version gates.

## Decision criteria
Both repeated rounds must each pass all six scenarios: >=100 successes, zero errors, P95 <=200ms, complete ordered parity and 10 mapping checks per round. No average can hide a failed repeat. A candidate is not production approval. Inspect same-runner P95 variability, profile query components, bytes/build cost and correctness; select simplest proven option, prefer no unused indexed field if equivalent. If no candidate meets gate, profile/diagnose before further changes; no infinite speculative tuning and no relaxed NFR. Full 30s/120s matched end-to-end benchmark, live DB visibility, global dedup and arbitrary page remain future requirements.

No canonical mapping, Java mapper, API, DB migrations, Redis or production routing changes in this task. A separate reviewed commit is required to adopt a winning mapping/query design; version/generation compatibility must be reviewed before publication. Historical R07.11 matrix also runs unchanged.

## Local
Use disposable R07.10 container (loopback port 19210, guarded cluster/version) and JDK21/Python 3.11+:
```
python -m unittest discover -s scripts/r071101 -p test_compare.py -v
python scripts/r071101/compare.py --words 50000 --output target/r071101/comparison.json
```
Use fresh output path. Optional --seconds 30 increases measurement length but is not full acceptance. Do not run against production.

References: https://www.elastic.co/guide/en/elasticsearch/reference/8.19/search-profile.html ; https://www.elastic.co/docs/reference/query-languages/query-dsl/query-dsl-prefix-query ; https://www.elastic.co/docs/reference/elasticsearch/mapping-reference/keyword .
