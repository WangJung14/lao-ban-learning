# R505-06 — Resource Consumption Acceptance

2026-12-09. Source runtime/harness SHA d23391839ed0618ef42db33aac54b65cdcacec60, workflow run 48247783427, attempt 1. Separate review-only workflow; no new benchmark workload, no runtime changes. At implementation checkpoint, plan/transport and both smoke jobs passed; full Healthy was executing and Fault was gated. Previous run 48245989966 had 11 integration cells pass and one candidate not started due to container name conflict. Do not promote incomplete or smoke results.

## Criteria

- Exactly 60 full cells (12 Healthy + 48 Fault/Recovery), 1200 attempts per cell, exact source SHA/run, fresh release/ES cluster/container identities, all workload identities present. Both policies measured, per-cell results retained. No averaging across rounds or scenarios. Match each resource row to performance verdict row by scenario/client/round/policy/release ID.
- Approved PG and ES limit 2 GiB each. Peak <=80% of limit (integer comparison peak*5<=limit*4), zero cgroup oom/oom_kill/oom_group_kill events; Docker ES OOMKilled=false; no detected JVM OOM log or killed process; zero Hikari connection timeouts, successful Maven exit.
- ES CPU quota 2 cores, JVM max heap 768 MiB as existing configuration. Record app process CPU during measured interval, ES lifetime CPU/throttling, end heap and GNU time reported maximum RSS for the Maven invocation. No newly invented CPU or RSS threshold. PG CPU and isolated JVM peak RSS were not captured in the source artifacts; they remain diagnostic gaps, not claimed measurements. PG memory.peak/events represent container start through end of workload (before post-load recovery); ES memory.peak/events represent container start through post-test collection. No claim of peak across every PG recovery transition or absence of all possible OOMs beyond collected evidence.
- All required fields missing/invalid, wrong caps, stale SHA, reused identities, failed process, incomplete run or matrix => HOLD. A per-policy combined pass requires all 30 resource cells AND both same-source independent performance verdicts pass for that policy. No production configuration selection or merge approval.

## Smoke checkpoint (source artifact 16257054889)

Healthy 5 clients, round 1, 20-second SMOKE, control PG peak 143810560 bytes, ES 1517006848 bytes; candidate PG peak 142577664, ES 1521496064. Both caps 2147483648 bytes; zero OOM events and connection timeouts, ES OOMKilled false. Smoke only, not acceptance. No reason to reduce ES memory yet.

## Execution

Workflow checks its diff against source SHA; only resource scripts, workflow and this document permitted. Unit tests first. Collect pinned source run metadata and artifacts (run_attempt=1), with bounded CI prerequisite check, without re-running existing benchmarks. Preserve partial evidence if source is incomplete; source completion is necessary even if artifact count looks complete. Recompute limits, retain each cell, worst observed peaks and exact-head performance join. Upload verdict even on HOLD and exit nonzero on combined failure. The source run remains immutable; if source changes or a new benchmark becomes necessary, explicitly repin with reviewed lineage instead of substituting old data.

R505-06 is synthetic only. Real HSK1 publication/offline, full recovery resource coverage, production sizing and independent QA remain unresolved. Merge develop HOLD; no changes to real data.
