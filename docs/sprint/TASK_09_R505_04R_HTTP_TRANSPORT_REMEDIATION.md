# R505-04R — HTTP Transport & Benchmark Proxy Remediation

2026-12-09. Remediation is limited to the R505 loopback benchmark proxy and test harness. No production Java, R4 proxy, database, corpus, thresholds, runtime flags, or candidate PR23 change.

## Evidence and hypothesis

Healthy source 6d8202acbd3448adc904bb196f04b00f89d71f9b, run 48243475828: 12/12 measured cells, 6/6 5-client cells passed, 0/6 10-client cells passed strict route proof. Verdict HOLD (artifact 16256580823). Fault run 48244913571 correctly blocked. Six 10-client cells had 7200 correct HTTP responses, zero 503 and all approved group P95s met; 19/6480 search routes fell back unexpectedly. Round 1 artifact 16255317636: control 1076/1080 ES successes, candidate 1078/1080. JDK log shows ConnectionExpiredException, IOException header parser received no bytes, EOFException on loopback :19211. Proxy access logs contain 1077 and 1079 successful POSTs respectively including the one premeasurement request; no logged upstream/response I/O failures. This localizes the observed symptom to pre-response transport, not conclusively to backlog or persistent connection handling. Source inspection: legacy ThreadingHTTPServer default backlog 5 and HTTP/1.0 handler; concurrent waves can exceed that backlog and churn connections. Both are test infrastructure weaknesses. No claim of proven root cause until controlled evidence and full retest.

## Correction

Use explicit HTTP/1.1 response framing with exact Content-Length, normal persistent connections, TCP_NODELAY, bounded idle socket timeout, backlog 128, and clear connection termination on malformed requests/faults. Reject ambiguous lengths and transfer encodings. Bind loopback only; forward exactly once to loopback upstream; preserve status and JSON response (including missing index), no retry, no fake 200. Transport mode still disconnects, slow still sleeps 2500ms, invalid mode fails closed. New /healthz checks mode and returns actual 200; workflow no longer accepts arbitrary 501 readiness. Original R4 proxy untouched.

## Controlled transport regression

Use a synthetic echo upstream, direct vs old proxy (exact old code except ephemeral upstream port) vs corrected proxy, shared Java 21 HttpClient with same 500ms connect/2s request timeout as ES reader, 10 concurrent requests/wave, 120 waves; 1200 requests per route. Validate unique request body, status, exact echoed content, exact upstream counts, no duplicate/missing attempts for direct/corrected. Record old behavior without forcing a nondeterministic failure. This is an isolated synthetic transport experiment, not a reproduction of the full application/ES CPU load. Also verify same persistent connection, missing-index status/body, malformed framing rejection, explicit transport disconnect/recovery, slow mode and readiness. No application changes. CI retains logs; proxy tests must pass before smoke; smoke must pass before all 12 healthy cells. The new exact-head healthy evidence supersedes neither the old failure nor 50K HOLD until evaluated.

## Remaining gates

Finding R505-F01 remains OPEN until review of transport experiment and full healthy rerun. R505-05 workflow still pins the failed predecessor run deliberately; only update pinned SHA/run after new healthy verdict passes and review lineage, then execute fault matrix. No real HSK1 or merge approval. Resource evidence remains R505-06. Preserve old and new artifacts.
