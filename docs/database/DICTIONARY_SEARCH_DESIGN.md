# Task 08.01 — Dictionary search design

Baseline: CatalogSearch and SearchNormalizer, JdbcCatalogRepository, published_catalog_words. Existing search literal strpos over normalized fields, UUID order; pinyin normalizer strips all marks including diaeresis, so ü/u collide; no recorded traditional field in public view. Preserve old data and immutable revisions; do not rewrite search columns in place.

## Query semantics
Public /words retains empty keyword list and existing response envelope. /characters supports empty list; /search requires nonblank keyword and type WORD|CHARACTER|ALL (default ALL). Filter by levelId and topicId; topic filter character candidates via exact word membership in selected release. Both filters intersect. Optional releaseId scopes all candidate rows; nonactive/unknown scope 404, filter UUID unknown returns empty, malformed UUID 400. Incompatible valid scope/filter returns empty. Bounds page 0..10000, size 1..100, keyword <=100 code points and <=100 UTF-16 code units (legacy bound), reject control chars and nonblank normalization to empty; trim outer whitespace. SQL parameters only, literal %, _ and quotes, no regex user input; escaped LIKE or strpos. Empty /words /characters order stable ID; no arbitrary score for browse.

## Normalization
- Hanzi: NFC, preserve actual code points, literal matching; index recorded traditional only (word-level traditional field and single-Han character traditional). No auto-concatenation of per-character traditional, no inferred many-to-many variants. Existing notes may mention variants but not indexed as structured forms. Missing traditional means unavailable. No NFKC or automatic conversion that changes identity.
- Vietnamese: NFC then lowercase Locale.ROOT, accent fold NFD marks, đ -> d, collapse internal whitespace. Keep original display. Compare exact/prefix/contains. Do not use Vietnamese normalization for Pinyin.
- Pinyin: NFC/case fold; normalize u: and v to ü, retain diaeresis identity while extracting tone marks (macron/acute/caron/grave). Plain key strips tone marks only and removes spaces/apostrophes, preserves ü. For marked and digit forms, derive tone-aware key with syllable boundaries using deterministic finite legal syllable inventory and reviewed contextual links when available; neutral 0/5 equivalent; digit must follow valid syllable and be 0..5. Numbered input recognized only if entire string parses (including separators); mixed marked+digit or ambiguous segmentation not guessed. When ambiguity prevents tone-aware key, fall back to plain literal channel without deleting arbitrary digits. Explicit tone query may still match plain with lower rank (documented recall behavior); distinguish lü from lu; lv/lǜ/lu:4 equivalent. Plain unaccented 'lü' and 'lu' distinct; optionally test alias later, no implicit u/ü fold in new engine. Erhua: suffix r joined to preceding syllable in word Pinyin; character reading r not a normal syllable; do not force independent syllable or alter stored readings. Keep lexical tone sandhi separate from surface pronunciation.
- Current word normalized fields immutable and historical; create release-scoped derived search projection keyed by release + word/character ID/revision with normalizerVersion, rebuilding atomically for new release or explicitly versioned index rebuild of existing immutable content. Derived projection must not modify source or introduce new membership. For legacy no links use source Pinyin parser with ambiguity fallback. Query/read compatibility tests cover old accent-fold results; any behavior change intentionally documented.

## Ranking v1
Compute strongest matching channel only (max, no additive double count); exact recorded Han 1000, exact tone-aware Pinyin 950, exact plain Pinyin 900, exact Vietnamese 850; Han prefix 800, tone-aware Pinyin prefix 750, plain prefix 700, Vietnamese prefix 650; Han contains 600, Pinyin contains 550, Vietnamese contains 500. Tone-aware match only when explicit tones present and exact parse; prefix checks boundary-aware tone key, plain substring fallback. Traditional exact/prefix/contains same as simplified, tie simplified first. Vietnamese meaning is general and per-reading for character; word meaningVi only (not notes or private source). For character Pinyin use any reading, excluding r from ordinary syllable interpretation; show all approved metadata readings on detail. Combined search WORD before CHARACTER on otherwise equal score; stable tie: score desc, simplified-match preference desc, type ordinal WORD then CHARACTER, canonical level order, level UUID, entity UUID. No popularity/learner tracking. Filter candidates before dedup; choose best matching row for same (type,stable id), then existing level precedence on equal match; return releaseId, revisionNo, levelId and type. Explicit release scope resolves detail to same revision. No pagination consistency guarantee across publication; each response repeatable read. Use count on dedup set, page slice after ranking. Return matchType (HANZI_EXACT, PINYIN_TONE_EXACT, PINYIN_PLAIN_EXACT, VI_EXACT, ... PREFIX/CONTAINS; contract enumerates), no raw score promise required. /words and /characters can reuse ranking internally without changing legacy word fields.

## Physical plan
Start with indexed release membership, character reverse index (character_id, character_revision_no, word_id, revision_no), projection primary key, B-tree normalized equality and prefix where planner benefits. Benchmark literal substring sequential scan at 504 and synthetic 10k/50k. Consider pg_trgm only after EXPLAIN; extension deployment privileges not assumed, short Han strings often cannot use trigrams effectively. Keep read query count bounded and avoid per-result SQL. No external search service or cache in 08A. Rebuild derived index from authoritative immutable snapshot; compare content digest and row counts; swap version in transaction, fail closed if missing/inconsistent.

## Acceptance examples (synthetic fixture, not claim actual HSK coverage)
| Query | Expected |
|---|---|
| 学习 / 學習 | same word if traditional recorded |
| xuéxí / xue xi / xue2xi2 | same word, explicit tone matches rank higher |
| lǜ / lv / lu:4 | ü reading, not silently lu |
| ma1 vs ma3 | explicit correct tone ranks higher, unmarked fallback lower |
| hoc tap / HỌC TẬP | same Vietnamese match |
| 学 | exact single-character/word above prefix above contains |
| 妈妈 | two positions retained in detail |
| 面条儿 | suffix r not separate syllable |
| % _ ' OR 1=1 -- | literal no broadened match or injection |
| 123 / malformed xue9 | no arbitrary number stripping; literal fallback |
| unknown level/topic | empty page |
| draft-only variant | invisible |
| same word across levels with conflicting revisions | result links to selected active release; explicit scope detail preserves revision |

Test deterministic ties and page boundaries, normalization Unicode composed/decomposed, uppercase, apostrophe, neutral tone 0/5, ambiguous syllables, optional traditional absent, mixed Chinese/Vietnamese text literal behavior, index rebuild and release-switch read consistency.
