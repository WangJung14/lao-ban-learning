# Task 03 — source identity mapping

Scope: local/test, CREATE_ONLY import, no media upload, no real data import
in GitHub Actions, no public catalog changes.

- V16 adds immutable word_source_mappings keyed by source_name + source_id.
  The namespace is the existing normalized source.name; choose it once.
  If source IDs are list-specific, use a list-specific namespace, not a
  provider-wide name. Never reuse a namespace for unrelated datasets.
- An optional per-row sourceId string preserves leading zeros. Allowed:
  ASCII alphanumeric first, then alphanumeric, dot, underscore, colon or
  hyphen, max 128. Existing clients omitting sourceId still import as before.
- Mappings point to the generated word UUID and original imported revision,
  with import job/row provenance and composite foreign keys. Content edits
  cannot remap identity. The import transaction commits both or neither.
- Duplicate ID in a batch or existing mapping is a validation error.
  Concurrent imports are protected by the database primary key and rollback.
  Retrying the identical request with its original idempotency key returns
  the existing job. A fresh CREATE_ONLY request is rejected, not an upsert.
  No automatic cross-source entity merge, legacy backfill or reassignment.
- ADMIN-only read endpoints:
  GET /api/v1/admin/imports/source-mappings?sourceName=...&sourceId=...
  GET /api/v1/admin/imports/{id}/mappings (completed job; up to 1000 rows)
  Responses include original Hanzi/Pinyin, UUID, revision, and job/row.
- Python source-map exports a checksum-bound checkpoint report after successful
  import; verifies each returned mapping against its original payload and
  rejects partial or mismatched results. This is the input for future audio
  association; current Task 03 does not write media tables.

Do not import actual third-party datasets until permission is established.
No topic assignment is required for this stage. Do not commit raw or generated
data. Tests use synthetic records; legacy clients remain covered by existing
import tests. Migration compatibility test now expects V16.
