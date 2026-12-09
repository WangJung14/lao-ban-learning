# R07.08 — Broad Search Execution Optimization

## Evidence and remaining bottleneck

R07.07 exact HEAD 43cde2f62253902246f34fb9fd52e3b2bcad0b79, Project CI 47428033408: 4/4 jobs success, 187 backend tests, 186 passed, one Windows-only skip, zero failures/errors. Validator tests 5/5 pass. All three catalog jobs succeeded on screening run 47428033403; pool sweep/final evidence gate not completed when inspected. Do not interpret execution success as NFR acceptance.

50K/20 readers (pool 5) from job 145373584875: selective/broad/single-letter/missing/deep P95 80.45/1524.67/2289.27/27.54/1604.77ms, zero errors, broad/single/deep only 88/65/85 requests. Actual ranked SQL plans:

| Term | Execution ms | Shared buffer hits | Temp written blocks |
|---|---:|---:|---:|
| needleunique | 4.317 | 292 | 0 |
| common | 217.244 | 156800 | 1060 |
| a | 313.504 | 178904 | 2041 |
| absenttokenxyz | 0.588 | 156 | 0 |
| deep | 228.965 | 156800 | 1539 |

Prior R07.06 runner measured 322/442ms for common/a with the same hit and temp counts. Rights loops already one; repeated membership work and wide intermediate rows remain. Cross-run time comparisons are indicative, not controlled same-runner measurements.

## Design and proof boundary

For explicit releaseId without topicId, choose a compact ranked path. Materialize scoped_projection from live eligible_releases, join exact V2 projection marker and require matching seal digest/counts. Direct release predicate remains bound; scalar scope predicate ensures no candidate can escape visibility. The existing preflight scope and projection readiness queries remain. Read transaction isolation unchanged.

V21 release membership/snapshot seal guards prevent changes after seal; V26 projection insertion guard checks all keys against exact word/character membership and revision before marker is committed, marker FK is deferred, marker and keys immutable and insert guard prevents additions after finalize. For a managed finalized projection, every matching key therefore already has valid sealed membership. No need to read membership for each candidate. This is an invariant-based optimization, not removal of authorization. For unsealed legacy/demo use CASE with exact release_words membership EXISTS, and only WORD entities. No topic shortcut: topic filters still use original exact membership and links. Global path still chooses cross-release winners and preserves old dedup.

Group compact rows by entity type, stable ID, revision; keep highest rank_key. Release ID/level metadata constant within one release, attach only after page selection. Page order rank_key DESC, entity_type DESC, entity_id; equivalent to original because level/order are constant. Keep exact COUNT over all best candidates, including empty pages; no candidate cap, approximate count, cache, OFFSET contract change, scoring change or new migration. Reuse existing hydration by pinned revision. Keep parameterized literal verification, GIN and rank labels. Legacy readiness preflight remains fail closed on stale membership.

## Verification

Existing independent Java oracle (210 combinations plus pagination), rights revoke/restore, wrong digest, archive, retire and immutable-key guards retained. Scoped plan assertion checks compact GROUP BY and zero executed membership scans on managed release; topic path explicitly must retain membership joins. All benchmark datasets additionally check independent deterministic broad-result IDs derived from synthetic seed sequence on first/deep/last/empty pages, exact total, type, match label, release and revision. Benchmark records membershipScanLoops from actual EXPLAIN ANALYZE and requires zero for scoped managed plans. Final validator rejects missing/nonzero membership loop evidence; synthetic validator fixtures updated.

## Acceptance boundary

This change targets only explicitly scoped no-topic searches, not global/topic latency. No unmeasured global search NFR claim. Broad exact counting and grouping may still be expensive; measure plans and latency before pursuing further optimization. No production settings changed, no real HSK1 data used. Full benchmark, cold-cache/media metrics, per-request SQL budget, live verifier, local upgrade UAT and independent QA remain open. Keep PR #14 draft and QA08-001 open; HOLD MERGE until measured criteria and QA pass.
