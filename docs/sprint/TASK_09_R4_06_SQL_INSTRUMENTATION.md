# R4.06 — Per-request SQL instrumentation & query budget verification

Baseline: PR18 commit 7d9cdb8b167d664567c65ad0cdd372a702440b78. Separate stacked draft preserves the running R4.05 FULL evidence. No main/develop merge, no schema or production runtime change.

## Measurement contract

- Test-only conditional configuration activated by r4.mixed. It wraps JDBC connections/statements from the benchmark Hikari pool, uses an outer synchronous servlet filter and an opaque registered test token to correlate the HTTP client with the server-side request thread. The token is not exposed in the evidence, and no SQL text, parameters, personal data or authentication headers are recorded.
- Count attempted execute/executeQuery/executeUpdate/executeLargeUpdate and batch execution calls, including failed calls. Preparation, binding, transaction management, connection acquisition, driver-internal operations and result fetching are excluded. Each batch execute is one invocation, not one statement per row. SELECT/WITH is a lexical diagnostic aligned with the historical pg_stat_statements prefix, not a full SQL parser. Counts do not include unwrapped driver operations, database trigger-internal SQL or asynchronous/background work.
- Fail closed on missing/duplicate probe correlation, real PostgreSQL two-execution self-check, missing HTTP samples, incorrect responses, recovery regression or leaked pending tickets. Unit tests cover preparation, direct/prepared execution, failure, batch, thread reuse, concurrent isolation and duplicate tokens.
- Mixed workload captures each status-separated cold/warm/detail request (including rejected 503), max total execution attempts, max and P95 SELECT calls, reference exceedance counts, plus initial cold/detail, Elasticsearch, fallback and recovery samples. Extra single-request controls cover global/scoped search, missing, browse, words search, word/character detail and reverse lookup. Raw sanitized per-attempt records are in mixed JSON artifacts; stdout excludes raw rows.
- The mixed burst maximum is scoped to those requests, not all production traffic. Extra control samples are separately reported. Full historical paired performance benchmark remains uninstrumented, preserving its original timing/evaluator. Instrumented mixed latencies include probe overhead; do not compare with uninstrumented results as if identical.

## Budget verification and release decision

Historical 5 SELECT (search/browse/reverse) and 8 SELECT (detail) are mean budgets, not approved hard per-request limits. Compare measured max against these numbers as diagnostic references only; emit WITHIN_REFERENCE or OVER_REFERENCE and exact exceedance counts, without weakening original evaluator or inventing a new production gate. The mix acceptance boolean means existing correctness/recovery and measurement checks passed, not budget approval. Production maximum limits, 503 policy, resource budgets, actual HSK1 exact-head UAT, async/driver bypass coverage and independent QA are not approved by this task. No production instrumentation or feature activation.

CI must run Project CI, mixed 8 cells, offline and full search acceptance on the final head. Review exact SHA and actual per-request data before signing off; use this report to set approved maxima or identify further query optimizations.
