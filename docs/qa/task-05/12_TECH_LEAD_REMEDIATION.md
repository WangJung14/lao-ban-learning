# Task 05 hardening — developer remediation (pending independent retest)

QA baseline: 2aebfdd; QA evidence commits b31adf6 and 91fab3d. Do not overwrite the original evidence. QA Summary reports 42 cases; the detailed matrix actually contains 52 rows (42 PASS, 9 FAIL, one mixed NOT RUN local / PASS Testcontainers). Tester must reconcile during retest.

| Finding | Remediation | Acceptance evidence still required |
|---|---|---|
| MEDIA-QA-001 | Fix outdated constructor mock | Full Maven verify, no test excluded |
| MEDIA-QA-002 | Read current/historical word and character media, ADMIN guard, OpenAPI/Postman | Simulate lost response, merge manual audio with import and reject stale revision |
| MEDIA-QA-003 | Shared component-by-component no-follow and real-path checks | Windows NTFS junction regression; POSIX symlink regression; root permissions |
| MEDIA-QA-004 | Recursive Unicode/size checks, PostgreSQL canonical JSONB byte preflight, 400 mapping | Both known probes return 400, valid nested metadata accepted |
| MEDIA-QA-005 | PNG/JPEG boundary checks, SVG path token allowlist and Hanzi Writer field allowlist | Negative probes reject, valid generated assets accepted |
| MEDIA-QA-006 | Content-owned inheritance output port; content revision assembly input port; serialization adapter and ArchUnit | Full regression/ArchUnit, concurrency lock-order review |
| MEDIA-QA-007 | Swagger upload/preview schema annotations, live + historical draft contract alignment | Compare runtime /v3/api-docs with live contract |
| MEDIA-QA-008 | FOR SHARE preview and opt-in terminal staging sweep | Recovery and cleanup test; confirm no deletion of final objects |
| MEDIA-QA-009 | Inlined CTEs and filtered aggregates; benchmark production SQL | EXPLAIN ANALYZE before/after with 504 and larger fixtures |
| MEDIA-QA-010 | One SQL clock value, 409 for draft mismatch, whitespace validation | Time boundary, stale/revision and HTTP status regression |

No migration changes, no real audio, no R2, no normalization, no UI changes. Finalized orphan deletion intentionally excluded; it needs a safe offline reconciliation policy because a file can be written before DB commit. Path checks are not a race-free sandbox against hostile local users with write permission. SVG token checking is not a complete SVG geometry parser; safe rendering is still required. MP3/WebP remain structural checks. Developer has not run Maven or independent QA. No GO until new exact head passes full CI and Windows retest.
