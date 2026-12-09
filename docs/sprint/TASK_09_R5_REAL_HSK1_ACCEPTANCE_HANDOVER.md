# R5 handover — Real HSK1 Dataset & MVP Performance Acceptance (proposal)

Status: PO-approved scope on 2026-12-09; R5.01 preparation underway, real data acceptance not executed. Source reviewed runtime SHA `a8f3f3ef5995a4f49bed4a4dab7d3cc2255410b5` (use final approved candidate SHA at execution). Existing local operator evidence belongs to an earlier baseline; do not reuse as final acceptance. No commands executed on user machine by this document.

## Scope and test environment

Use isolated PostgreSQL 17, candidate Flyway migration chain (through V30 at R4 baseline; verify actual head), Elasticsearch, test-only storage and approved release inputs. Record repository SHA, clean working tree, migration history/checksums, configuration (redact secrets), dataset hash, release ID/content digest, artifact/media manifests, tool versions, runner CPU/RAM/cgroup and timestamps. Never expose credentials, copy private source into public repo, or use production DB/storage for load/fault injection. Existing local QA workspace D:\LaoBan-integration-QA may be reused only after confirming paths, DB and candidate; exact commands will be derived from checked-in runbooks at R5 execution, not invented here.

## R5.01–R5.06 work packages

| ID | Work | Evidence and acceptance |
|---|---|---|
| R5.01 | Environment and migration | Fresh DB and separate upgrade from approved prior schema; Flyway validate, migration checksums, no unintended drops/data loss; exact-head startup and smoke tests |
| R5.02 | Corpus integrity | Actual approved HSK1 source manifest; 504 unique words, 300 unique Han, 828 word-character links (occurrences as defined by manifest), 504 audio mappings, 300 stroke assets; no missing/orphan/incorrect references; verify actual content, not counts alone; report duplicates, invalid language metadata, normalization and rights exceptions |
| R5.03 | Release, rights and search correctness | Seal/publish approved release through existing workflows, verify digest and live visibility, guest lookup, word/character/detail/search, Hanzi/pinyin/tone/diacritics and Vietnamese search, no-match/wildcard input, exact total/order/page boundaries, PostgreSQL vs ES parity/fallback, committed restriction no leak; no publish of unapproved media |
| R5.04 | Real offline ZIP | Generate actual released package for approved corpus, independently verify manifest/digest/archive contents and sizes, links/media policy, authorization, interrupted/corrupt download rejection, lease/sync scope; enforce existing approved limits (local/test 32 MiB; production 500 MiB uncompressed, optional media all-or-nothing MVP); no silent increase or production readiness claim |
| R5.05 | MVP performance | Actual corpus, baseline and proposed R4 candidate on same runner, fresh state per arm; scenarios and thresholds below; independently compare correctness and per-group outcomes |
| R5.06 | Evidence and handover | Raw redacted reports, manifest and checksums, environment, per-case PASS/FAIL/BLOCKED, exact SHA, defect list, independent QA review and PO decision; real data/rights exceptions remain open if unresolved |

All coverage numbers are planned expected targets, not observed results. Inspect earlier language findings (attached erhua, non-NFC, closure framing) and resolve or route to explicit affected gate; do not modify corpus merely to obtain a pass. Audio fallback/native provenance and distribution rights must be established; local use does not grant public distribution.

## PO-approved MVP screening envelope (DEC-R4C-03; not a production SLA)

Single application instance, 504 actual published words. Start with 5 simultaneous HTTP clients sustained, 10 simultaneous burst clients, not user-count/throughput forecast. Approved plan: 3 independent rounds per arm, each scenario at least 120 s; alternate arm order, fresh cache/DB/ES process state or verified equivalent reset; fixed query manifest/seed, no automatic retry, record offered/completed rates, all HTTP outcomes, timeouts, all-attempt and successful latencies separately. If a segment lacks at least 100 valid attempts in a round, extend workload or mark insufficient, not PASS. Plan exact schedule/query oracle before running. Do not manufacture 50K records or deep pages absent in real corpus.

Planned query distribution: 30% common/adjacent valid pages, 20% scattered valid pages, 20% selective, 15% no-match, 15% Hanzi/pinyin/Vietnamese variants. Include protected repeated warm query and detail requests within client budget (record separately), explicit boundary/empty results, and a separate rights-restriction test. No grouping by actual result after running; classify from independently approved oracle first. Compare same offered schedule and input for each arm.

Scenarios: healthy ES; missing index/transport outage; controlled slow ES; recovery to ES path; cold and warmed cache. Faults isolated from real service. Resource observation: PG/ES caps as in R4 standard for comparability, app RSS + heap + host/cgroup, SQL calls, peak DB/ES memory, Hikari pending/timeouts, 503 distribution, publication peak measured separately in R6. Do not equate JVM heap with total memory.

| MVP screening reference | Healthy | Fault |
|---|---|---|
| Correct response parity, rights, counts, no unintended 5xx | 100%, zero leaks | 100% of successful responses, expected controlled 503 only; zero leaks |
| Cold 503 total AND every segment | 0% under envelope | <=10% each round (retain R4 per-segment criterion) |
| Warm P95 | <=200 ms | <=200 ms |
| Detail P95 | <=150 ms | <=150 ms |
| Protected warm/detail availability | 100% | 100% |
| Hikari timeout / OOM | 0 | 0 |
| PG/ES peak fraction | <=80% of declared caps | <=80% |
| SQL executions and recovery | Report and compare to existing R4 references; no unexpected regressions | Same; verify actual routing recovery |
| Cold successful P95 and all-attempt P95 | Report separately; approve numerical budget with PO before execution | Same; no post-hoc threshold |

Do not pass a segment by averaging across rounds. If both default control and candidate meet approved requirements prefer simpler default; if only candidate qualifies, propose explicit activation and tested rollback, not automatic deployment. If neither qualifies, HOLD MVP performance and investigate bounded issue or agree a new scope before rerun; preserve failures. 50K results remain HOLD independently. Exact-head integration workflows, resource/ops/rights, QA and merge gates remain mandatory; this plan alone does not authorize any release.

## Evidence packet and responsibility

Data owner: inputs/rights, manifests and verified coverage. Backend: migration/release/search/offline integration and candidate config. DevOps: caps, isolation, faults, recovery/backup/restore. Independent QA: reproduce, validate raw evidence and defect verdict; PO: approve scope/load/risks and release decision. Preserve original SHA-linked CI artifacts (14-day retention) before expiry; do not upload private datasets or secrets to public repo. Use redacted evidence and digest references. Final record includes explicit approved decisions DEC-R4C-01–04, actual environment/SHA, pass/fail/blocked per case, unresolved P0/P1 debt, independent QA sign-off, PO sign-off and explicit merge/deploy authorization (separate).
