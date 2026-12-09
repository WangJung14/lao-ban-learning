# R4.08.09 — Adaptive cache policy and final search performance acceptance

## Exact-head R4.08.08 evidence

PR22 2f93adbfe932c6a09b2da3fc82f75dcd5d49e8be. Mixed run 48200496909 6/6 success, window 48200496883 4/4, flight 48200496849 4/4. 33,600 measured requests in these workflows. Project 48200496879 admin/mobile success, backend/pipeline failed formatting (jobs 147951332139, 147951332690); exact Java diff and Python formatting adjustments applied, new verification required.

| Fault/policy | Cold 200/1920 | 503 | Ranking calls | Warm/detail P95 ms | Evictions | References |
|---|---:|---:|---:|---:|---:|---|
| missing/baseline | 1458 | 462 | 1327 | 43.63/78.19 | 1264 | not met |
| missing/window | 1568 | 352 | 975 | 48.03/119.69 | 851 | not met |
| missing/flight | 1920 | 0 | 1211 | 48.85/76.88 | 1148 | met |
| slow/baseline | 905 | 1015 | 824 | 57.94/145.11 | 761 | not met |
| slow/window | 1539 | 381 | 945 | 65.43/129.45 | 821 | not met |
| slow/flight | 1865 | 55 | 1159 | 59.81/120.52 | 1092 | met |

Jobs 147951503238, 147951503657, 147951503274, 147951503394, 147951503494, 147951502941 respectively. All six evidence-valid, no pool timeout/OOM, protected 480/480 per cell, exact post-commit rights checks, pollution 80 keys and target reload, recovery. Slow/flight segment 503 counts: sequential 1/720, random 2/480, selective 29/360, missing 23/240, language 0/120. All under 10%, but only one observation per fault/policy. Ranking calls per success 0.631/0.621 flight vs 0.910 baseline; raw total calls not directly comparable with different success counts. Evictions alone do not prove harmful pollution, since more completed requests generate more entries. Current window+flight is provisional reference, not production approved.

## Adaptive alternative
Feature search.sql.adaptive-cache / SEARCH_SQL_ADAPTIVE_CACHE default false; requires page-window enabled. Same immutable cache keys and live authorization, same 64 total entries and per-entry text/item limits. Prefer evicting empty pages (including out-of-range pages) and cap them at eight; positive entries may borrow the entire quota. On insertion, trim oldest empty if empty count exceeds eight; if total exceeds 64, evict oldest empty first, otherwise oldest positive. No extra cache, unbounded frequency map, TTL or database work under lock. Empty entries cannot evict positive entries. Positive entries can still evict one another. Tradeoff: repeated absent queries may have more misses; no new claim about memory or throughput. Fixed-tag empty_evicted metric counts actual empty eviction only in adaptive mode. No ranking, SQL, security, release or default configuration change.

## Experiments and decision
12 cells: adaptive off/on x missing/slow x 3 independent runner repeats. Same mixed workload and resource profile as R4.08.08, window+flight both on, 28,800 measured attempts plus diagnostic calls. Preserve existing correctness, resource, timeout, recovery, rights and SQL evidence. In adaptive mode 80 empty keys must leave target positive payload cached, zero ranking reload and all pressure evictions empty; 80 distinct positive keys then evict target and exact replay requires one ranking. Default control still requires one reload after empty keys. Three unit tests on quota and default behavior. No threshold relaxation.

Selection evaluator checks exact SHA, all 12 artifacts, workload/segment and protected accounting, required jobs successful. Both policies must satisfy existing diagnostic references on every cell and each segment <=10% 503 (additional conservative screening criterion, not approved production SLA). Prefer current simpler policy if both qualify unless adaptive has no worse worst-segment rejection and at least 10% lower median ranking calls per cold success. If only adaptive qualifies choose it as screening candidate; if neither qualifies select none. These are authored provisional engineering criteria, not PO-approved SLA. Independent runner repeats not same-runner paired workload. No automatic production or merge promotion. New verifier and selection tests pending CI.

## Consolidated acceptance
Enable exact-head FULL search, offline package, original mixed and resource regression on PR22 branch, retaining default-off runtime settings in original workflows; adaptive experiment exercises both candidates explicitly. Consolidated read-only verifier requires previous pinned ancestry and the exact-head repeated adaptive selection artifact, valid candidate and every-cell/segment references. Automated evidence complete never implies production approval; human gates actual HSK1 rights/released ZIP, native security, operational multi-instance capacity, backup/recovery/retention, independent QA and explicit merge authorization remain HOLD. Previous diagnostics may still show resource limitations; final selected configuration has not been accepted. No merge/deployment or migration.
