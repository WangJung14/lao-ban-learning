# Task 06 milestone 1 — offline validation and read-only plan

Run from data-pipeline with existing .venv. No backend restart is required
for offline validation; FFmpeg and ffprobe must be on PATH. No TTS model,
audio regeneration or database write is required.

PowerShell:

```powershell
cd D:\Lao-Ban-Learning
git fetch origin
git switch feature/hybrid-audio-import
git pull --ff-only origin feature/hybrid-audio-import
cd data-pipeline
New-Item -ItemType Directory -Force .pipeline/reports | Out-Null
python -m laoban_pipeline media hybrid validate --prepared data/processed/hsk1.json --manifest data/media/native-hsk1-hybrid/manifest.json --id-mode raw --output .pipeline/reports/hybrid-validation-01
```

Use raw ID mode for manifest generated from raw Hanzii JSON. If manifest
was generated from prepared-1 via read_requests, use hashed instead.
Do not switch modes to conceal mismatches. Inspect validation.json.
Output must be a new directory with existing parent; choose a fresh suffix
for repeat runs. Expected 504 valid audio, 461 Native, 43 TTS only if the
local data really matches. Exit 1 on any validation error. Technical MP3
decode is not pronunciation approval. Original files are never modified.

If vocabulary has not been imported, stop after offline validation. Do not
run CREATE_ONLY import again if a previous successful run already exists.
Once the vocabulary import is completed with permission, export mappings
using the original run ID and ADMIN:

```powershell
python -m laoban_pipeline source-map --run-id "<vocabulary-run-uuid>"
```

With backend running in IntelliJ and media enabled, replace placeholders:

```powershell
python -m laoban_pipeline media hybrid plan --prepared data/processed/hsk1.json --manifest data/media/native-hsk1-hybrid/manifest.json --id-mode raw --mappings ".pipeline/reports/<vocabulary-run-uuid>/source-mappings.json" --source hanzii-hsk1 --level-id "<level-uuid>" --draft-id "<draft-uuid>" --output .pipeline/reports/hybrid-plan-01
```

Use the actual source namespace from the vocabulary import. ADMIN
credentials are prompted privately. Plan does full offline validation
again, verifies export digests, checks authoritative mapping and original
import job, then reads current draft word. It is a read-only business
snapshot (authentication can rotate session tokens); no media upload,
review, association, checkpoint creation or content write. A conflict
must be investigated rather than repaired by guessing. The eventual
importer must revalidate all identities at write time. Plan does not
prove rights or physical backend storage.

Run synthetic regression:
```powershell
python -m ruff check .
python -m ruff format --check .
python -m unittest discover -s tests -v
```
No raw data or report output may be committed. Do not run real ingestion
until Task 06 upload, review and association stages are implemented and accepted.
