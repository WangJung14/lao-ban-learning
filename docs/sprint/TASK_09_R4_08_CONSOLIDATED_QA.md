# R4.08 — Consolidated integration and gate resolution (2026-12-08)

## Exact lineage and baseline evidence

Candidate branch feature/task09-r4-resource-sizing, previous head 55323963b9a6a6bd73779df9778183ec4784d499. Develop 9aa59488d723a5b4ea44092354fe588de4fd8b43; compare showed 349 ahead / 0 behind before R4.08. GitHub compare returned 300 files (API limit, not full changed-file count).

Stack (all drafts; preserve refs):
- #15 5f6b862aa961df7717cbb3747ba3cda89970f56f (Task 08/08B)
- #16 b6cb7ac3ec88049b0984ca310bb6d62e2254c78e (Task 09 design)
- #17 47958cebb707ba1f2e9108bbc2e11ccd427af8bf (R4.01–03)
- #18 7d9cdb8b167d664567c65ad0cdd372a702440b78 (R4.04–05)
- #19 a07e5126b38db6cd93143cbea92d0c06da995e10 (R4.06)
- #20 candidate (R4.07–08)

#17 FULL run 47984677917: 101 rows, 0 failed, scoped/warm targets met, controls/baseline OK; evaluator explicitly HOLD. #18 Project/offline/mixed 8 cells PASS; FULL 48052308407 running at inspection. #19 mixed 8 cells and offline PASS, Project backend formatting FAIL, FULL 48054013936 running; 30-wave measured max SELECT cold success 5/warm 4/detail 7, cold 503 early OFF 4 / ON 1, zero reference exceedances in inspected 4 cells. #20 Project backend formatting FAIL at 5532396; resource workflow 48055935344 pending. Exact pinned formatter diagnostics applied to candidate; not a waiver or proof of new CI success. Previous evidence cannot substitute for exact final SHA.

## Gate ledger

| Gate | Status at author observation | Closure requirement |
|---|---|---|
| G01 stack lineage | Candidate ancestry observed | Verify all six pinned ancestors and current develop before merge |
| G02 Project regression | HOLD | Exact head 4/4, formatter intact |
| G03 FULL search | HOLD | Exact head FULL, original 101-row evaluator, zero failed rows, controls/baseline and warm targets |
| G04 Offline | HOLD | Exact head all three jobs, synthetic ZIP verification; flags disabled for local/test |
| G05 Mixed SQL / recovery | HOLD | Exact head eight cells, per-request SQL, 200/503 parity, zero timeouts; reviewed max reference evidence |
| G06 Resource/outage | HOLD | Exact head eight bounded cells, verified caps/peaks/no OOM, approved resource and outage budget; diagnostics misses not waivers |
| G07 Real HSK1 / rights | HOLD | Actual candidate V30 DB migration/coverage 504 words, 300 Han/stroke, 828 links, 504 audio, real ZIP and rights evidence; previous operator PASS belongs to earlier baseline |
| G08 Production operations | HOLD | Sustained and slow-ES outage, multi-release/media load, actual application RSS/cgroup and host capacity, publication peak, retention/checksum/least privilege, backup/restore |
| G09 Task09 decisions | HOLD | CF03/04/05/06/07 language/native/security/FSRS/real data/freeze approvals; design probes not production implementation |
| G10 Independent QA/PO | HOLD | Independent review and explicit PO acceptance; no self-approval |
| G11 Final merge | HOLD | Explicit authorization, exact head and develop re-check, reviewed consolidated diff; no destructive cleanup |

CF07 prior real corpus findings (14 attached erhua parse rejections, 21 non-NFC Vietnamese fields, 290304 bytes > 262144 raw closure cap) remain explicit design blockers unless separately accepted/remediated. CF04 actual native/SQLite crash and FSRS upgrade decision, CF05 native possession and durable issuer, CF06 research transaction evidence not production runtime, CF07 actual released ZIP/media/rights and restore, and language/security review remain open. Do not silently promote research or change policies.

## Candidate execution

Enable Project CI, original FULL, offline, mixed and resource screening on #20 same head. Keep earlier full runs untouched. Consolidated evidence checker validates the five exact-head workflow records and local downloaded artifacts; CI success alone is not approval. It reports HOLD for absent/failed evidence and retains human gates even after automated checks pass. Use `python scripts/r4/verify_consolidated.py --help` for input format. No production code/migration/default flag changes in R4.08. No merge, PR closure, ref deletion, decision freeze or 09E.02 implementation authorization.

After final exact-head CI, download required artifacts, run checker, record independent QA and PO review; rerun actual HSK1 on the final candidate where applicable. If any gate misses, remediate or explicitly approve a documented scope exception before rechecking. Do not claim a production-sized VPS from the synthetic resource profiles. The final merge may use a single reviewed consolidated PR to develop (or explicitly reviewed stack sequence) only after authorization; do not close/delete source branches until lineage and resulting merge are verified.
