# Task 08.01 — System design

Status: proposed detailed design; no deployed endpoints. See [requirements](../sprint/TASK_08_BUSINESS_REQUIREMENTS.md), [release design](../database/CATALOG_RELEASE_DESIGN.md), [search design](../database/DICTIONARY_SEARCH_DESIGN.md), [draft contract](../../contracts/drafts/dictionary.openapi.json).

## Architecture
Java 21 / Spring Boot modular monolith / JdbcTemplate / PostgreSQL; no JPA rewrite. Follow existing API -> application.port.in -> application.service -> application.port.out -> infrastructure. Domain pure Java. API controllers depend on interfaces; cross-module communication through narrow application ports, not implementation classes or repository sharing in controllers.

```mermaid
flowchart TD
  G[Guest / USER] --> C[Catalog query API]
  A[ADMIN] --> R[Release management API]
  P[Pipeline] --> D[Existing content and media admin]
  C --> Q[Catalog query services]
  Q --> S[Published projection]
  Q --> M[Public media delivery port]
  R --> V[Release validation and transaction service]
  V --> D
  V --> S
  S --> DB[(PostgreSQL)]
  M --> DB
  M --> F[MediaStorage adapter]
  D --> DB
  D --> F
```

Logical components, not mandatory new top-level modules: catalog query and search remain catalog; publication orchestration belongs content/release boundary; media eligibility in media application policy with catalog reachability port. Shared normalizer is a pure utility or explicit domain service; no dependency cycle. Prefer use-case interfaces CatalogService, DictionarySearchService, PublicCharacterService, ReleaseValidationService, ReleaseCommandService, PublicMediaService. Names provisional. All SQL uses bound parameters. Publication transaction in application layer; read snapshot repeatable-read. Preserve ArchUnit tests and four CI jobs.

## Read contracts
- Extend existing /levels, /levels/{id}, /topics, /words, /words/{id} additively. /words/{id} includes revision, release ID/version, traditional nullable, notes, partOfSpeech array (actual stored codes), examples ordered by position, ordered links, audio array/default flag, images. Optional values explicit null/[]; no fabricated values.
- Character list/detail/reverse and combined /search are new; separate /words/{id}/characters not necessary for MVP; stroke returned as descriptor in character detail, bytes through common media route. No duplicate endpoint just for convenience. Related-word semantic recommendation deferred; reverse dictionary is exact identity linkage.
- Word links include characterId, characterRevisionNo, position (zero-based Unicode code-point index), hanzi, reading, meaningVi for matched reading and character detail context releaseId from parent. Preserve repeated positions, source Pinyin, erhua r; no automatic tone sandhi.
- Detail and search fields are published-safe: no actor IDs, review evidence, storage key, rights reason, internal source references or draft UUID.
- Errors use RFC 9457 application/problem+json with stable code on new operations; 400 malformed input, 401/403 auth, 404 scope/unavailable, 409 stale/state conflict, 422 validation blocker, 503 storage temporarily unavailable. Legacy routes retain existing status behavior. No stack traces or private path.

## Media delivery
GET /api/v1/media/{assetId}/content supports GET only in MVP, full bounded binary (MP3, images, Hanzi Writer JSON); no Range/206 guarantee until measured client need, clients may download full file. Existing max sizes apply (audio 2 MiB, image 5 MiB, stroke 512 KiB). UUID resolves asset/object through authorized join to active visible release with exact word/character revision; require READY, APPROVED, CLEARED; recheck before conditional GET; no generic static directory, direct R2 URL, path parameter or admin preview reuse. Return 404 for unknown, restricted, draft-only, archived, non-cleared; 503 for otherwise eligible object read failure. Strong ETag from exact bytes SHA-256; Cache-Control: private, no-cache (must revalidate before reuse), X-Content-Type-Options: nosniff; 304 only after eligibility and object availability check. No promise to recall downloaded content. Content metadata exposes relative url, format, sha256, sizeBytes, sourceType, reading/locale/default when relevant; no external origin secrets. Storage adapter only local for 08A; production media disabled until production adapter/security gate. Real data remains private until rights verified. No permissive local guest bypass; use synthetic authorized fixtures and existing ADMIN private preview. Do not silently substitute TTS for unavailable native audio; only existing eligible default; available alternatives explicit.

## Security and operational boundaries
Explicit allowlist of public GET paths in both security chains, no wildcard admin access. Admin release routes local/test active ADMIN only until production identity policy approved. Validate UUID and bounds, no unsafe regex/raw SQL, restrict payload sizes, avoid exposing private logs. Existing login limit issue recorded in 08.07; improvements must preserve abuse protections; no blanket bypass. Use structured counts/latency/error metrics without raw search logs or credentials. API base /api/v1, UUID, UTC timestamps, camelCase. Avoid leaking release state via media denial differences; 404 default. Recheck rights for public text visibility as well as media.

## Performance plan (08.07)
Measure baseline on fixed hardware/PostgreSQL version, warm and cold cache, representative 504-word and synthetic 10k/50k datasets; 1 and 20 concurrent readers, 30s warmup + 120s steady per scenario, record p50/p95/p99, error rate, SQL count/EXPLAIN and payload bytes. Proposed targets warm 20 concurrent p95 search <=200ms, word/character detail <=150ms, media metadata <=150ms; non-2xx unexpected <1%; report actual rather than assert. Initial query budgets <=5 SQL statements for search/list, <=8 for detail regardless of link count, <=5 for reverse, <=3 for media authorization/metadata (excluding storage). Tune via batch joins and indexed projection; no Redis/ES/Kafka.
Task07 QA estimate ~11,573 sequential full-verifier requests (not measured); instrument HTTP count/wall-time, batch exact lookups in chunks <=100, preserve drift detection, byte verification, no-op/revision checks. Compare baseline and optimized results; target 30% fewer requests subject to evidence, not at expense of safety. Refresh/session reuse optional if secure (no persisted plaintext credentials, loopback scope, expiry/revocation), distinct error semantics tested; 429 change separate compatibility review. Do not weaken verifier or change old checkpoints.

## Offline readiness (08.07 design only)
Future package manifest schemaVersion=1, packageId, levelId, releaseId, contentVersion, contentDigest, createdAt, counts {words,characters,links}, entries [{path,format,sizeBytes,sha256}]. Sorted deterministic files words.json, characters.json, links.json, taxonomy.json, media manifest; assets optional depending on explicit offline distribution rights; no archive path traversal, no credentials. Full snapshot before delta. Canonical manifest integrity, byte checksum, limits and atomic SQLite install with rollback to prior verified package; user progress stored separately, stable IDs, never overwrite FSRS. Download API, package generation/signing, delta/SQLite implementation deferred to 08B. Package offline rights stronger than stream-only rights; define revocation/expiration limitations before distribution. No package routes in 08A OpenAPI.

## Implementation boundaries
08.02 migrations/rights/seal/validation/publish/rollback + admin/public release info; 08.03 existing word contract extension; 08.04 character; 08.05 ranking; 08.06 media serving; 08.07 measured tuning and offline contract; 08.08 final QA. Later runtime steps promote only implemented operations from draft to live OpenAPI/Postman; no controller parity claims for draft. Keep all user data local. New source artifacts and real acceptance evidence private.
