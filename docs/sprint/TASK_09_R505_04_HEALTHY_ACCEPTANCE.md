# R505-04 — Healthy Performance Acceptance

Status: gated synthetic measurement, not real HSK1 or release approval.

## Retained failure on fc7220d

CI 48242146798: plan and formatting passed; missing-index smoke passed both policies. Healthy control returned 100/100 correct HTTP results with 80/80 ES search routes; candidate also returned 100/100 correct HTTP results, zero 503 and zero connection timeouts, but only 79/80 ES search routes, one remote_or_integrity_failure and one SQL cache hit. Raw artifact 16253929449 (both cells) was inspected. Candidate P95 cold/warm/detail 127.37/120.02/122.10ms versus control 123.47/115.81/110.13ms; 20s smoke and only 9–20 requests per segment, NOT performance acceptance. Proxy access log has one fewer POST; this does not establish whether the cause was connection establishment, remote I/O or validation. No threshold or route proof relaxed, no production change.

## Remediation and run

Record abnormal healthy wave numbers and route-counter deltas; retain correctness and full group metrics even when routing assertion fails. Diagnostic R505-only proxy logs I/O exceptions; JDK HTTP client error diagnostics enabled for synthetic loopback traffic. R4 proxy unchanged. Do not treat this instrumentation as a fix for the unknown root cause.

The workflow runs exact-head unit/formatter/evaluator tests and both original smoke scenarios first. Only if all succeed, run 6 paired healthy jobs (5/10 clients x 3 rounds, control/candidate serial on each same runner, alternating order in round 2). 12 full cells x 1200 attempts = 14400 attempts; 240/120 seconds; exact per-group thresholds unchanged. Full all-scenario manual mode remains separate. No repeated reruns until green. If smoke fails, healthy full is blocked, and evidence evaluator records HOLD.

Independent Python evaluator recomputes each group's successful and all-attempt P95 from raw samples, verifies 0 errors/503, exact planned group counts, paired schedules, distinct synthetic release and ES cluster IDs, route success, durations and Maven exit status. Missing or failed evidence cannot pass. It is not independent human QA and does not verify ranking itself (Java seed oracle does). PG/ES resource caps, peak and OOM evidence still required in R505-06; no policy activation, real dataset gate closure, or merge. Keep original and successor workflow artifacts for review.
