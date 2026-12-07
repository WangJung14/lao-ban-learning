# CF-03.01–08 — Shared contract remediation research candidate
2026-12-07 | HOLD — design branch only; no decision freeze, production code, migration, or feature enablement.
Parent d1d971b08558cf47a30c8b1d369ea45623cd376d; Task 08/08B integration reference 5f6b862; historical 09S.02 assets retained unchanged. New candidate in [cf03](../spikes/09S.02/cf03/). SchemaVersion 1 is an unreleased candidate, not a deployed compatibility change.

| ID | Candidate output | Acceptance remaining |
|---|---|---|
| .01 | 407 finite orthographic base candidates, explicit marked/numbered parser and 30 golden vectors | Qualified Mandarin/Vietnamese review, exact source/license, corpus coverage; no tone attestation inferred from base membership |
| .02 | Catalog v1 audio tuple + signed server attestation pins association ID, asset row version, reading role/ref/context | Rights race/real signed descriptor validation, exact SQL nullability/type/format review, bytes hash, audio pronunciation reviewer; device never derives server IDs from hash |
| .03 | Bounded typed append/update/remove commands, optimistic revision/request identity and atomic in-memory sample | Durable request receipts, transaction/review invalidation race, compatibility-record editing contract still open; validate full closure at publish, not during each batch |
| .04 | Exact research config payload, 21 decimal-string weights, explicit library/model, hash comparison | Actual upstream lock, native and upgrade, approved parameter values, digest binding to each policy record, numeric bounds review |
| .05 | Fixed UTC millisecond RFC3339 manifest, explicit bounded version tuple and capability/policy query | Full calendar/compatibility validation, entry count/digest and actual negotiation enforcement |
| .06 | Draft 2020-12 candidate, strict Unicode/canonical restricted profile and duplicate detection sample, Python/Node config digests | Complete raw JSON boundary rejection incl duplicate names in JS/Java, RFC8785 parity incl numbers, Java/TS/native independent execution, raw depth/bytes guards |
| .07 | Historical 29+11 fixtures retained, finite syllable and role/tuple checks, four kinds retained | New full CoreDefinitions closure vectors, actual reviewer-approved target/reading/rubric/bundle/audio, canonical option collision across display and answer, coverage on real data |
| .08 | Isolated CI and scope/exit register | Exact-head CI artifact, independent QA, language/security/PO signoff; no GO yet |

## Decisions proposed, not approved
- No catalog v1 edits. Audio tuple is a provisional word MP3 subset, all fields exactly from JdbcOfflinePackageRepository media-manifest SQL. Require exactly one row and byte integrity plus a verified descriptor-bound attestation digest. Character-reference audio and other formats are not promoted. No signature verifier or device trust implemented.
- Full candidate preserves existing policy shape except documented deltas. Typed commands max 100 and 256 KiB (candidate limits); one optimistic revision bump, replay of same request only, fail closed on stale reference, conservative whole-draft review invalidation. Model demonstrates atomic copy, not database transaction. Historical compatibility edits and card semantic version editorial semantics require explicit final policy; no silent deletion of history.
- Config decimal strings preserve exact proposed bytes without cross-language binary float serialization; adapter to library must convert and validate range and reject unsupported versions. Prior actual ts-fsrs parity is host-only. Config uses prior 09M.01 values; no change to 14-day or approved scope.
- RFC8785 reference https://www.rfc-editor.org/rfc/rfc8785.html ; restricted config canonicalization is not general JCS. NFC is a separate input policy, not JCS normalization. Keep raw payload rejection separate from parsed object validation. Python duplicate parser is a sample, not production parser.
- Inventory is independently assembled common orthographic bases; GB/T 16159-2012 metadata, university reproduction and CLI chart are evidence references, not reviewer approval. Rare spellings and all actual tones/heteronyms require review. Joined marked input must have unique parse; explicit separators are recommended. No fuzzy grading or Quiz→FSRS.
- Existing 32 MiB artifact cap, all-or-nothing media and disabled production remain. No changes to grant/lease, no signed grant issued, CF-05 still open.

## Acceptance matrix
Run `node docs/spikes/09S.02/cf03/verify.mjs` and `python docs/spikes/09S.02/cf03/verify.py` with jsonschema==4.25.1; CI compares both config hashes. Historical harness is also run. Local authoring V8 evaluated 30/30 Pinyin fixtures; CI pending, no claim of Python/Node runner execution until exact-head evidence. G-CORE/G-QUIZ/G-MEM and D0/D1 remain HOLD; no merge. Follow-up: independent language review, full revised closure, raw/canonical Java/TS/Python parity, actual package/media attestation and integration.
