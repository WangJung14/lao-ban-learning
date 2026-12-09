# R4.08.12 — Paired fairness evaluation and runtime freeze checkpoint

Status: PARTIAL / HOLD. Reviewed 2026-12-09.

PR22 head 7c78e108d2b875c422e72eb66c882e8c0dd56ace: project, offline, resource, mixed, window, flight, diverse and adaptive workflows succeeded (evidence validity only). FULL 48210190213 pending behind prior run 48206002893. Adaptive run 48210190190, evaluator job 147988196811, exact SHA: evidenceValid=true, screeningCandidate=null, FURTHER_REMEDIATION_REQUIRED. LRU worst aggregate 7.1354%, worst segment 24.5833%, median rank/success 0.629609, median cold success P95 437.112819ms; adaptive 9.0104%, 29.5833%, 0.614120, 518.6992345ms. Reject adaptive promotion, not a waiver of policy acceptance.

PR23 reviewed head a3b17457639b92870fdcf45f1ab1dfef2c989cec: project run 48210979727 admin/mobile/backend PASS; pipeline Ruff formatter failure only in verify_resource.py. Paired run 48210979833 six jobs active, no evaluator verdict at checkpoint. Cannot select fairness ON/OFF or declare final freeze complete. Preserve this run; use commit-specific concurrency for new fairness CI. Formatting and evidence-only changes, no runtime modification.

## Frozen experimental envelope, not production configuration

Standard test profile: PostgreSQL 2 CPU/2GiB, ES 2 CPU/2GiB, app 768MiB JVM heap/2 logical CPUs; pool 5, cold permits 2, early admission true, wait 500ms, max waiters 16; page window and single-flight true; adaptive false, work memory 0, EXISTS guard false. Fair admission is the sole experimental dimension. All runtime defaults remain unchanged (optimization flags false, cold limit/wait/waiters 0). No new resource budget, retry, threshold waiver or migration.

## Consolidated checker

Explicit --policy fairness retains historical adaptive rejection from pinned completed run and exact SHA as decision evidence, NOT current-head acceptance. Requires current-head fairness workflow and evaluator artifact with 12 paired arms, six per policy, nonnull eligible candidate, all original references and <=10% aggregate and each segment, exact SHA, HOLD production/merge. Other exact-head project/FULL/offline/mixed/resource/window/flight/diverse checks remain mandatory. Default adaptive mode preserved. Historical artifact expiry/missing evidence fails closed. Do not interpret successful workflow or historical rejection as production approval.

After all pairs complete: inspect evaluator and per-pair raw evidence. If neither policy qualifies, stop optimization loop and request explicit PO decision on realistic SLA/resource budget, with QA. If one qualifies, freeze selected fair flag as screening configuration only and run final regression workflows on exact candidate head; not yet enabled on this branch. No production/merge authorization. Real HSK1 rights/ZIP/migration UAT, operational readiness and independent QA remain HOLD.
