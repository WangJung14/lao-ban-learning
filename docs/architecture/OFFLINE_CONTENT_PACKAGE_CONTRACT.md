# Task 08.07 — offline package contract (design only)

Runtime package builder/download/delta/SQLite activation are deliberately deferred to 08B.
Schema: [content-package-manifest.schema.json](../../contracts/schemas/content-package-manifest.schema.json).
A client must not assume a manifest or download endpoint exists.

- One exact active sealed release; stable level/word/character IDs, pinned revisions, ordered links, frozen taxonomy.
- Canonical UTF-8 JSON, sorted keys and deterministic ID/position array order; files words.json, characters.json, links.json, taxonomy.json, media-manifest.json each exactly once. No extra file types. Manifest entries lexicographically sorted; duplicate paths rejected by semantic validation (JSON Schema alone cannot enforce unique property values).
- SHA-256 and byte length for every entry; total uncompressed size bounded before extraction (proposed 500 MiB), reject absolute paths, traversal, symlinks, duplicate entries, excess length or inconsistent counts/IDs. Cross-check all links and exact revision references.
- Rights gate: text attestation for exact content digest and separate offline authorization, every packaged media asset independently permitted offline; no PENDING/RESTRICTED. Stream clearance alone is not proof of offline rights. Do not package or upload real HSK1 until evidence confirmed.
- Mobile staging database then transactional activation; preserve previous verified package on failure and keep learner/FSRS tables separate. Signed manifest, key rotation and revocation policy required before production distribution. Already downloaded bytes cannot be remotely recalled with certainty.
- Package version and schema version separate. Start with full snapshot; delta and download resumability future. No production distribution claim.
