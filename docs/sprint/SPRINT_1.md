# Sprint 1 — First usable dictionary (draft)
Baseline: System Design v0.3, SCREEN_API_MAPPING and DATABASE_DESIGN v0.1 (original Hanzi Master naming, now 老板). Proposed 2 weeks; start only after Sprint 0 acceptance. Scope is a guest dictionary vertical slice, not full learning MVP.

## Goal
From a clean local setup, use Android emulator/compatible development build to open the app, browse a published test catalog, search Hanzi/Pinyin/Vietnamese, open word details. No login required for lookup; learning actions remain unavailable until secure Identity is implemented. Admin has no unauthenticated write endpoints. Use original synthetic examples, never distribute the scraped 504-word dataset until rights confirmed.

## Backlog
| ID | Owner area | Deliverable / acceptance |
|---|---|---|
| S1-01 | Design/BE/Mobile | Review M01,M05–M09; freeze minimal DTO/OpenAPI and catalog DDL; UI matches brand; distinguish required/optional fields. |
| S1-02 | BE | Flyway reviewed catalog schema: curriculum, level, topic, word identity/revisions, memberships, minimal published snapshot. Stable UUIDs; FK/unique indexes; unpublished revision excluded. |
| S1-03 | Pipeline/BE | Local/test synthetic fixtures (20 independently written examples), deterministic IDs, validation; insert a published test snapshot; never seed production. |
| S1-04 | BE | GET /api/v1/levels, /levels/{id}, /topics?levelId=..., /words with pagination/filter/search. Unicode normalized search Hanzi, pinyin, Vietnamese; stable sort, bounds. |
| S1-05 | BE | GET /words/{id}; optional fields null or absent per contract; 404 missing/unpublished. Tests: filters, no draft leakage, invalid parameters and empty results. |
| S1-06 | Mobile | M01 guest home, M05 library, M06 level detail; navigation and loading/empty/retry; no fictitious progress. |
| S1-07 | Mobile | M07 search + M08 list; debounce, cancel stale queries, paginate, show no results and clear search. |
| S1-08 | Mobile | M09 detail; large Hanzi, pinyin, meaning, optional examples/media only if available; guest learning CTA sign-in required (no fake login). |
| S1-09 | Admin/BE | Review A01, A03–A05 and Identity decisions; create contract/migration design, not bypass auth or expose write APIs. |
| S1-10 | QA | CI, backend Testcontainers, frontend component tests; manual Android smoke with actual server. Offline with no installed pack shows explicit unavailable state, not fake results. |
| S1-11 | Docs | Test guide + demo evidence, bug list, acceptance report. |
 
Trace: M05 FR-001/002/099/100/105/116; M06 FR-002/009/010/099/100/116/117; M07 FR-009/010/011/028/029/116; M08 FR-009/010/011/028/117; M09 FR-012–016/028/036/038/116/117. These are screen mappings, NOT full implementation claims; audio/stroke/download/learning portions deferred. M01 guest only.

## Sequence
First review catalog & contract; then BE migrations and API alongside mobile shell/fixtures; integrate, test and review. Identity decision (email/password, verification/reset, admin role bootstrap, token transport, offline policy) is a gate for subsequent authenticated work. FSRS/learning plan parameters stay open. Next proposed sprint: identity + admin draft content, followed by publishing/download and offline learning.

## DoD
- Sprint 0 accepted and merged through review; CI green on Sprint 1.
- Actual API data visible in M05–M09; no hardcoded pretend responses.
- Search/empty/errors, optional content, draft isolation verified.
- Synthetic fixtures only; no credentials or unlicensed data.
- Reproducible local Android demo; iOS native validation reported separately.
- No claim of production deployment, complete FR coverage or offline packages yet.
