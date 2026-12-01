# Lao Ban Data Import Pipeline

Python 3.11+. Local/test only. No media or publishing, no direct DB writes.
Use synthetic or authorized source data; do not commit private datasets,
checkpoint, credentials, reports or audio. Raw JSON must be an array of objects
with id, hanzi, pinyin, meaning_vi and optional meaning_en. Source ID is local.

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
Current scope: CREATE_ONLY, no source-ID synchronization, no media/character
creation or publish. Character report is an extraction inventory only.

## Real backend CI smoke
The backend job runs its existing Maven verify first, then starts an isolated
PostgreSQL container and the verified backend jar, seeds only a disposable ADMIN
fixture, and runs a two-batch CLI import and resume with synthetic data. It checks
real topic links, committed count, audit and public draft isolation. No user DB.
