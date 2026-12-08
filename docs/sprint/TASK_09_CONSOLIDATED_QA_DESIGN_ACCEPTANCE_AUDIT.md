# Task 09 — Consolidated QA & Design Acceptance Audit
2026-12-08 | **HOLD — author technical audit, independent QA NOT PERFORMED**
Audited exact PR16 e69deeeae5e5b125c1d34fcefa5b6ace54e6a96f; PR15 5f6b862aa961df7717cbb3747ba3cda89970f56f. Both draft. PO 14/14 and CR09-01 scope approved. No runtime or merge authorization. This is an evidence-based self-audit and independent reviewer handoff, not a QA signature. Audit changes only research probes and docs.
## Evidence inspected
- D1 final design exact e69deee: run 47958824401 standard OpenAPI PASS 17 ops/76 schemas/27 negative shape cases; historical regression 47958824445 2/2. Not an HTTP execution.
- D1 fence c3afe82: run 47957543187 61/61 JUnit on actual PG17.12 baseline V1–30; synthetic review pins, not full item ledger. Source review confirms research-only aggregate validation, existing import/draft/offline writer exceptions.
- D1 manifest e6d5042: run 47862592348 40 negative Node +4 ZIP; actual synthetic companion ZIP 497016 bytes, expanded 5550745, catalog synthetic 1000000; not real package acceptance. D1 parity 1d8444e: 35 boundary vectors/7886 records same digest, no native parity.
- Integration exact 5f6b862: release verdict artifact 16037417804 run 47757244371 inspected actual release-verdict.json, SHA pin exact, FULL pool5, 101 measurements, scoped/warm PASS, baselineOk/controlsOk true, merge HOLD. Two failed rows explicitly identified below. Prior Project/Offline CI 4+3 and search required 9, not combined design runtime.
- Independently read actual private source bytes in current session: SHA256 f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2, 70574 bytes, 504 unique words/IDs 1–504, 300 unique characters/828 positions, 21 VI non-NFC. No raw source committed. Prior syntactic reading 504/504 incl 14 suffix; no fresh media, actual DB or rights validation.
## Benchmark exception resolution
| Dataset | Engine/scenario | workers | P95 ms | P99 ms | mean SQL | failure |
|---|---|---:|---:|---:|---:|---|
| 10000 | PG globalSearch | 20 | 655.270678 | 897.965426 | 3 | P95 |
| 50000 | PG globalSearch | 20 | 3501.652660 | 5290.522543 | 3 | P95 |
Both errorRate 0. Evaluator explicitly permits comparison PG P95 misses when baseline correctness/availability and ES/control rows pass. Do not treat as ES failure or automatic merge clearance. Need cold/mixed/media, per-request maximum SQL (not mean), production resources and outage load shedding, retention/checksum/least privilege, actual local UAT, independent review. No broad warm optimization without evidence.
## Findings and reproduction
[Machine-readable register](../spikes/09S.02/qa-audit/audit-register.json): 12 findings (8 High, 4 Medium; severity prioritizes potential production impact, no deployed vulnerability asserted). Five executable repro candidates: QA09-01/02 host CF05 isolated trust inputs, QA09-03/04/05 schema-only response contradictions. CI green means reproduction succeeded, not acceptance or fixed issue. Existing D1 verifies cap during distribution; finding 02 is cross-boundary invariant gap with injected packageVerified, not bypass of actual ZIP verifier. QA09-05 was already noted as semantic check pending; now concrete repro. Remaining seven are known/verified evidence/design gaps, not seven new bugs. No intentional remediation in this audit.
## Gate disposition and handoff
| Gate | Audit disposition |
|---|---|
| D0 | HOLD detailed policy and independent reviewer |
| D1 | HOLD QA09-03–07; reconcile exact digest formulas/ledger/writer graph and review duty |
| G-INTEGRATION | HOLD QA09-08/09, actual local HSK1 and independent acceptance |
| G-CORE | HOLD actual reviewed content/media/package not generated |
| G-QUIZ | HOLD QA09-10; syntax not linguistic review |
| G-MEM | HOLD actual native durability, approved scheduler/upgrade policy; known rollback and v6 divergence |
| G-SECURITY | HOLD QA09-01/12; signed issuer/native trust/review |
| G-RECOVERY | HOLD QA09-11 and actual restore |
| G-RESOURCE | HOLD QA09-02/09 and actual package/low-end device performance |
No changes to DEC register status. D0/D1/G-INTEGRATION are current entry prerequisites; no silent gate split. Native features not yet implemented; distinguish future release proofs from design proof only via explicitly approved revised gate policy.
## Targeted remediation sequence
R1 contract/security consistency: QA09-01–05, tests reject current repros; unify canonical report/approval/rights digest with exact decision identifiers (QA09-06). R2 scoped transaction/duty/ledger design review (QA09-07/12), no new unrelated spike. R3 evidence and baseline: authorized branch reconciliation, actual integration/HSK1/media/rights/restore and cold/mixed/resource tests (QA09-08–11); group local tests when feasible. Independent QA/reviewer replays exact evidence and records identity/date, outcome and remaining risk; no author signoff. Stop opening arbitrary research; only targeted confirmed findings. 09E.02 remains blocked until entry gates accepted. No production.
