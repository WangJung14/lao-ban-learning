# R07.11 — Versioned dictionary index mapping and Chinese analyzer

Status: implementation candidate; isolated on spike/r07-10-elasticsearch. No production adapter or routing yet.
Baseline: R07.10 commit d39ea9bc0765087cd4909821439a5418b9d25341, workflow 47433717022, 3/3 jobs, 155 page parity checks, three CANDIDATE_ONLY reports. 50K/20-reader direct ES P95 broad 34.522, single 45.040, deep 131.015 ms. This does not prove end-to-end NFR.

## Contract
Single authoritative mapping: backend/src/main/resources/search/dictionary-v1.json. Schema version 1, rank version 1, Java normalizer version 2; strict unknown fields; explicit keyword IDs, integer revisions (no coercion), scope includes level, release, digest, entity type, entity ID, revision and topic UUID array. Document ID is deterministic version/release/digest/type/entity/revision; generation is isolated at index level in the future worker. No media URL, mutable rights state, user data or draft text in this document. Topic membership MUST come from sealed snapshot (word membership, character through pinned word links); not inferred from current topics. Scope/versions must be filtered before ranking. The Java mapper validates managed digest and positive revision, required simplified identity, channel allowlist, UTF-8 term limit, deduplicates and sorts values and topics, uses immutable lists/map. It consumes existing normalized keys; never independently normalizes the input. It does not verify DB eligibility, completeness or membership. R07.12 must do so. Legacy/demo digest null is deliberately not supported and remains SQL-only.

## Analyzer design
Primary ranking uses the R07.10 proven literal keyword + wildcard arrays. Preserve NFC Hanzi, separate simplified/traditional, plain/tone Pinyin, Vietnamese normalized by DictionaryRanking. No stemming, synonym, implicit simplified/traditional conversion, accent removal in ES or BM25 reranking. The built-in CJK analyzer is available as an auxiliary text multi-field (HANZI_SIMPLIFIED.cjk_aux and HANZI_TRADITIONAL.cjk_aux); its bigrams are evaluated by real _analyze tests, and are intentionally excluded from current ranking queries. No external plugin, custom dictionary or Chinese analyzer dependency. A future fuzzy/segmentation feature must have separately reviewed semantics; CJK bigrams are not a dictionary-based segmenter. No silent change to exact match or total. Keyword analyzer preserves full normalized strings, including tone separators and ü. Explicit wildcard escaping retained. Version changes require a new index generation, no in-place mutation; R07.12 readiness, checksum and alias/manifest rules remain open.

## Tests
scripts/r0711/DocumentFixture.java compiles actual Java mapper plus production normalizer; deterministic ID, duplicate elimination, topic sorting, revision/type collision, invalid digest, unknown channel, missing/ambiguous Hanzi and long term negative tests. The wire exporter receives R07.10 fixture rows; Python compares actual Java wire keys to the original Java oracle. Live Elasticsearch tests strict mapping, _analyze simplified/traditional CJK bigrams and one-character token, keyword preservation of Hanzi/Pinyin/VI, multi-topic membership, wrong schema/rank/normalizer/level/release/digest isolation, exact count and ordered rank/page parity, bounded result window, complete bulk responses. Runs 504/10K/50K using same synthetic fixture and prior 1/20-reader bounded benchmark. Artifact contains exact source SHA and fixture hash. Screening verdict only; merge remains HOLD. No tests claimed passed before CI completes.

Run locally after starting the disposable R07.10 container (same image, loopback port, cluster guard):
```
python scripts/r0711/verify.py --words 504 --output target/r0711/504.json
python scripts/r0711/verify.py --words 10000 --output target/r0711/10000.json
python scripts/r0711/verify.py --words 50000 --output target/r0711/50000.json
```

## Explicitly deferred
Live DB export/visibility, release transaction/outbox, readiness manifest and reindex worker, global dedup/exact count, API hydration, deep arbitrary offset beyond 10K, stale/revoked index recovery, resource sizing and full matched end-to-end NFR, Redis, security and deployment. No DB migration, no external runtime dependency, no production traffic change. R07.12 requires successful mapping/parity evidence and technical review.

References:
- https://www.elastic.co/guide/en/elasticsearch/reference/8.19/keyword.html
- https://www.elastic.co/guide/en/elasticsearch/reference/8.19/analysis-lang-analyzer.html
- https://www.elastic.co/guide/en/elasticsearch/reference/8.19/multi-fields.html
