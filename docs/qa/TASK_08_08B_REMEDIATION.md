# Task 08 + 08B — Consolidated QA remediation

Baseline audit: af5e1379a22aba7f2cd6c158666559da840dee49. PO decisions: all keyword endpoints share search routing; merge disabled-by-default only after merge gate; 32 MiB local/test compressed and expanded (including manifest), design target up to 500 MiB expanded for future production streaming; all linked media, including optional media, require independent offline clearance. No production activation or merge authorized.

## Finding disposition and developer review

| Finding | Remediation | Retest / remaining gate |
|---|---|---|
| QA08-001 | Pinned google-java-format 1.25.2 AOSP and Ruff 0.11.13; Project CI runs on integration branch and root tracked Python scope. Read-only formatter preview; commit exact formatted source. | All four Project CI jobs must pass on exact HEAD. |
| QA08-002 | Bounded raw DEFLATE decoder, declared and actual expansion budgets, CRC/EOF/local header/data descriptor validation, unsupported methods rejected, RFC3339 timezone validation, stable CLI failure. | Actual server ZIP and malformed synthetic fixtures; independent original reproducer retest. Bound expanded bytes, not total process RSS. |
| QA08-003 | Read parent exact gate: FULL 80 rows, scoped/warm HOLD, 11 P95 misses. Shared router for word keyword/list and dictionary; singleton visible scope ES with fresh scope rechecks; multi-release deduplication and beyond-window remain SQL. Full paired benchmark adds wordsBroad and singleton globalSearch (101 rows), unchanged latency and routing thresholds. | Full integrated SHA benchmark, no automatic approval. Multi-release and beyond-window NFR remain unresolved unless measured evidence proves otherwise. |
| QA08-004 | PO permits disabled-by-default merge after all merge gates. Production target 500 MiB expanded is a design ceiling, not runtime enablement; 32 MiB local/test unchanged. | Private object store/streaming, signed manifest & key rotation, retention, safe index lifecycle, actual HSK1 rights/data acceptance, capacity and dependency audit. |
| QA08-005 | HTTP test missing expectedDecisionId vs explicit null; existing Jackson creator contract retained pending test. | Confirm actual 400/201, not a static assumption. |
| QA08-006 | Final active admin check on cached and built response, archive checksum verified before reuse. Corrupt artifact removal checks exact id, rights digest and stored hash and independently checks actual DB bytes; audited before new identity. | Demotion regression and actual disposable DB tamper/rebuild test; no release of corrupt content. |
| QA08-007 | Scheduling pool size default 3; poll and reconcile are distinct scheduled calls. Public media normal HTTP path has no transaction spanning storage I/O; fresh eligibility recheck remains. | Full regression, independent concurrent scheduler/connection-pool retest; production load not proven. |
| QA08-008 | Explicit prod guard even when flag true; added malformed ZIP, CAS, demotion, tamper, shared router, singleton scope tests and HTTP paired routing measurements. | Additional same-hash/optional rights, disabled user, size/concurrency boundaries and storage load tests remain independent QA acceptance items. |

Parent benchmark 50K P95: PG broad 2222.15 ms, ES broad 99.64 ms; PG single letter 3857.46 ms, ES 124.02 ms; ES deep 206.37 ms; SQL global 2946.45 ms and beyond window 1600.60 ms. These are historical evidence, not new measurements. Full gate must remain HOLD on failures. Global singleton acceleration does not imply multi-release acceleration; do not change result semantics or silently relax NFR.

## Explicit gates
* Project CI 4 jobs, offline lifecycle/independent verifier, live PostgreSQL17/ES regression, full NFR exact integration SHA; independent QA retest.
* No production migration, enabling flags, real asset distribution or develop merge. All flags remain false by default. No downgrade of QA severity, no destructive changes to V1–V30.
* If any blocker persists, report exact failure and HOLD; no automatic merge. Real data and production gates remain separate from disabled development merge.
