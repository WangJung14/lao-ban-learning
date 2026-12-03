# Task 07 — Offline character source and stroke workflow

Phase 1: prepared-1 input -> extraction report -> local source index -> enrichment/review report. No network calls inside CLI, no backend write, no stroke file upload. Sources acquired explicitly by operator and kept outside Git. SHA-256 and source version record observed input, not license clearance. Reports are private and new output directories only.

## Source formats
- Make Me a Hanzi dictionary.txt (JSONL character, pinyin array, radical, optional English definition); https://github.com/skishore/makemeahanzi and COPYING. Not a Vietnamese dictionary.
- Unihan extracted UTF-8 TSV files: kMandarin, kTraditionalVariant, kTotalStrokes, kVietnamese (Sino-Vietnamese readings, NOT meanings), kRSUnicode (radical-stroke notation, NOT a glyph). Pass the relevant files from one pinned Unicode release. https://www.unicode.org/reports/tr38/
- Hanzi Writer Data local data directory, one exact Han filename + .json; https://github.com/chanind/hanzi-writer-data. Stroke count and digest are candidate evidence only, not final stroke validation. Upstream data license differs from library license; inspect COPYING/license before distribution.
- Optional curated Vietnamese JSON mapping keyed by Han: meaningVi, readings [{pinyin,meaningVi}]. Operator supplies version and reference; not independently verified. Missing reading-specific gloss is a review blocker. Never substitute English or kVietnamese as meaningVi.

## Merge policy
Keep candidate readings from both sources, retain source-specific raw values and provenance, do not collapse ambiguous traditional variants. Different stroke counts or disjoint Mandarin readings are conflicts; overlapping reading sets are not proof of completeness. Multiple readings and every contextual occurrence require review. Missing core fields or stroke evidence remain visible. Technical candidate matching does not constitute quality approval. Every report records all extracted characters including missing/conflicting cases. Do not hardcode HSK1 size.
07.07 will validate complete stroke schema, SVG path grammar, finite coordinates, medians and bounded size; Phase 1 checks only basic structure/count and reports candidate digest. Later upload uses existing Media API and explicit review, immutable object and source reference. Never infer identity from stroke count. Separate checkpoint from Task 06; write intent before mutation, reconcile uncertain responses. Real import only after QA.

## Operational constraints
Local explicit inputs and reports only, no auto downloads or license fabrication. No generated dataset or actual source files committed. Review actual HSK1 report on Windows before claiming coverage. Source SHA/version mismatch between extraction/index/enrichment requires regeneration in a new directory. Future import consumes reviewed evidence, not Phase 1 report directly.
