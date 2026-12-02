# Task 05.03–05.05 — local upload smoke test

Only four upload routes are live. Local/test only, active ADMIN only, storage
explicitly enabled. No real audio upload or word association in this test.

## Docker Compose (Windows PowerShell, repository root)

Keep existing deploy/.env and existing PostgreSQL credentials. Do not reset
volumes. Set IDENTITY_ENABLED=true and MEDIA_STORAGE_ENABLED=true in
deploy/.env; retain valid identity OTP/JWT secrets. If identity is not set up
yet, follow docs/sprint/CONTENT_MANAGEMENT_TEST_GUIDE.md for an ADMIN account.
Do not copy over an existing .env.

```powershell
docker compose --env-file deploy/.env -f deploy/docker-compose.yml up -d --build backend
docker compose --env-file deploy/.env -f deploy/docker-compose.yml logs --tail=80 backend
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
python data-pipeline/scripts/smoke_media_upload.py
```

Enter your existing local ADMIN email and password at the prompts. The script
uses only Python standard library, loopback, and a generated PNG. It makes
a synthetic asset and upload row, leaves the asset pending review/rights,
and prints IDs. No credentials stored. For a non-default backend port use
--port PORT. Do not use a production or shared database.

Local media persists in the private Docker named volume media-data mounted
at /app/private-data/media. Existing 504 files under data-pipeline/data/media
are not copied or modified. Never run docker compose down -v unless deliberately
discarding local DB and media. For a directly launched backend, set environment
MEDIA_STORAGE_ENABLED=true and MEDIA_STORAGE_ROOT to a private writable
absolute directory, e.g. D:\\Lao-Ban-Learning\\backend\\private-data\\media.
Keep the database and corresponding media volume together when backing up.

## Recovery and validation boundaries

Initialize -> stage -> complete. Same actor/key + declaration replays;
changed metadata is a conflict. Incorrect bytes return 422 without advancing
state; retry valid bytes before expiry. UPLOADED retries can recreate missing
staging; if final bytes exist after database rollback, completion verifies and
reuses them. COMPLETED replay returns the same asset. GET marks expired uploads;
terminal staging cleanup after commit is best effort and retried on GET/replay.
No background expiry scheduler or garbage collection yet. A corrupt existing
file is never overwritten automatically; an operator must investigate.

PNG/JPEG use ImageIO decoding with 4096px/16M pixel cap. MP3 checks Layer III
frame structure (including ID3 tags, not all possible tag layouts); WebP
checks RIFF and still-image headers (not entropy decoding). Stroke JSON
checks strokes/medians shape, not SVG path semantics or character identity.
These are bounded content checks, not full decoder validation, language
review, licensing or audio normalization. Animated WebP unsupported.
No public preview or media association until later subtasks.
