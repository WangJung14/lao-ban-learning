# Task 05.06–05.10 — local media integration UAT

Run Spring Boot directly in IntelliJ (Java 21), with Docker only for PostgreSQL
and Mailpit. Keep current DB credentials and secrets. In the existing Run
Configuration ensure SPRING_PROFILES_ACTIVE=local, IDENTITY_ENABLED=true,
MEDIA_STORAGE_ENABLED=true and MEDIA_STORAGE_ROOT points to a private writable
absolute directory (e.g. D:\\Lao-Ban-Learning\\backend\\private-data\\media).
Restart the application. No new migration after V18. Do not rebuild the backend
container, reset volumes, copy media or re-run TTS.

From repository root, with existing Python environment:

```powershell
git pull --ff-only origin feature/backend-media-integration
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
python data-pipeline/scripts/smoke_media_integration.py
```

Use the existing verified local ADMIN account. Password is prompted privately.
Script uses Python stdlib, loopback only, and creates a private synthetic
curriculum/draft/word/character plus three assets. It does write persistent
test metadata; use only a disposable local DB or accept synthetic test records.
No real dictionary entry: random rare character and artificial reading are
test placeholders, not linguistic content. The MP3 fixture tests frame structure,
not playable speech; no quality/rights claims about real audio. No publication.

Expected: PASS upload and private preview; PASS review, rights and stale
version protection; PASS word media and revision inheritance; PASS character
media and draft coverage; PASS rights revocation, restore and archive;
MEDIA INTEGRATION SMOKE PASSED. The test intentionally restricts the synthetic
audio and archives the image at the end; historical references are preserved.

All 16 planned routes are implemented; remain local/test and ADMIN only.
Word updates copy eligible media only if Hanzi/Pinyin/traditional are unchanged.
Character updates retain eligible audio for unchanged exact readings; retain
stroke only when traditional and stroke count are unchanged. Restore copies
eligible source revision media, never revoked assets. Character links pin a
revision: after character media change, re-link the word explicitly to the new
character revision if desired. Coverage counts eligible metadata, distinct
linked character revisions, not physical file availability. No public media,
no real import or topic classification, no R2. Content/media cross-module
orchestration uses existing content repository ports and a media inheritance
input port; writes remain in one transaction. Existing history is immutable.
Task 06 must reconcile source mapping to current draft revision, validate
manifest and use authorized review/rights decisions, with resume and
conflict handling. Actual audio decoding/linguistic review remains separate.

## Task 05 hardening retest

After QA, there are 18 ADMIN media operations, including GET /words/{id}/media?draftId=... and GET /characters/{id}/media, with optional revisionNo. The GET responses contain all historical links; check asset status before merging a PUT slot. For retries use the persisted current revision and compare existing media; do not blindly replace a slot. A different draft/level returns 409. The existing integration script is synthetic only.

On Windows, ensure the storage root and all ancestors are private ordinary directories (no junctions, symlinks or redirected components). The check is defense in depth, not a guarantee against hostile concurrent local filesystem mutation. Use an account with exclusive write access. Keep storage on the same volume. Do not move original audio.

Optional scheduled staging cleanup: add MEDIA_CLEANUP_ENABLED=true to the IntelliJ run configuration; default interval 60 seconds (MEDIA_CLEANUP_INTERVAL_MS). It marks expired uploads and removes known terminal staging, never final objects. It is disabled by default; orphan finalized files are retained for recovery. Inspect orphans only while backend/importer is stopped, back up first, and do not automatically delete any finalized file. Automated expiry does not impersonate an ADMIN; operational logs are separate from user audit events.

Retest requires Java 21, Maven, Docker Desktop, FFmpeg on PATH (no silent fallback), and isolated Testcontainers DB. Run mvn -B verify without removing tests. The NTFS regression must run on Windows (Linux CI skips it explicitly). Run both local smoke scripts only against a disposable local database. No R2 or real import until QA signs off.
