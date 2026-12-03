# BE-07 — Task 04: physical media design

Approved scope: local storage, no binary data in PostgreSQL, no audio
normalization, no cloud, no new HTTP endpoints in Task 04. Existing V1–V16
are not edited. PostgreSQL 17 is the supported database.

## Physical ERD

```mermaid
erDiagram
    MEDIA_OBJECTS ||--o{ MEDIA_ASSETS : stores
    MEDIA_ASSETS o|--o{ MEDIA_UPLOADS : finalizes
    MEDIA_ASSETS ||--o{ WORD_REVISION_MEDIA : linked
    MEDIA_ASSETS ||--o{ CHARACTER_REVISION_MEDIA : linked
    WORD_REVISIONS ||--o{ WORD_REVISION_MEDIA : owns
    CHARACTER_REVISIONS ||--o{ CHARACTER_REVISION_MEDIA : owns
```

| Table | Identity and important constraints |
|---|---|
| media_objects | UUID PK; UNIQUE(format,sha256); generated type and key; size bounded by format; immutable and no delete. LOCAL only. |
| media_assets | UUID PK; composite FK(object_id,media_type); source type, provider, source reference, license reference, JSON object provenance, created actor/time; independent assets can share bytes without combining rights. |
| media_uploads | UUID PK; UNIQUE(created_by,idempotency_key); immutable declared format/size/hash, creation and expiry; state timestamps, failure code, finalized asset FK; optional asset only for COMPLETED. |
| word_revision_media | Composite FK(word_id,revision_no); typed asset FK; AUDIO has exact Pinyin, locale, default flag; IMAGE has position and alt text. Unique asset per revision, one default audio and one image per position. |
| character_revision_media | Composite FK(character_id,revision_no); typed asset FK; AUDIO reading must exist in the revision, locale and default flag; STROKE_DATA has format version. One default per exact reading, one stroke asset per revision. |

All IDs are backend-generated UUIDs. Identity user FKs cover creator and
decision actors. Index reference lookups, upload expiry and asset state.
Type/format: MP3 -> AUDIO (2 MiB); PNG/JPEG/WEBP -> IMAGE (5 MiB);
HANZI_WRITER_JSON -> STROKE_DATA (512 KiB). Storage keys match StorageKey:
audio|images|strokes / first two lowercase SHA-256 characters / digest.extension.
No absolute path, URL, or original filename is accepted as storage identity.

## Upload lifecycle

INITIATED -> UPLOADED -> COMPLETED. INITIATED/UPLOADED may transition to
FAILED or EXPIRED. Terminal states cannot change. Expiration is enforced on
progression; EXPIRED is only possible after expiry. Replaying a completed
request returns its existing asset without updating the row.
UPLOADED means bytes staged and verified; COMPLETED means verified bytes
durably stored, object and asset registered. Completion must match declared
format/hash/size and a READY asset. State, timestamps and FK constraints
are enforced in SQL; future service must validate actual bytes and use
server time, row locks and transaction boundaries. The staging key is derived
from the upload UUID, not supplied by clients. Task 05 must implement
staging and recovery for filesystem/DB failures; never delete a finalized
file as compensation for a failed DB transaction.

## Asset lifecycle and provenance

New asset: READY + PENDING_REVIEW + PENDING rights. READY refers to storage
readiness, not pronunciation or legal approval. Review APPROVED/REJECTED
and rights CLEARED/RESTRICTED require independent actor/time/reason.
An active asset may be re-reviewed or have rights revoked; changes must be
audited by the application. ARCHIVED is terminal with actor/time; existing
historical links remain. No automatic file deletion. The asset identity,
source metadata and byte object are immutable. NATIVE/TTS apply to AUDIO;
EXTERNAL/MANUAL also cover images and stroke JSON. Keep provider-specific
model version, voice, original URL, license/attribution etc. in provenance,
without inventing metadata. A rights decision is for the intended use and
does not automatically authorize public publication.

## Immutable revision assembly

V17 adds a nullable transaction marker to both revision tables, populated
by a BEFORE INSERT trigger using the PostgreSQL top-level transaction ID
(pg_current_xact_id, xid8). Existing revisions have NULL and are sealed.
New links are accepted only in the same transaction as the parent revision
insert. This prevents late INSERT as well as UPDATE/DELETE on links,
without backfilling or reopening old releases. Task 05 must assemble a new
revision, copy only eligible unchanged links, insert new links, and advance
the managed draft pointer in one transaction. A new association requires
READY/APPROVED with rights other than RESTRICTED under an asset row lock (V19). Word audio matches the
revision's exact Pinyin; character audio matches a listed reading. This
is a structural guard, not verification that the recording sounds correct.
No automatic reuse merely because characters or bytes match.

Revision rules: changing only meaning may copy still-appropriate audio;
changing Hanzi/Pinyin must re-evaluate links. Character linking, content
updates and restore must carry forward eligible media explicitly; restore
creates a new revision and never resurrects revoked/archived assets.
Source mappings remain pinned to the originally imported revision; Task 06
resolves the current draft and compares source ID/Hanzi/Pinyin before
assembling a new revision. No mutation of the original mapping. Task 05
must integrate all existing revision assembly paths before exposing
media association APIs. Published snapshots never gain new links.

## Implementation boundary

Task 04: migration, SQL guards, framework-free domain rules, migration and
negative tests. Database cannot verify actual bytes, rights evidence,
semantic suitability, user role or file existence. No API/write services,
no upload, no publication, no coverage calculation yet. Task 05 supplies
ADMIN authorization, transactional audit, actual content parsing, upload
reconciliation, media repository, preview and revision assembly. Task 06
imports the existing local hybrid manifest via authorized admin APIs.
OpenAPI and Postman are updated when those endpoints actually exist.
No real source data or audio in Git. No changes to mobile/admin UI.
