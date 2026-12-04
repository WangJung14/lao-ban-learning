# Task 08.01 — QA plan (planned, not executed)

Baseline develop 9aa59488. Scope 08.02–08.08; design review only now. Synthetic fixtures in Git; real HSK1 local acceptance reports private. Trace to BR IDs in [requirements](../sprint/TASK_08_BUSINESS_REQUIREMENTS.md).

| Test | BR | Setup / action | Expected |
|---|---|---|---|
| T0801 | 001,005 | two admins publish same level expected active/version | one success, other 409, exactly one active |
| T0802 | 002,003 | edit word/topic/character in draft after publish | public exact prior revision/name, draft ID 404 |
| T0803 | 002,016 | force error after old release retirement before promotion | atomic rollback, no success audit |
| T0804 | 005 | validation then draft edit or asset decision change | stale digest/version 409; no activation |
| T0805 | 006,007 | missing link, repeated Han, wrong position/reading, conflicting character revs | blockers for invalid; repeated valid preserved |
| T0806 | 009 | text rights absent/restricted, media pending/restricted, missing required audio/stroke | validation valid=false, publish 422 |
| T0807 | 009 | rights attestation for old digest then content edit | cannot reuse rights; new digest needed |
| T0808 | 011 | rollback retired eligible same-level snapshot | exact old names/revisions, audit, draft untouched |
| T0809 | 011 | rollback foreign level, restricted or missing bytes | reject; prior current remains |
| T0810 | 001,005 | active import claim/apply races publish | serialize or reject; no orphan job or partial snapshot |
| T0811 | 002 | upgrade V20 with import history; publish then new draft | old FK history retained, only one open managed draft; copy full snapshot |
| T0812 | 014 | fresh migration and V20 upgrade, repeated demo startup | five legacy routes stable, no seed corruption, checksums unchanged |
| T0813 | 003,009 | legacy unverified release, managed text rights restriction | invisible, no draft leak; local known demo only |
| T0814 | 004,014 | same word across levels different revisions, search then scoped detail | exact returned release/revision; retired scope 404 |
| T0815 | 007,008 | 妈妈, polyphones, erhua, optional fields missing | positions/readings correct, null/[]; no fabricated media |
| T0816 | 012 | query marked/plain/numbered pinyin, ü, Vietnamese, recorded traditional | ranking as design, no unrecorded variant |
| T0817 | 012,013 | SQL syntax, wildcard, invalid pagination, controls, malformed UUID, empty | literal or 400, no injection; valid unknown filter empty |
| T0818 | 012,013 | 3 pages equal score and duplicate memberships | deterministic order, dedup count correct in same snapshot |
| T0819 | 003,006 | reverse character words across revisions | scoped exact revision; dedup, repeated occurrence positions |
| T0820 | 010 | eligible public media / ETag conditional request | byte hash/MIME correct, 200/304 after authorization |
| T0821 | 010 | asset draft-only, archived, rejected, pending, restricted, retired-only, unknown | 404 including If-None-Match, no path/rights leak |
| T0822 | 010 | eligible object missing/storage outage | 503, no stale 304; text still usable |
| T0823 | 015 | anonymous, USER, inactive/admin token, production profile admin routes | public GET allowed only published; admin 401/403 or denied; no production write |
| T0824 | 016 | audit success actor and reason, failure rollback, no secrets | exact single success record; no private data in public |
| T0825 | 002,009 | direct DML against sealed membership/taxonomy or seal | rejected; append-only decisions remain possible |
| T0826 | 018 | load/SQL counts at 504, 10k, 50k with 1/20 concurrent readers | documented p95/error/query counts vs proposed targets; no N+1 |
| T0827 | 018 | full verifier baseline vs optimized with injected revision drift/hash mismatch | same integrity verdict, reduced request count measured |
| T0828 | 017 | manifest design golden examples, invalid checksum/path/truncated data | design reviewed; runtime package tests deferred 08B |
| T0829 | 008,014 | exact live OpenAPI/Postman parity, old clients ignore added fields | unchanged required legacy shapes; new routes typed and bounded |
| T0830 | 002,007 | actual local Task06/07 integrity after migration/publish | 504 default audio (461 native/43 TTS), 300 chars, 828 links; public only if rights gate cleared |

## Test layers and evidence
- Unit: domain publication decisions, digest canonical vectors, search parser/rank, media eligibility, DTO mapping; mocked ports. ArchUnit layering unchanged.
- Integration: PostgreSQL Testcontainers V1–V20 upgrade + new migration, locking via separate connections/transactions, rollback failure injection, immutable trigger tests, JDBC bound parameters and query-count budgets. MockMvc guest/admin/security, media bytes/conditional requests. Avoid fake success assertions without actual operations.
- Contract: parse draft OpenAPI, unique operationId, valid local refs/path parameters and examples, compare legacy contract fields; promote only implemented routes to live files; live parity tests and Postman success/negative cases.
- Performance: fixed dataset/hardware/concurrency/warmup from system design, report raw counts and p95/p99; no passing unmeasured targets.
- Local UAT: backup DB/media; use fresh synthetic authorized fixture to test publish/rollback/media; real local HSK1 remains private until text and media distribution evidence confirmed. Re-run original verifier on still-valid managed draft before publish or preserve prepublish integrity evidence and add published snapshot verification after publish (old verifier requires active managed draft; do not fabricate equivalent status). Verify stable IDs/audio bytes and links across migration and snapshot; no DB reset or rights auto-approval.
- CI: all four existing jobs green on exact PR HEAD, backend mvn -B verify + real pipeline smoke, Ruff/unit tests, admin/mobile unaffected but regression checks remain. Final independent QA reviews code + execution evidence; no merge while required checks pending/fail or blocker unresolved.

## Design-review checklist (08.01)
- Review rules and traceability against available repo sources; original full SRS not present, reconcile with PO.
- Confirm release policy, current rights/legacy handling, offline scope, cross-level revision selection, proposed NFR.
- OpenAPI draft is syntactically checked and not represented as live. Implementation-level SQL, locks and actual tests belong to later slices.
