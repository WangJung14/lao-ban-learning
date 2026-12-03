# Task 07 Phase 1 — Windows offline runbook

Run on feature/character-stroke-management, in data-pipeline with the existing virtual environment. Keep actual datasets outside Git. No backend connection or database writes in Phase 1.

    python -m laoban_pipeline character extract --input data/processed/hsk1.json --output .pipeline/character-reports/extract-01

Download the dictionary.txt from a pinned Make Me a Hanzi checkout, extract relevant Unihan TSV files (Readings, Variants, IRGSources, RadicalStrokeCounts as available), and acquire the Hanzi Writer Data data directory from a pinned release. Record actual versions, not the example placeholders. Sources: https://github.com/skishore/makemeahanzi, https://www.unicode.org/reports/tr38/, https://github.com/chanind/hanzi-writer-data. Check upstream licenses separately.

    python -m laoban_pipeline character index-sources --input data/processed/hsk1.json --dictionary data/raw/character-sources/dictionary.txt --dictionary-version <commit> --unihan data/raw/character-sources/Unihan_Readings.txt data/raw/character-sources/Unihan_Variants.txt data/raw/character-sources/Unihan_IRGSources.txt --unihan-version <release> --strokes data/raw/character-sources/hanzi-writer-data/data --stroke-version <release> --output .pipeline/character-reports/index-01

    python -m laoban_pipeline character enrich --input data/processed/hsk1.json --index .pipeline/character-reports/index-01/source-index.json --output .pipeline/character-reports/enrich-01

Optional curated Vietnamese JSON is a mapping keyed by Han, with meaningVi and readings [{pinyin,meaningVi}]. Pass --vietnamese FILE --vietnamese-version VERSION --vietnamese-reference REFERENCE to index-sources. No Vietnamese source is bundled, no English-to-Vietnamese inference. kVietnamese is a reading, not a gloss. No claim of completeness until operator review.

Output directories must be new. inventory.json includes unique counts, every occurrence and non-Han positions. source-index.json contains pinned-version declarations and observed hashes; enrichment.json retains all candidates and missing/conflict reasons. All occurrences require contextual reading review. readyForImport is deliberately false in Phase 1. Stroke candidate checks are preliminary, not full geometry validation or approval.

    python -m ruff check .
    python -m ruff format --check .
    python -m unittest discover -s tests -v

Do not delete previous checkpoints, media, or reset the database. Phase 2 implements backend hardening; later phases implement reviewed import and verification. Actual private HSK1 source coverage must be measured locally; synthetic tests are not real-data acceptance.
