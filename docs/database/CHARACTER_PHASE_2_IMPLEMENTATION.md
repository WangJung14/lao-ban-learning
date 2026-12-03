# Task 07 Phase 2 — Character API and stroke validation

- GET /api/v1/admin/characters/lookup?hanzi=学&hanzi=习: exact latest identities, 1–100 unique Han code points; missing omitted.
- GET /api/v1/admin/characters/{id}?revisionNo=1: immutable historical revision.
- PUT /api/v1/admin/words/{id}/characters: optional expectedCharacterRevisionNo per entry, required by future pipeline policy; old clients still resolve latest. Locks distinct character identities in UUID order; canonical reading and ordered links; current-version identical links no-op.
- Stroke association requires approved linkable asset with provenance object containing exact hanzi and sourceVersion equal to strokeVersion. Character metadata strokeCount must be known. Stored bytes are bounded, checked against SHA-256, parsed again, and counted before the new revision commits. Invalid target, version, count or corrupt bytes aborts transaction.
- SVG path profile validates commands and parameter groups, bounded finite numbers, medians and radical indexes. This is structural validation, not proof that the source glyph is correct. Real dataset compatibility, source authenticity and linguistic quality require Phase 3/4 evidence.
- Existing published revisions are not rewritten. No schema migration or public catalog changes. Historical DB insert invariant review remains a separate concern; no direct SQL writes by pipeline.
- Synthetic fixtures use artificial paths and counts; they are not real stroke assets. Do not use for study.
