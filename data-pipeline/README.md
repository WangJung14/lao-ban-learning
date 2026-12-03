# Lao Ban Data Import Pipeline

Python 3.11+. Local/test only. No publishing, no direct DB writes.
Use synthetic or authorized source data; do not commit private datasets,
checkpoint, credentials, reports or audio. Raw JSON must be an array of objects
with id, hanzi, pinyin, meaning_vi and optional meaning_en. Source IDs are sent in new imports; checkpoints remain local.

## Source identity mapping (Task 03)

New imports preserve each prepared source ID in the optional `sourceId` field.
Use one stable `--source` namespace per ID namespace (for a list whose IDs are
local to HSK1, e.g. `hanzii-hsk1`; do not assume IDs are global). IDs are
case-sensitive strings; leading zeros are preserved. CREATE_ONLY rejects
already mapped IDs. Resume the original run rather than start a new import.
No automatic update, merge, legacy backfill or dedup across namespaces.

After a successful authorized local import, export mappings without writing
to the backend:

```powershell
python -m laoban_pipeline source-map --run-id RUN_UUID
```

The report is saved under `.pipeline/reports/RUN_UUID/source-mappings.json`.
It verifies the original job, source IDs, row numbers, Hanzi and Pinyin
against the checkpoint, and records original revision and backend word UUID.
Do not use old jobs without source IDs; reconcile explicitly instead.
Do not commit the report or private dataset.

## Install (Windows PowerShell)
```powershell
cd data-pipeline
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -e ".[dev]"
python -m ruff check .
python -m ruff format --check .
python -m unittest discover -s tests -v
```

## Prepare and validate offline
Place the dataset in the ignored data/raw/ directory. Optional topic assignments
JSON maps source IDs to reviewed topic code arrays (including empty arrays).
Unassigned rows produce warnings; no invented readings, translations or topics.
```powershell
python -m laoban_pipeline prepare --input data/raw/hsk1.json --output data/processed/hsk1.json
python -m laoban_pipeline validate data/processed/hsk1.json
```
Review data/processed/hsk1-reports/quality.json, quality.csv and characters.json.
Prepare does not edit the source. Fix source or mapping and re-prepare if errors.

## Import
Start existing Backend local profile with IDENTITY_ENABLED=true, PostgreSQL and
Mailpit. Register/verify an operator, grant ADMIN through SQL as documented in
docs/sprint/CONTENT_MANAGEMENT_TEST_GUIDE.md. Create curriculum, level and topics
through Admin APIs, obtain levelId and draftId. No new backend configuration.
Replace UUID placeholders below. First use a disposable synthetic dataset.
```powershell
python -m laoban_pipeline import --input data/processed/hsk1.json --level-id LEVEL_UUID --draft-id DRAFT_UUID --source synthetic-demo --license-reference internal-demo --dry-run
python -m laoban_pipeline import --input data/processed/hsk1.json --level-id LEVEL_UUID --draft-id DRAFT_UUID --source synthetic-demo --license-reference internal-demo --confirm-license
```
Dry-run is offline; real topic IDs/duplicates/draft checked by backend on import.
Only confirm-license when permitted to use the dataset. Source reference is not
proof of a license. Do not import unapproved Hanzii data.
Credentials are prompted or read from LAOBAN_ADMIN_EMAIL/LAOBAN_ADMIN_PASSWORD
and never persisted. Do not put credentials in command arguments or Git.
Only loopback origin allowed. Review each batch and type APPLY; --yes approves
only warning-free batches. No publish. Backend may reject a changed draft.
Checkpoint SQLite stores exact payloads, source row maps and UUID keys before
submission. Record the run ID. Status is the local snapshot, resume reconciles
server state; do not start a fresh run after an uncertain request.
```powershell
python -m laoban_pipeline status --run-id RUN_UUID
python -m laoban_pipeline resume --run-id RUN_UUID
```
Explicit --retry-failed on resume requests a retry only with operator approval;
backend enforces current draft version and attempt limit. Completed batches are
not replayed. Batches execute sequentially, atomic per batch, not across entire
dataset. Checkpoint remains private; do not remove it while a job is unresolved.
Current scope: CREATE_ONLY, no source-ID upserts, no media/character
creation or publish. Character report is an extraction inventory only.

## Real backend CI smoke
The backend job runs its existing Maven verify first, then starts an isolated
PostgreSQL container and the verified backend jar, seeds only a disposable ADMIN
fixture, and runs a two-batch CLI import and resume with synthetic data. It checks
real topic links, committed count, source mapping export, audit and public draft isolation. No user DB.

## Mandarin TTS benchmark (BE-07.09, experimental)
Use Python 3.11 or 3.12 for optional AI dependencies. Install FFmpeg with
libmp3lame and ensure ffmpeg is on PATH. On Windows, follow the upstream
Kokoro/Misaki installation requirements; WSL2 is an alternative if native
dependencies fail. No AI dependencies are needed for ordinary JSON import.

```powershell
python -m pip install -e ".[dev,tts]"
python -m laoban_pipeline media setup-model --provider kokoro --voice zf_001 --device cpu
python -m laoban_pipeline media generate-audio --input tests/fixtures/mandarin_tts_spike.json --output data/media/spike-zf001 --device cpu --confirm-license
python -m laoban_pipeline media validate-audio --input data/media/spike-zf001
```

The setup downloads pinned model/config/voice assets; generation uses the
cached assets. CPU is the default; CUDA requires compatible PyTorch.
Generation writes a directory with clips/, manifest.json and a SQLite cache.
Repeat the same generation command to resume; checksum-valid files are reused.
Use distinct output directories for different benchmark configurations.
For a single clip, use --text "学习" --pinyin "xué xí" instead of --input;
--output remains a directory. Expected Pinyin is review metadata unless
explicit v1.1 model phonemes are supplied. Neither auto G2P nor explicit
phonemes certify actual pronunciation. Model and voice are candidates.
All clips are pending human review. No automatic approval, upload or publish.
Technical validation and ordinary CI do not benchmark Kokoro; run real
generation locally and record the results using docs/MANDARIN_TTS_SPIKE.md.
