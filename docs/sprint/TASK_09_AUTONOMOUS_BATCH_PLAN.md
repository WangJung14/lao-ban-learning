# Lao Ban Learning — Autonomous batch development & consolidated acceptance
2026-12-07 | Explicit PO authorization: autonomous batch, no repeated local UAT, no gate bypass/merge/production. Parent design 3eddd6686f415de846920a3fbae2270f85cec38b; PR15 integration 5f6b862aa961df7717cbb3747ba3cda89970f56f, PR16 stacked draft. All 14 DEC approvals and CR09-01 phase allocation preserved. Do not change historical migrations V1–V30 or enable features.
## Gate classification (no transition from HOLD)
| Gate | Design/implementation entry proof | Later actual acceptance proof | Current |
|---|---|---|---|
| D0 | 14 PO decisions + CR approved; detailed policy and language/security/TL approval still required | approved changes traced to tests | HOLD |
| D1 | exact typed schema/manifest/API version, review digests, canonical parity, lock graph and sign-off | actual server and mobile contract tests | HOLD |
| G-INTEGRATION | exact-head integration acceptance including existing baseline QA; current warm CI evidence not complete | cold/mixed/media and real HSK1 UAT as originally required | HOLD |
| G-CORE | approved identity, rubric/coverage policy and exact release dependency | real 504 cards/targets/rights/companion | HOLD |
| G-QUIZ | language inventory and reviewed semantics, learned predicate, rubric and distractor policy | real reviewed bundles and device history/score | HOLD |
| G-MEM | approved scheduler config/version and upgrade/rollback policy, native feasibility | actual durable SQLite, device lifecycle | HOLD |
| G-SECURITY | native key/time feasibility, threat model, issuer/restore design and review | signed device execution, revocation, independent security | HOLD |
| G-RECOVERY | encrypted file export policy approved; format/key/restore and threat review | actual isolated DB/media and native learner restore | HOLD |
| G-RESOURCE | fixed budget and methodology, measured candidate bounds | actual artifact sizes, low-end devices, cold and outage | HOLD |
Classification identifies which proofs need runtime, not permission to relax existing gate definitions. Existing 09A.08 and consolidated review require D0/D1/G-INTEGRATION before 09E.02; G-CORE/G-QUIZ/G-MEM and other named gates remain applicable. Some runtime-dependent proofs create sequencing issues; explicit independently reviewed gate-policy amendment would be needed before implementation, not inferred from deferring manual UAT. No waiver. Missing local data affects actual checks only; continue isolated tools/research allowed by backlog.
## Batch map (original IDs retained)
| Batch | Scope | Entry/current status |
|---|---|---|
| A0 | Preflight, evidence collection runner, contract and QA documentation | ALLOWED now; read-only/research |
| A1 | 09E.02/K.02/M.02/F.01/H.01 Learning definitions and policy | BLOCKED D0/D1/G-INTEGRATION + applicable gates |
| A2 | 09S.03–05 authoring, review, validation, publication; 09T.01/S.06 BE handoff after distribution | BLOCKED dependencies and gates |
| A3 | 09R.02–04/R.06 distribution, 09R.08–11/12–13 runtime security/recovery | BLOCKED A1/A2 and phase-specific gates; backend first, native later |
| A4 | 09S.09 Admin M1 | BLOCKED M1 backend API freeze |
| A5 | 09D.02–03/M.03–05/C.01/H.03/I.01–03/K.04/L.02/N.01/Q.01/P.01/T.03 | BLOCKED backend handoff and feature gates |
| A6 | M1+ optional matching/choice cloze, 09E.03/O.01 etc. | BLOCKED stable M1, explicit detailed backlog delta |
| A7 | M2 BE 09B.01–02/F.02/G.02/J.01/H.02/K.03/L.01/D.01/S.07/R.07/T.02/S.08; then Admin 09S.10 and native 09R.14/B.03/F.03/G.03/J.02/H.05/K.05/L.03/D.05/N.02/C.03/O.02/T.04, 09I.05 conditional | BLOCKED own contracts and dependencies; phase approved, not unconditional implementation |
| A8 | consolidated actual evidence, 09T.05–09 as applicable, final UAT | PARTIAL: runner and checklist now; no actual UAT/release |
Actual hard dependencies in 09A.08 take precedence over this grouping; A3 backend distribution precedes backend handoff, A3 native runtime follows it. No new learner server endpoints, no cloud backup/sync, no advanced essay/AI scoring. Group CI and regression before next eligible group. Keep separate integration and design drafts, no force update.
## Current execution A0
Created scripts/acceptance/batch_runner.py, acceptance.ps1, tests and Windows/Linux CI. Runner checks exact git ancestry and tracked cleanliness, approved register, pinned private source, contextual reading, full Task06/07 report consistency, report-pinned physical media using actual StorageKey layout, and eligible offline archive with independent pins. Optional research regression. No credentials, no DB writes, no source modification, no automatic approval. Real live DB, rights, restore, native and independent review explicitly NOT_RUN. Exit 3=HOLD even if all executed checks pass; exit 2=check failed; output fresh JSON only, no raw subprocess logs. Tests synthetic. No production code allowed on this design branch. See README.
## Deferred final local session
Operator takes verified backup, runs existing read-only full hybrid/character verification on quiescent scope, provides exact report paths and (if available) safe local storage copy and eligible released archive plus trusted pins. Run one command; then complete remaining manual review/device/isolated restore in same session. Runner cannot authenticate reviewer or infer current database from old reports. No local tests requested now. Consolidate bugs by exact SHA, reproducible inputs and expected/actual, rerun affected tests and full regression. Independent QA remains independent.
## Evidence / limits
Prior exact integration Project 4/4, Offline 3/3, search 9/9 required warm targets met with evaluator merge HOLD. Prior research exact 42991aa 4/4, not current head. New tooling CI must verify new head; not full Project CI. All nine gates remain HOLD; production DISABLED. Final result is partial execution, not completed A–Z app.

## A0 topology finding and correction
GitHub compare 985b93a54a99535f125410cb6e6d8ce5b785d4b7 vs 5f6b862 reports diverged, 36 ahead/3 behind, merge base a2c22b28cd17826fa5d71565a3f5b8c2d0386509. R07.18 commits faf6328/ac883c6/5f6b862 modify backend search/cache and tests; design branch is not the runtime baseline. Initial CI [47779407823](https://github.com/WangJung14/lao-ban-learning/actions/runs/47779407823) Ubuntu artifact 16042465983 actually shows trackedClean true/integrationAncestor false; all 4 synthetic research checks PASS. Corrected tooling separates design cleanliness from integration topology (known divergence BLOCKED, unexpected fork FAIL), verifies separate pinned integration checkout, never pretends divergence is resolved. CI explicitly checks out pinned runtime and asserts blocked topology. No rebase/merge/force push. Actual merge/reconciliation must be authorized separately after gates. Report pins rechecked before byte verification. Retest pending.

## Executable backlog inventory and Windows wrapper retest
Parsed all 86 original task headings, exact lane, dependencies and external gates from 09A.08 into [batch inventory](../../scripts/acceptance/batch-inventory.json). Checked unique IDs, all dependency IDs resolve and graph acyclic. Counts {"A0":8,"A1":5,"A2":5,"A3":10,"A4":1,"A5":15,"A6":7,"A7":28,"A8":7}. This is a planning inventory, not task completion or readiness. A0 delivered candidates, no accepted D0/D1. Previous run 47779832735: Linux success, Windows Python runner and regression PASS (7 PASS, 0 FAIL, 6 BLOCKED, 6 NOT_RUN) but PowerShell wrapper forwarded concatenated argument; corrected string concatenation precedence and added actual wrapper check with spaced output path. No changed gate threshold.
