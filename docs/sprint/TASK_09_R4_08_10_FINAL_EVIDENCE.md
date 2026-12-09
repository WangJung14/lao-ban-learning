# R4.08.10 — Final evidence review, policy freeze and consolidated gates

## Reviewed exact head, 2026-12-09
PR22 965cc4687c79061401d72986cc022b2c4de7d1b9; develop 9aa59488d723a5b4ea44092354fe588de4fd8b43 unchanged. Compare API behind_by=0 for develop and all eight pinned ancestor SHAs in verify_consolidated.py. Candidate is 461 commits ahead of develop, eight stacked draft PRs, no merge authorization.

| Workflow | Run | Observed |
|---|---:|---|
| Project | 48206002903 | admin/mobile pass; backend/pipeline formatting fail |
| FULL | 48206002893 | 5 pass, 3 paired HTTP jobs running, optional historical skipped; final gate not available |
| Offline | 48206002935 | 3/3 pass |
| Original mixed | 48206003046 | 8/8 pass |
| Resource | 48206002876 | 8/8 evidence pass, every cell REFERENCES_NOT_MET |
| Window | 48206003379 | 4/4 pass |
| Single-flight | 48206002911 | 4/4 pass |
| Diverse mixed | 48206002920 | 6/6 pass |
| Adaptive | 48206002922 | 12/12 workload + evaluator pass; no selected policy |

53 jobs pass, 2 fail, 3 active, 1 skipped at review. Historical PR20 FULL e89aa974bcfb385fab526a598ef7d5936dc618b8 gate job 147502642716: 101 rows, 0 failed, warm/scoped targets met, merge HOLD; not transferable to this head. Reviewed head formatting jobs 147970070797 and 147970070701; exact Java diff and Python formatting fixes in successor, revalidation required. FULL branch concurrency changed only for PR22 branch to avoid canceling the in-progress reviewed run; successor queues. Prior evidence is not exact-head evidence of successor.

## Repeated policy decision
Evaluator 147973893329: evidenceValid true; selectionVerdict FURTHER_REMEDIATION_REQUIRED; screeningCandidate null; production and merge HOLD.
| Fault/round | LRU 503/1920 | LRU selective/360 | LRU missing/240 | Adaptive 503/1920 | Adaptive selective/360 | Adaptive missing/240 |
|---|---:|---:|---:|---:|---:|---:|
| missing 1 | 13 | 6 | 6 | 99 | 47 | 40 |
| missing 2 | 5 | 2 | 2 | 19 | 10 | 7 |
| missing 3 | 101 | 54 | 41 | 17 | 8 | 7 |
| slow 1 | 7 | 3 | 2 | 20 | 10 | 8 |
| slow 2 | 3 | 1 | 2 | 134 | 66 | 56 |
| slow 3 | 0 | 0 | 0 | 193 | 96 | 88 |

LRU jobs by row: 147970375851, 147970375544, 147970376024, 147970375215, 147970375639, 147970375889. Adaptive: 147970375674, 147970375552, 147970375558, 147970375636, 147970375598, 147970375551. All 12 evidence-valid, all protected 480/480 per cell, no timeout/OOM, recovery and post-commit rights pass. All six adaptive cells protected target from 80 empty keys (zero reload), and 80 positive keys caused one correct reload. LRU 6/6 aggregate references, only 5/6 including per-segment rule. Adaptive 5/6 aggregate, 3/6 including per-segment rule. Worst cold 503 5.2604% vs 10.0521%, worst segment 17.0833% vs 36.6667%. Median ranking/success 0.629833 vs 0.618540 (~1.79% improvement, below 10% material benefit); median successful cold P95 464.162 vs 528.033 ms (~13.76% higher); median evictions 1142.5 vs 1085. Separate runners, not causal paired estimates. Do not approve either. Do not weaken thresholds or discard outlier.

## Freeze of engineering direction (not production enablement)
Retain PostgreSQL + ES architecture. LRU + Page Window + Single-flight, early admission 2 permits, 500 ms wait, 16 waiters, pool 5 Standard profile are the provisional investigation configuration only. Adaptive off; scoped memory off; EXISTS guard off; no extended statistics migration. Preserve production defaults and current rollback switches. No new optimization flags, no merge. Review a targeted remediation for selective/missing admission fairness only if independent QA/PO confirms need for continued engineering; compare same-runner repeated workload with no changes to rights/ranking or thresholds. Do not continue unbounded optimization based on one runner or use automatic retries to conceal 503.

## Consolidated gate ledger
G01 lineage PASS on reviewed SHA. G02 project HOLD formatting; full backend regression and offline lifecycle jobs separately PASS. G03 FULL PENDING. G04 offline synthetic PASS (verifier job 147972615680 verified ZIP counts words=1, characters=1, links=2, 7 entries; archive SHA 0e7f03588894fc413fa4e30d81d23fc2c4b538deb14bff083780cd26ea4e69a7); real HSK1/rights remains HOLD. G05 original mixed/window/flight/diverse evidence PASS; repeated policy gate HOLD. G06 resource evidence PASS, 8/8 REFERENCES_NOT_MET on default-off sizing workload; lean DB peak 100%, standard ~69.3–70.5%, cold 503 87.08–87.5%; cannot use as selected-policy production sizing. G07 actual HSK1 504 words/300 chars/828 links, 504 audio, 300 stroke, real released ZIP, rights and exact-head migration UAT HOLD. G08 operational HOLD: real app RSS/cgroup, publication peaks, multiple instances and multi-release visibility/revocation race, full retention/checksum/least privilege, backup/restore and outage budget. G09 Task09 design freeze technical blockers remain; no 09E.02. G10 independent QA/PO HOLD. G11 merge authorization HOLD. Consolidated checker now also requires exact-head successful window, flight and diverse runs; existing adaptive gate rejects null candidate. This is a read-only ledger; no gate is automatically promoted. Final exact-head project and FULL and human review not complete.

## Handoff
First finish active reviewed FULL and formatting successor CI. If repeated LRU evidence remains outside per-segment reference, choose between bounded targeted admission fairness investigation and explicit PO decision on realistic production SLA with independent QA; do not silently waive. Then real corpus/rights/ZIP UAT, operations and independent gate review. No production deployment, merge, branch deletion or next feature authorization.
