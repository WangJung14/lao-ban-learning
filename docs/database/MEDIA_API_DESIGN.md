# Task 05.01 — Local media API contract and persistence decisions

Baseline: develop d0ed38c, V17. This document and
[planned OpenAPI](../../contracts/drafts/media-management.openapi.json)
describe the approved scope, not implemented routes. Promote each operation
to the existing live content-management OpenAPI and Postman as its controller
is implemented; keep route parity tests and deny-by-default security.

## API decisions

- All 16 routes are local/test, active ADMIN, bearer-only, and gated by
  media.storage.enabled. Upload status/content/complete scoped to initiating
  actor; other admins receive 404. Asset reads and decisions are ADMIN-wide.
- Initial declaration requires format, sizeBytes, sha256, sourceType, provider,
  sourceReference, licenseReference, optional provenance object (default {}).
  Use typed values, exact strings (reject blank/outer whitespace/control
  characters), bounded UTF-8 JSON. Max provenance 16 KiB canonical JSON.
  No path, filename or remote URL fetch. URLs in provenance are evidence only.
- Idempotency scope (actor, key): replay same typed declaration including
  JSONB structural provenance equality returns the original upload; changed
  payload returns 409. No reset of expiry. Server expiry defaults to 1 hour
  (proposed configurable later). Staging path derived only from upload UUID.
- V18 adds immutable upload declaration JSONB and asset row_version. Legacy V17
  rows are preserved with NULL metadata, not guessed; incomplete legacy uploads
  cannot progress and must be failed/expired then recreated. New uploads require
  metadata. Completion must match declared metadata and creator as well as bytes.
- Upload staging verifies hash, length, actual format. Completing repeats
  return existing asset. Store bytes before DB completion; retry can reuse
  verified bytes, do not remove finalized files on database failure.
- Asset review, rights, archive use expectedRowVersion. Row lock and version
  predicate; independent decisions with actor/time/reason. Archive reason
  in audit log; no deletion. Never auto-approve a manifest.
- Preview uses full bounded binary stream, correct MIME, no-store and nosniff.
  No absolute path, public URL or byte-range promise. Preview may inspect pending
  review assets privately; archived assets not served.
- PUT associations replace a whole semantic slot (empty list removes).
  Word calls include draftId + expectedRevisionNo; character calls include
  expectedRevisionNo. Exact readings, unique defaults, at most 100 audio/image
  items, one stroke. Create new revision and preserve other eligible slots.
  Source mapping remains original. Task 05.07 must cover ALL revision paths.
- Coverage counts distinct words and linked character revisions from managed
  draft, eligible links only; not physical byte availability. Native/TTS default
  counts disjoint; missing/default counts derived from total. Historical
  references include all revisions, not just current or published.
- Expected errors: 400 invalid metadata; 401 no authentication; 403 role;
  404 missing/other owner's upload; 409 stale revision/state/idempotency;
  413 limit; 415 unsupported MIME; 422 invalid bytes; 503 storage failure.
  Exact error envelope and exception mapping will be aligned with existing
  backend at implementation; don't leak paths, stack traces or license secrets.

## Persistence boundary (05.02)

Application ports contain typed records, explicit lock operations and
conditional state changes; JDBC adapter maps rows and does not own business
transactions. Mutations require service-managed transactions. SQL constraints
are a second line of defense, not authorization. Lock upload before finalize;
lock asset before decisions; lock draft/owner before revision assembly.
Object insert uses ON CONFLICT DO NOTHING, then read by key and verify size.
No object UPDATE or DELETE. Separate assets preserve provenance. Use row
version for concurrent decisions. Read references with stable ordering and
pagination. Association writes only in parent revision's creating transaction.
Physical byte validation, staging, recovery, authorization, audit, HTTP and
coverage implementation belong to later subtasks, not this foundation.

## Acceptance

Contract draft parses and contains 16 operations. V18 upgrade preserves V17
rows and previous release semantics. PostgreSQL integration tests cover
declaration replay, type/size/hash mismatch, provenance mismatch, legacy
handling, object deduplication, asset decisions, revision links and references.
No real datasets or generated media; no R2; no UI changes.
