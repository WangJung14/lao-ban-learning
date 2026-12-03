# Character ingestion — Task 07.06–07.09

Status: implementation; requires green CI, independent QA and real Windows acceptance.
All commands from data-pipeline. Use private local inputs; do not commit raw data, permissions, review files, credentials, reports or checkpoints.

## Safety
- Keep existing Task 04 source mapping export, 504 hybrid audio assets and Task 06 checkpoint unchanged.
- No SQL writes, no automatic approval, no database reset.
- Use distinct checkpoints under .pipeline/character-state/ for metadata, strokes and word links. Re-run the same command with the same input/decisions/checkpoint and a new report directory on interruption. Never delete a checkpoint to resolve conflict.
- Parent report/checkpoint folders must exist. Output directory must be new and outside input directories.
- First use a selected sample (5 characters, then 20–30, then full scope). For sample review files remove unselected rows. New scope requires new checkpoint. Already exact matching data is reused; differing existing links are blocked.
- All online commands authenticate an ADMIN at loopback URL and verify the active managed level/draft.
- Rights PENDING is not legal permission. Storage authorization and quality review are separate.

## Command sequence

1. Run extract, index-sources and enrich following CHARACTER_PHASE_1_GUIDE.md.
2. Use character metadata-review-template --input PREPARED --index INDEX --output NEW_REPORT.
3. Review each selected row in metadata-review-template.json; set approved=true only after checking sources, fill evidence, all metadata fields, exact readings and stroke count. No invented Vietnamese meanings. expectedRevisionNo=null allows create or exact reuse; explicit existing revision required for update. Existing character media blocks automatic metadata update.
4. Common arguments: --input PREPARED --index INDEX --metadata-review REVIEW_JSON. Use these on all following commands. Run character review-plan COMMON --output NEW_REPORT to obtain planFingerprint.
5. Create storage permissions JSON (schema below). Run character stroke-preflight COMMON --strokes HANZI_WRITER_DATA_DIR --storage-permissions PERMISSIONS --output NEW_MANIFEST_DIR. Validated bytes are copied to strokes/<sha256>.json; no network.
6. Create metadata checkpoint path and run character import-metadata COMMON --level-id LEVEL --draft-id DRAFT --checkpoint METADATA.sqlite --output NEW_REPORT.
7. Add --manifest NEW_MANIFEST_DIR/manifest.json --storage-permissions PERMISSIONS to COMMON for media commands. Run character upload-strokes COMMON --level-id LEVEL --draft-id DRAFT --checkpoint STROKES.sqlite --output NEW_REPORT.
8. Run character stroke-review-export with same media arguments/checkpoint. Review each actual asset. Submit explicit decisions with character stroke-review-apply ... --decisions DECISIONS_JSON. Decision format matches hybrid-review-decisions-1; sourceId is Han character and runId from export. No auto-approve. Expected row version must match. Review and optional rights decisions are separate slots.
9. Run character associate-strokes with same stroke checkpoint. Save associate-strokes.json; it contains pinned revisions and asset IDs.
10. Run character context-review-template with original COMMON (no media flags). For each selected word independently review all Han codepoint positions, including repeated Han and polyphonic readings. Edit context-review-template.json; remove unselected words, set approved=true only after review.
11. Run character associate-words with media COMMON, --level-id LEVEL --draft-id DRAFT --checkpoint WORD_LINKS.sqlite --output NEW_REPORT --stroke-result ASSOCIATE_STROKES_JSON --mappings TASK04_SOURCE_MAPPING --source hanzii-hsk1 --context-review CONTEXT_REVIEW_JSON.
12. Use character ingest-status --checkpoint CHECKPOINT to inspect local progress. Local snapshot is not full acceptance. Use independent verification below.

## Storage permissions schema (synthetic example; not real permission)

```json
{
  "schemaVersion": "character-stroke-storage-1",
  "planFingerprint": "<from review-plan.json>",
  "items": {
    "一": {
      "allowStorage": true,
      "sha256": "<from indexed source evidence>",
      "sourceReference": "<exact upstream reference>",
      "licenseReference": "<reviewed license reference>",
      "evidence": "<record actual permission evidence>"
    }
  }
}
```

Do not copy placeholders as approval. Manifest is revalidated against original permission file, reviewed metadata, source evidence, SHA-256 and bounded SVG/median profile before API operations. Source authenticity and actual glyph shape require human/source review.

## Asset decisions schema
```json
{
  "schemaVersion": "hybrid-review-decisions-1",
  "runId": "<from stroke-review-export>",
  "items": [
    {
      "sourceId": "一",
      "assetId": "<verified UUID>",
      "sha256": "<verified SHA256>",
      "slot": "review",
      "decision": "APPROVED",
      "expectedRowVersion": 1,
      "reason": "<actual quality review>",
      "evidence": "<actual evidence>"
    }
  ]
}
```

For rights decisions use slot rights and CLEARED or RESTRICTED, with current rowVersion after re-export. Review rejection blocks association.

## Development checks
python -m ruff check .
python -m ruff format --check .
python -m unittest discover -s tests -v

Backend mvn -B verify. No claim of full real dataset acceptance until evidence exists.

## Task 07.10 — independent acceptance verification

Keep the **original** successful Task 06 full-scope hybrid verification coverage.json from your local reports. Do not regenerate it after Character writes or edit the recorded revisions. The verifier reads the immutable historical word media at each Task 06 revision, compares the entire audio and image slot with current state, checks original hybrid asset identity/source/default flags and streams current audio bytes to validate SHA-256. Stroke bytes and exact pinned metadata/position/reading are verified independently. No checkpoint argument and no mutation of Task 06/07 checkpoints.

```powershell
python -m laoban_pipeline character verify-coverage `
  --input data/processed/hsk1.json `
  --index <source-index.json> `
  --metadata-review <reviewed-metadata.json> `
  --manifest <manifest.json> `
  --storage-permissions <permissions.json> `
  --stroke-result <associate-strokes.json> `
  --context-review <context-review.json> `
  --mappings <original-source-mappings.json> `
  --source hanzii-hsk1 `
  --level-id <level-uuid> --draft-id <draft-uuid> `
  --task06-report <original-task06-coverage.json> `
  --scope full --output .pipeline/character-reports/verify-full-01
```

Replace placeholders with actual paths/UUIDs. Parent exists and output is new. For sample use --scope sample; fullAcceptance must remain false even when all selected rows pass. Full mode derives target counts from the prepared dataset; for current HSK1 expect 300 distinct Han, 504 words, 828 positions. Read verify-coverage.json: expected/selected/verified, failures and backendCoverageAgrees. Exit 0 only if selected scope passes; exit 1 if any mismatch, incomplete full scope or validation error. Interrupted verification writes completed=false where possible. A report verifies recorded review decisions and backend integrity, not the linguistic correctness of source decisions. Run with no concurrent editorial/media changes; this is not a single DB transaction. Keep original Task06 report private; its local evidence is trusted, not cryptographically signed. No new service/migration/cache.

## Task 07.11 QA hardening

- V20 seals historical word-character links via the existing V17 assembly marker; no historical row rewrite. On local upgrade retain the database and let Flyway migrate normally.
- Character link and stroke replacement now reject an ineligible media slot that must be preserved, rather than silently dropping it. Explicit media repair remains an operator action.
- Coverage verifier compares draft row version before/after and rechecks previously verified character/asset/word revisions. It is still not a global snapshot; run in a quiescent environment.
- Metadata checkpoint records verified character UUID and revision atomically. A legacy verified metadata checkpoint without a UUID fails closed; do not delete it or invent an identity. Preserve it and reconcile manually before continuing. Task 06 checkpoint is unchanged.
- Source paths use ordinary path validation, including Windows reparse-point checks; checks are not an OS-level guarantee against concurrent path replacement.

## Independent QA follow-up (reviewed baseline 27dc14e)

- QA07-NEW-001: malformed dictionary JSON (including duplicate keys) and invalid UTF-8 in character source files fail as PipelineError; valid first-line dictionary/Unihan UTF-8 BOM handling is unchanged.
- QA07-NEW-003: stroke JSON must be strict UTF-8 without BOM in both pipeline and backend (upload and association); do not transcode or silently strip bytes from a checksum-bound manifest. Character audio/stroke replacement must preserve the other slot atomically or return conflict; resolve a restricted slot explicitly before changing another slot.
- QA07-NEW-002: DEFERRED to Task 08 performance backlog. Independent QA estimated approximately 11,573 sequential HTTP requests for full HSK1 verification (static estimate, not a measurement). Benchmark the full verifier, batch exact character lookups (up to 100), then reduce redundant reads without weakening revision/asset checks. No Redis/Elasticsearch dependency or change to verification behavior in this patch.
- These changes require targeted regression and four green CI jobs on the new HEAD before acceptance; the prior independent QA verdict applies to baseline 27dc14e, not automatically to new commits.

## Task 07.12-C — offline curation commands

`character curate-candidates --input PREPARED --index INDEX [--glossary LOCAL_GLOSSARY] --output NEW_REPORT` reconstructs the exact enrichment snapshot and fresh metadata template. It reuses single-character HSK meanings, aligns the exact source Pinyin (including neutral forms and proposed contextual erhua suffix r), and writes metadata-candidates.json, context-candidates.json and curation-summary.json. The optional private glossary uses schema character-curation-glossary-1, enrichmentFingerprint and an items object keyed by Han; entries may contain meaningVi, readings (Pinyin-to-gloss map), traditional and notes. Without the glossary, unresolved glosses remain blank and flagged. No AI service, approval or backend writes. Keep glossary and generated data outside Git.

`character prefill-context --input PREPARED --index INDEX --metadata-review APPROVED_SUBSET --candidates CONTEXT_CANDIDATES --output NEW_REPORT` regenerates a plan-bound context template and copies matching candidate readings only. It writes prefill-context.json with approvals false; unsupported readings remain blank. Review all metadata and context readings explicitly before ingestion. Erhua r is a proposed suffix representation, not a standalone syllable/audio; review before full acceptance.

Admin Web backlog: reuse PATCH /api/v1/admin/characters/{id} with expectedRevisionNo. Metadata edits create a new revision; pinned word links require explicit controlled updates. No Admin Web or backend change in this curation step.
