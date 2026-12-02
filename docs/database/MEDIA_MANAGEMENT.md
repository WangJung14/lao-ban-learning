# BE-07 — Media management, implementation design

Baseline develop 4894bb0. Local/test only. Existing V1–V16 and frontend
remain unchanged. Storage metadata and binary data are distinct.

Task 04 supersedes the original four-table proposal below with the approved
five-table physical design in [MEDIA_PHYSICAL_DESIGN.md](MEDIA_PHYSICAL_DESIGN.md)
and migration V17. Upload/association APIs remain unimplemented.

## Historical four-table proposal (superseded by Task 04)
- media_assets: UUID, type/format, verified byte count, SHA-256, immutable
  storage key, provider, provenance source/license reference, creation actor/time,
  readiness/archive state. Unique storage object identity (format, digest);
  separate asset provenance may be needed if identical bytes have different licenses.
- media_uploads: UUID, initiating admin, declared format/size/digest, expiry,
  state, staging object key, optional finalized asset ID. Finalization idempotent;
  no asset READY until bytes verified and durable. Server creates identifiers.
- word_revision_media: FK (word_id, revision_no), FK asset_id, semantic slot
  (audio voice/locale/default or image order/alt text). Immutable after revision
  assembly. Use composite foreign keys and service/domain rules for media type.
- character_revision_media: FK (character_id, revision_no), FK asset_id,
  audio reading/voice or stroke format/version. Pin exact revisions, not mutable
  "latest" references.

The original storage-only foundation exposed no HTTP endpoints. Task 04 now
provides the metadata migration and lifecycle/assembly guards; the APIs below
remain future work.

## Storage foundation
Private local root, explicitly configured. Typed format + server-verified
SHA-256, maximum bytes by format. Stage in same target directory; verify size
and checksum before atomic no-replace publication using a hard link, clean
temporary file in finally. Concurrent writers may reuse identical verified
bytes. Reject corrupt existing bytes; never overwrite them. Storage API
does not delete finalized objects: later GC requires reference checks,
retention, coordinated cleanup and release lifecycle. NTFS/ext4 support hard
links; unsupported filesystems fail closed. Root and parent directories must
be operator-owned, private, and not writable by untrusted local processes.
No claim of defense against a privileged local filesystem attacker.
Use exact validated object key, no caller file names or arbitrary paths.

## Upcoming API contract (not implemented)
- POST /api/v1/admin/media/uploads
- PUT /api/v1/admin/media/uploads/{id}/content
- POST /api/v1/admin/media/uploads/{id}/complete
- GET /api/v1/admin/media and /{id}, /{id}/preview, /{id}/references
- POST /api/v1/admin/media/{id}/archive
- PUT /api/v1/admin/words/{id}/audio and /images
- PUT /api/v1/admin/characters/{id}/audio and /stroke-data
- GET /api/v1/admin/levels/{id}/media-coverage?draftId=...

All admin-only, no public media or publishing in BE-07. Storage validation
(size/digest) is not format validation or pronunciation approval. Upload layer
must parse actual content; TTS human review and provenance gate before linking
approved media. Use safe streaming limits, row locking, staging, reconciliation,
transactional audit, immutable content revisions and optimistic concurrency.
Do not claim feature completion until schema, OpenAPI, Postman, implementation,
upgrade and E2E tests exist.
