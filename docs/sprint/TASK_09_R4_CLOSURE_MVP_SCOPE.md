# R4 Closure — MVP Performance Scope, Runtime Policy Freeze & Technical Debt Handover

Date: 2026-12-09. Status: engineering investigation closed; MVP scope/technical-debt handover approved by PO on 2026-12-09; release risk acceptance still pending; 50K performance acceptance HOLD; merge/deployment HOLD.

## 1. Evidence baseline and immutable scope

Reviewed runtime SHA `a8f3f3ef5995a4f49bed4a4dab7d3cc2255410b5` (PR #23), parent PR #22 `7c78e108d2b875c422e72eb66c882e8c0dd56ace`, develop `9aa59488d723a5b4ea44092354fe588de4fd8b43`. Compare develop...reviewed SHA: 464 ahead, 0 behind. All nine stacked PRs #15–23 are draft, unmerged, reported mergeable at review. This closure adds documentation only; any successor SHA still needs its own exact-head evidence. No CI artifact is relabeled as evidence of a different SHA.

| Evidence | Run / job | Result |
|---|---|---|
| PR23 exact-head Project CI | [48211954919](https://github.com/WangJung14/lao-ban-learning/actions/runs/48211954919) | 4/4 success |
| PR23 fairness retest | [48211954837](https://github.com/WangJung14/lao-ban-learning/actions/runs/48211954837), evaluator 147995031875 | 6 pairs + evaluator success; null candidate |
| Previous fairness | [48210979833](https://github.com/WangJung14/lao-ban-learning/actions/runs/48210979833), evaluator 147991831549 | 6 pairs + evaluator success; null candidate |
| PR22 adaptive retest | [48210190190](https://github.com/WangJung14/lao-ban-learning/actions/runs/48210190190), evaluator 147988196811 | 12 workloads + evaluator success; null candidate |
| PR22 project/offline/resource/mixed/window/flight/diverse | 48210190181, 48210190423, 48210190271, 48210190585, 48210190207, 48210190327, 48210190199 | successful workflows; scoped to parent SHA; diagnostics not production approval |
| PR22 FULL | [48210190213](https://github.com/WangJung14/lao-ban-learning/actions/runs/48210190213) | pending; earlier 48206002893 still had three paired HTTP jobs running |
 
Both fairness runs contain 12 workload arms (28,800 measured requests per run). Their evaluator outputs are evidenceValid=true, selectionVerdict=FURTHER_REMEDIATION_REQUIRED, screeningCandidate=null, productionVerdict=HOLD, mergeVerdict=HOLD. The following are worst fractions across the six cells for each policy, not averages or production SLA.

| Run | Fair | Worst aggregate 503 | Worst selective | Worst missing | Median successful cold P95 ms |
|---|---|---:|---:|---:|---:|
| a3b1745 | OFF | 8.4896% | 20.8333% | 30.0000% | 484.261 |
| a3b1745 | ON | 9.6875% | 27.2222% | 31.6667% | 478.682 |
| a8f3f3e | OFF | 6.7188% | 17.2222% | 22.9167% | 465.435 |
| a8f3f3e | ON | 7.5521% | 19.4444% | 27.5000% | 475.136 |

Latest slow round 3 job 147990149119 is the decisive counterexample: OFF 129/1920 cold 503, selective 62/360, missing 55/240; ON 145/1920, selective 70/360, missing 66/240. Both arms met the aggregate diagnostic references (warm/detail P95, aggregate 503, resource peaks, SQL) and post-commit rights/pollution checks, but failed the <=10% per-segment rule. Slow round 1 job 147990148572 met references (OFF 24/1920, ON 14/1920). Do not discard the bad round or infer causality from the aggregate. Repeated adaptive retest worst aggregate/segment: LRU 7.1354%/24.5833%; adaptive 9.0104%/29.5833%, both rejected. Source: inspected CI logs, not independent re-execution or downloaded raw artifact verification. QA must export raw artifacts before expiry (workflow retention 14 days), preserve checksums, run/job IDs, SHA and reports in restricted evidence storage.

## 2. Freeze and decision record

| Component | Engineering disposition |
|---|---|
| PostgreSQL + Elasticsearch with SQL fallback | Retain architecture; live rights and exact ranking/count remain mandatory |
| Existing bounded LRU, aligned page window, single-flight, early admission and bounded queue | Retain as opt-in test candidate |
| Fair admission | OFF for proposed HSK1 candidate; no qualifying 50K policy |
| Adaptive cache | OFF; not selected |
| Scoped work_mem, EXISTS guard, extended statistics | OFF/0; no migration |
| Increase pool or memory, further cache experiments | Stop until approved scale requirement/evidence |
| All production defaults | Unchanged; no enablement |

Proposed R5 **isolated test** candidate only (not an approved deploy profile, not a production SLA):
```dotenv
DB_POOL_SIZE=5
SEARCH_SQL_MAX_COLD_IN_FLIGHT=2
SEARCH_SQL_EARLY_ADMISSION=true
SEARCH_SQL_COLD_WAIT_MS=500
SEARCH_SQL_COLD_MAX_WAITERS=16
SEARCH_SQL_PAGE_WINDOW_ENABLED=true
SEARCH_SQL_SINGLE_FLIGHT_ENABLED=true
SEARCH_SQL_ADAPTIVE_CACHE=false
SEARCH_SQL_SCOPED_WORK_MEM_MIB=0
SEARCH_SQL_SCOPED_EXISTS_GUARD=false
SEARCH_SQL_FAIR_ADMISSION=false
```
Control: existing defaults, all optimization switches off and cold limit/wait/waiters zero, same pool. Standard screening caps: PG and ES each 2 CPU/2 GiB, application 768 MiB heap/2 logical CPUs; not a total host memory or production sizing claim. Compare control and candidate on actual 504-word release; prefer simpler default if both meet MVP requirements. Record effective config and rollback procedure. Never apply the above blindly to production. Rollback in controlled environment by restoring prior config as a set, restarting, verifying ready/rights/search/recovery; no destructive DB rollback. No change to application.yml, migration, runtime code, evaluator thresholds, or consolidated checker in this task.

## 3. Scope boundary and PO decisions

Proposed MVP: single released HSK1 corpus (504 words, 300 Han, 828 links, 504 audio, 300 stroke), guest lookup and existing approved offline scope. No HSK2+, 50K public catalogue commitment, multi-instance capacity claim or paid availability SLA. Mandatory functional/security/integrity and existing offline/Task09 design requirements are NOT scope exceptions. PO approved the proposed MVP envelope and references; cold latency budget and exact workload require agreement before R5.05; independent QA review remains mandatory. No production traffic limit or guarantee can be inferred from corpus size.

- DEC-R4C-01: approve separating MVP real-corpus acceptance from 50K scale acceptance. Proposed: approve limited MVP evaluation, retain 50K HOLD and explicit risk; no waiver for correctness/security. APPROVED by PO on 2026-12-09 (scope only).
- DEC-R4C-02: approve control/candidate profile for R5 (fair/adaptive OFF; no default changes). APPROVED by PO on 2026-12-09 (scope only).
- DEC-R4C-03: approve proposed load, latency/availability references, resource budget and outage behavior, or replace with explicit measurable envelope before testing. APPROVED by PO on 2026-12-09 (scope only).
- DEC-R4C-04: approve named technical-debt ownership, severity and scale-release triggers; no automatic merge or deploy approval. APPROVED by PO on 2026-12-09 (scope only).

Under the approved scope, create a separate MVP acceptance record with exact SHA, real data evidence, explicit scope, independent QA and PO decision. Do not turn the existing 50K checker green or substitute smaller corpus evidence into it. No open-ended optimization without a budget and exit criteria. No acceptance of a production SLA, deployment or merge implied by this approval.

## 4. Gate ledger (reviewed runtime SHA)

| Gate | Status | Required closure |
|---|---|---|
| G01 Lineage | Observed PASS | Recheck develop and all ancestors at final merge |
| G02 Project | PASS on a8f3f3e | Rerun on final exact head |
| G03 FULL | HOLD | Parent pending; final-head FULL 101-row evaluator, original controls/warm targets |
| G04 Offline | HOLD on final head | Parent synthetic 3/3 pass; exact-head plus actual release ZIP |
| G05 Search policy | 50K HOLD | Fairness null candidate; separately proposed MVP UAT, rights/SQL/recovery mandatory |
| G06 Resource | HOLD | Actual MVP resource/outage/host budget, app RSS, peak publication; no production sizing |
| G07 Real HSK1 | HOLD | R5 coverage, migration, rights and actual ZIP |
| G08 Operations/security | HOLD | Recovery/backup/restore, retention, checksum, least privilege, visibility races, operational limits |
| G09 Task09 technical gates | HOLD | CF03–07 and 09E.02 blockers remain; no new learning implementation authorization |
| G10 Independent QA/PO | HOLD | Independent evidence and signed explicit scope/risk decision |
| G11 Merge | HOLD | Explicit authorization, exact-head integrated evidence, branch plan |

`scripts/r4/verify_consolidated.py --policy fairness` remains fail-closed for null 50K candidate; neither this document nor future MVP-specific record overrides it. Required final exact-head FULL/offline/original mixed/resource/window/flight/diverse workflows are not all enabled on PR23; plan final integration and revalidation after PO decision. No claim that checker has passed. No commit, merge or deploy authorized by a passing workflow alone.

## 5. Technical debt register

Priority proposed: P0 blocks MVP release; P1 blocks scale/feature activation or an applicable deployment; P2 cleanup after acceptance. Owners are roles, not assigned persons. All OPEN.

| ID | Priority | Debt and evidence | Owner | Exit evidence / trigger |
|---|---|---|---|---|
| R4-D01 | P1 scale blocker; P0 if MVP reproduces | Selective/missing 503 exceed 10% in both paired rounds | Backend + Performance QA | Before 50K or increasing envelope: repeated paired mixed/outage all groups <=10%, unchanged references, real operational capacity |
| R4-D02 | P0 | Exact-final-head FULL, offline and integration evidence missing | Backend + QA | Exact final SHA, FULL 101/101, all required regressions, artifact ledger; no prior-head substitution |
| R4-D03 | P0 | Real HSK1, rights, ZIP and V30 migration not accepted on final head | Data + QA | R5 complete actual corpus coverage, rights, checksum and actual ZIP verification |
| R4-D04 | P0 | Approved MVP outage and host capacity absent; synthetic default sizing failed | DevOps + QA + PO | Real RSS/cgroup, DB/ES peaks, publication peak, sustained/slow outage and restore within approved envelope |
| R4-D05 | P0 | Visibility change during in-flight reads, multi-release security, backup/restore, retention/checksum, least privilege | Security + Backend + QA | R6 explicit scenarios and no leakage/corruption; multi-instance remains scale gate if not deployed |
| R4-D06 | P1 / activation blocker | Page window and single-flight memory/cold duplicate limits and per-instance behavior; adaptive/guard/memory/fair flags rejected or unapproved | Backend | Keep flags off until separately accepted; no new runtime activation; remove/retain unused experiments after reviewed diff |
| R4-D07 | P0 for affected Task09 implementation | CF03/04/05/06/07 language, native security, FSRS and recovery blockers; 14 attached erhua parse rejects, 21 non-NFC fields and raw closure above cap on earlier real-source review | Product + Backend + Data + QA | Revalidate exact dataset; separately approve language, FSRS/native/offline entitlement and closure contracts; no silent waiver |
| R4-D08 | P0 | Independent QA and PO authorization absent; stacked branches not integrated | Tech Lead + QA + PO | Reviewed evidence, final integrated SHA and explicit decision; no destructive cleanup |
| R4-D09 | P0 evidence retention | CI artifacts expire; current review used logs, not archived raw files | QA + Tech Lead | Preserve raw JSON/ZIP/test reports/logs and checksums before expiry; independent verification |
| R4-D10 | P2 (before maintainability sign-off) | Rejected experiment complexity and expensive recurring matrix runs | Tech Lead | Review feature flags/workflow retention and simplify only after preserving evidence; no threshold changes or suppression of required CI |

## 6. Integration and handover

Stack verified: #15 -> develop, #16 -> #15, #17 -> #16, #18 -> #17, #19 -> #18, #20 -> #19, #21 -> #20, #22 -> #21, #23 -> #22. All draft. Propose one reviewed integrated candidate against develop after acceptance; alternative is explicitly authorized stack-order merge preserving ancestry. No merging intermediate branches as a workaround for gate failure. Before actual merge: compare current develop, review complete diff and migration ordering, run exact-head acceptance, independent QA/PO sign-off; afterward verify lineage and resulting CI before any branch deletion. No destructive cleanup now.

Next: R5 Real HSK1 Dataset Acceptance, using separate handoff. R6 Operational Readiness, then R7 independent QA and consolidated review. Planning/evidence collection can proceed without approving release. R4 investigation closed, R4 50K acceptance remains HOLD, R4.08.12 policy gate remains unresolved for 50K. No new optimization work without PO decision.
