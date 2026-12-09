# R4.07 — Production resource sizing, pool and outage budget verification

Candidate screening only. Base PR19 a07e5126b38db6cd93143cbea92d0c06da995e10; R4.06 formatting-only corrections applied from pinned formatter diagnostics. Separate draft preserves both earlier FULL runs. No production runtime, migration, feature flag or threshold change.

## Controlled resource envelopes

| Profile | PostgreSQL cap | Elasticsearch cap / heap | JVM heap / affinity |
|---|---|---|---|
| lean | 1 GiB / 1 CPU | 1.5 GiB / 512 MiB / 1 CPU | 512 MiB / 1 logical CPU |
| standard | 2 GiB / 2 CPU | 2 GiB / 1 GiB / 2 CPU | 768 MiB / 2 logical CPUs |

PostgreSQL and Elasticsearch receive real Docker CPU quota and memory/no-swap caps; evidence reads cgroup v2 CPU/memory settings, peak and OOM counters. Maven/test JVM is pinned to an allowed CPU set and fork heap bounded; JVM native memory, Maven and load generator share host resources, so this is NOT a total application cgroup limit or an isolated VPS simulation. GNU time maximum RSS is command-level diagnostic only. Memory peaks include initialization, fixture build and recovery, not just steady-state. Database bytes and recovered ES primary store are logical footprints, not volume provisioning or backups.

Each profile crosses pool 5/10 and early OFF/ON (eight cells). Same 50K synthetic singleton dataset, 30 waves, 20 simultaneous HTTP calls, 16 unique cold pages, two warm searches and two details, admission limit 2, actual missing ES index and recovery. Existing mixed correctness assertions and R4.06 SQL probe remain intact; default historical tests are unaffected. No retries or artificially reduced work. Per-cell evidence is bound to exact SHA.

## Screening budget (proposed, not approved)

Mandatory evidence: actual configured CPU/memory limits, CPU usage, positive peaks/storage, no OOM, no Hikari timeout, all 60 warm and 60 detail responses successful, explicit 200/503 for cold requests with at least one success, recovery, all 600 SQL samples. Missing or invalid evidence fails CI. Diagnostic proposals: warm all-attempt P95 <=200ms, detail <=150ms, cold 503 <=10%, DB/ES peak <=80% cap, historical SQL reference counts. Diagnostic misses are reported, not converted to success or silently relaxed. The verifier reports REFERENCES_NOT_MET when any is missed; productionVerdict remains HOLD even if all references are met. Cold rejection is measured independently from latency.

## Interpretation and production follow-up

Compare same profile/pool/early cells; select smallest envelope only after repeatable measurements and agreed budget. Increasing pool is not a substitute for database capacity. DB connection budget for N application replicas must include N * pool plus reserved admin, worker and migration connections; do not consume the entire SHOW max_connections. No guaranteed VPS sizing, pricing, or user capacity can be derived from this fixture. Need controlled healthy steady load, sustained outage/slow ES, multi-release/media/offline concurrency, realistic actual HSK1 migration UAT, publication peak, backup/WAL retention, separate application RSS/cgroup, production environment topology, operational alerts and independent QA before launch. Resource branch runs focused sizing and Project CI; consolidated exact-head FULL/offline regression remains required before merge. No change to existing R07.17 evaluator.
