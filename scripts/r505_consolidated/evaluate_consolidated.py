"""R505-07: fail-closed consolidated evaluation of pinned synthetic MVP evidence.

Reconciles exact-head Healthy (12 cells), Fault/Recovery (48 cells), and Resource
(60 cells) verdicts from immutable CI artifacts without re-running benchmarks.
Independently recomputes per-group counts, P95 latencies, controlled 503 rates,
resource bounds, OOM checks, and policy eligibility from raw samples and cgroup
files, requires complete raw verification (60/60 raw paired cells) before any
gating PASS verdict, and never trusts upstream PASS flags when they contradict
underlying metrics.
"""

from __future__ import annotations

import argparse
import json
import math
import re
from collections import Counter
from pathlib import Path
from typing import Any

SHA_PATTERN = re.compile(r"^[0-9a-f]{40}$")
CID_PATTERN = re.compile(r"^[0-9a-f]{64}$")
UUID_PATTERN = re.compile(r"^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$")
OOM_LOG_PATTERN = re.compile(
    r"java\.lang\.OutOfMemoryError\b|GC overhead limit exceeded|"
    r"Java heap space|Cannot reserve .* bytes of direct buffer memory",
    re.IGNORECASE,
)

POLICIES = ("control", "candidate")
COLD_SEGMENTS = ("sequential", "random", "selective", "missing", "language")
RAW_GROUPS = (*COLD_SEGMENTS, "warm", "detail")
ALL_GROUPS = (*COLD_SEGMENTS, "cold", "warm", "detail")
FAULT_SCENARIOS = ("missing", "transport", "slow")
ALL_SCENARIOS = ("healthy", "missing", "transport", "slow", "recovery")
CLIENTS_LIST = (5, 10)
ROUNDS_LIST = (1, 2, 3)
EXPECTED_HEALTHY_CELLS = 12
EXPECTED_FAULT_CELLS = 48
EXPECTED_TOTAL_CELLS = 60
ATTEMPTS_PER_CELL = 1200
EXPECTED_TOTAL_ATTEMPTS = EXPECTED_TOTAL_CELLS * ATTEMPTS_PER_CELL
MEMORY_LIMIT_BYTES = 2 * 1024**3
JVM_MAX_HEAP_BYTES = 768 * 1024**2
RECOVERY_PROBE_GUARD_MS = 45_000.0
OOM_REQUIRED_KEYS = ("oom", "oom_kill")
OOM_CHECK_KEYS = ("oom", "oom_kill", "oom_group_kill")
ES_CPU_REQUIRED_KEYS = ("usage_usec", "nr_periods", "nr_throttled", "throttled_usec")
CPU_SECONDS_TOLERANCE = 1e-6
MAX_BOUNDED_INT = (1 << 63) - 1

MISSING_DIAGNOSTIC_EVIDENCE = [
    "PG CPU usage was not captured in source benchmark artifacts",
    (
        "Isolated JVM peak RSS was not captured "
        "(GNU time reports timed Maven invocation maximum RSS only)"
    ),
    (
        "PG memory.peak covers container startup through end of timed workload, "
        "not post-load recovery transitions"
    ),
    "Real HSK1 publication, search parity, and offline ZIP remain BLOCKED on rights",
    "Production sizing, independent human QA sign-off, and 50K scale remain HOLD",
]


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def load_json(path: Path) -> dict[str, Any]:
    return json.loads(path.read_text(encoding="utf-8"))


def read_stripped(path: Path) -> str:
    return path.read_text(encoding="utf-8").strip()


def parse_unsigned(text: str, name: str, positive: bool = False) -> int:
    require(bool(re.fullmatch(r"[0-9]+", text)), f"invalid {name}")
    value = int(text)
    require(int(positive) <= value <= MAX_BOUNDED_INT, f"invalid {name}")
    return value


def parse_counters(text: str, name: str, required: tuple[str, ...]) -> dict[str, int]:
    result: dict[str, int] = {}
    for line in text.splitlines():
        parts = line.split()
        require(len(parts) == 2 and parts[0] not in result, f"malformed {name}")
        result[parts[0]] = parse_unsigned(parts[1], name)
    require(set(required) <= set(result), f"missing {name} counters")
    return result


def parse_timed_value(report: str, name: str) -> int:
    matches = re.findall(
        r"^\s*" + re.escape(name) + r":\s*([0-9]+)\s*$",
        report,
        re.MULTILINE,
    )
    require(len(matches) == 1, f"missing/ambiguous GNU time {name}")
    return parse_unsigned(matches[0], f"GNU time {name}")


def is_exact_int(value: Any) -> bool:
    return type(value) is int


def safe_int(value: Any) -> int | None:
    if type(value) is int and -MAX_BOUNDED_INT <= value <= MAX_BOUNDED_INT:
        return value
    return None


def safe_float(value: Any) -> float | None:
    if isinstance(value, bool):
        return None
    if type(value) is float:
        return value if math.isfinite(value) else None
    if type(value) is int:
        if abs(value) > MAX_BOUNDED_INT:
            return None
        try:
            converted = float(value)
        except OverflowError:
            return None
        return converted if math.isfinite(converted) else None
    return None


def is_finite_number(value: Any) -> bool:
    return safe_float(value) is not None


def safe_ratio(numerator: int, denominator: int) -> float | None:
    num = safe_int(numerator)
    den = safe_int(denominator)
    if num is None or den is None or den <= 0:
        return None
    try:
        ratio = num / den
    except OverflowError:
        return None
    return ratio if math.isfinite(ratio) else None


def safe_percent(numerator: int, denominator: int) -> float | None:
    num = safe_int(numerator)
    den = safe_int(denominator)
    if num is None or den is None or den <= 0:
        return None
    try:
        pct = (num * 100) / den
    except OverflowError:
        return None
    return pct if math.isfinite(pct) else None


def compute_p95_ms(nanos_values: list[int]) -> float:
    require(len(nanos_values) > 0, "empty latency sample list")
    validated: list[int] = []
    for raw_ns in nanos_values:
        ns = safe_int(raw_ns)
        require(ns is not None and ns >= 0, "invalid or out-of-range sample latency")
        validated.append(ns)
    ordered = sorted(validated)
    index = math.ceil(len(ordered) * 0.95) - 1
    p95 = safe_ratio(ordered[index], 1_000_000)
    require(p95 is not None, "latency P95 overflow")
    return p95


def safe_cell_key(
    row: Any, default_scenario: str | None = None
) -> tuple[str, int, int, str] | None:
    if not isinstance(row, dict):
        return None
    scenario = default_scenario if default_scenario is not None else row.get("scenario")
    clients = safe_int(row.get("clients"))
    round_no = safe_int(row.get("round"))
    policy = row.get("policy")
    if (
        not isinstance(scenario, str)
        or not scenario
        or clients is None
        or round_no is None
        or not isinstance(policy, str)
        or not policy
    ):
        return None
    return (scenario, clients, round_no, policy)


def cell_key(
    row: dict[str, Any], default_scenario: str | None = None
) -> tuple[str, int, int, str]:
    key = safe_cell_key(row, default_scenario)
    require(key is not None, "malformed cell identity")
    return key  # type: ignore[return-value]


def expected_budget_ms(scenario: str, group: str) -> int:
    if group == "warm":
        return 200
    if group == "detail":
        return 150
    if scenario in FAULT_SCENARIOS:
        return 1000
    return 500


def is_controlled_503_allowed(scenario: str, group: str) -> bool:
    return scenario in FAULT_SCENARIOS and group not in ("warm", "detail")


def recompute_group_passed(
    scenario: str,
    group: str,
    attempts: int,
    controlled: int,
    unexpected: int,
    attempt_p95_ms: float,
    success_p95_ms: float | None,
) -> bool:
    bounded_attempts = safe_int(attempts)
    bounded_controlled = safe_int(controlled)
    bounded_unexpected = safe_int(unexpected)
    safe_all_p95 = safe_float(attempt_p95_ms)
    safe_good_p95 = None if success_p95_ms is None else safe_float(success_p95_ms)
    if (
        bounded_attempts is None
        or bounded_controlled is None
        or bounded_unexpected is None
        or safe_all_p95 is None
        or safe_good_p95 is None
    ):
        return False
    budget = expected_budget_ms(scenario, group)
    allowed_503_numerator = (
        bounded_attempts if is_controlled_503_allowed(scenario, group) else 0
    )
    return (
        bounded_attempts >= 100
        and bounded_unexpected == 0
        and bounded_controlled >= 0
        and bounded_controlled * 10 <= allowed_503_numerator
        and safe_all_p95 >= 0
        and safe_all_p95 <= budget
        and safe_good_p95 >= 0
        and safe_good_p95 <= budget
    )


def validate_and_recompute_perf_row(
    row: dict[str, Any],
    scenario: str,
    problems: list[str],
) -> bool:
    """Recompute every group and cell pass condition; detect forged PASS flags."""
    if not isinstance(row, dict):
        problems.append(f"{scenario}: malformed non-dict performance row")
        return False
    label = f"{scenario}/{row.get('clients')}/{row.get('round')}/{row.get('policy')}"
    groups = row.get("groups")
    if not isinstance(groups, dict) or not set(ALL_GROUPS) <= set(groups):
        problems.append(f"{label}: missing required group metrics")
        return False

    clients = safe_int(row.get("clients"))
    if clients is None or clients not in CLIENTS_LIST:
        problems.append(f"{label}: invalid clients {row.get('clients')}")
        return False
    waves = 240 if clients == 5 else 120
    cold_total = waves * (clients - 2)
    expected_counts = dict(
        zip(COLD_SEGMENTS, (cold_total * n // 100 for n in (30, 20, 20, 15, 15)))
    )
    expected_counts.update(cold=cold_total, warm=waves, detail=waves)

    all_groups_passed = True
    cold_seg_attempts = 0
    cold_seg_successes = 0
    cold_seg_503 = 0
    cold_seg_unexpected = 0

    for group in ALL_GROUPS:
        entry = groups[group]
        if not isinstance(entry, dict):
            problems.append(f"{label}/{group}: invalid group entry")
            all_groups_passed = False
            continue
        budget = expected_budget_ms(scenario, group)
        raw_budget = safe_int(entry.get("budgetMs"))
        if raw_budget is None or raw_budget != budget:
            problems.append(
                f"{label}/{group}: budget {entry.get('budgetMs')} != {budget}"
            )
            all_groups_passed = False
        attempts = safe_int(entry.get("attempts"))
        successes = safe_int(entry.get("successes"))
        if (
            attempts is None
            or successes is None
            or attempts <= 0
            or successes < 0
            or successes > attempts
        ):
            problems.append(f"{label}/{group}: invalid attempt/success counts")
            all_groups_passed = False
            continue
        if attempts != expected_counts[group]:
            problems.append(
                f"{label}/{group}: attempts {attempts} != expected {expected_counts[group]}"
            )
            all_groups_passed = False

        controlled = safe_int(entry.get("controlled503", 0))
        if controlled is None or controlled < 0:
            problems.append(f"{label}/{group}: invalid controlled503")
            all_groups_passed = False
            continue
        derived_unexpected = attempts - successes - controlled
        if "unexpected" in entry:
            raw_unexpected = safe_int(entry["unexpected"])
            if raw_unexpected is None or raw_unexpected != derived_unexpected:
                problems.append(
                    f"{label}/{group}: unexpected {entry['unexpected']} != {derived_unexpected}"
                )
                all_groups_passed = False
        if derived_unexpected < 0:
            problems.append(f"{label}/{group}: negative unexpected count")
            all_groups_passed = False
            continue
        if "controlled503Rate" in entry:
            rate = safe_float(entry["controlled503Rate"])
            expected_rate = safe_ratio(controlled, attempts)
            if (
                rate is None
                or expected_rate is None
                or abs(rate - expected_rate) > 1e-9
            ):
                problems.append(f"{label}/{group}: controlled503Rate mismatch")
                all_groups_passed = False

        if group in COLD_SEGMENTS:
            cold_seg_attempts += attempts
            cold_seg_successes += successes
            cold_seg_503 += controlled
            cold_seg_unexpected += derived_unexpected

        all_p95 = safe_float(entry.get("attemptP95Ms"))
        raw_good_p95 = entry.get("successP95Ms")
        good_p95 = None if raw_good_p95 is None else safe_float(raw_good_p95)
        if all_p95 is None or all_p95 < 0:
            problems.append(f"{label}/{group}: invalid attemptP95Ms")
            all_groups_passed = False
            continue
        if raw_good_p95 is not None and (good_p95 is None or good_p95 < 0):
            problems.append(f"{label}/{group}: invalid successP95Ms")
            all_groups_passed = False
            continue

        recomputed = recompute_group_passed(
            scenario,
            group,
            attempts,
            controlled,
            derived_unexpected,
            all_p95,
            good_p95,
        )
        claimed = entry.get("passed")
        if type(claimed) is not bool or claimed != recomputed:
            problems.append(
                f"{label}/{group}: forged/inconsistent passed flag "
                f"(claimed={claimed}, recomputed={recomputed})"
            )
        if not recomputed:
            all_groups_passed = False

    cold_entry = groups.get("cold")
    if isinstance(cold_entry, dict):
        cold_attempts = safe_int(cold_entry.get("attempts"))
        cold_successes = safe_int(cold_entry.get("successes"))
        cold_controlled = safe_int(cold_entry.get("controlled503", 0))
        if cold_attempts is None or cold_successes is None or cold_controlled is None:
            problems.append(f"{label}: malformed cold aggregate counts")
            all_groups_passed = False
        else:
            raw_cold_unexpected = cold_entry.get("unexpected")
            if raw_cold_unexpected is None:
                cold_unexpected: int | None = (
                    cold_attempts - cold_successes - cold_controlled
                )
            else:
                cold_unexpected = safe_int(raw_cold_unexpected)
            if (
                cold_unexpected is None
                or cold_attempts != cold_seg_attempts
                or cold_successes != cold_seg_successes
                or cold_controlled != cold_seg_503
                or cold_unexpected != cold_seg_unexpected
            ):
                problems.append(
                    f"{label}: cold aggregate does not match sum of segments"
                )
                all_groups_passed = False
    else:
        all_groups_passed = False

    route_ok = row.get("routePassed") is True
    recovery_ok = True
    if scenario != "healthy":
        probe = safe_float(row.get("recoveryProbeMs"))
        recovery_ok = (
            row.get("recoveryPassed") is True
            and probe is not None
            and 0 <= probe <= RECOVERY_PROBE_GUARD_MS
        )
    timeouts = safe_float(row.get("connectionTimeouts"))
    timeouts_ok = timeouts is not None and timeouts == 0.0
    maven_exit = safe_int(row.get("mavenExitCode"))
    maven_ok = maven_exit is not None and maven_exit == 0

    recomputed_cell = (
        all_groups_passed and route_ok and recovery_ok and timeouts_ok and maven_ok
    )
    claimed_cell = row.get("passed")
    if type(claimed_cell) is not bool or claimed_cell != recomputed_cell:
        problems.append(
            f"{label}: forged/inconsistent cell passed flag "
            f"(claimed={claimed_cell}, recomputed={recomputed_cell})"
        )
    return recomputed_cell


def validate_and_recompute_resource_row(
    row: dict[str, Any],
    problems: list[str],
) -> bool:
    """Recompute resource bounds, OOM flags, and cell pass; reject forged PASS."""
    if not isinstance(row, dict):
        problems.append("resource: malformed non-dict resource row")
        return False
    label = (
        f"resource/{row.get('scenario')}/{row.get('clients')}/"
        f"{row.get('round')}/{row.get('policy')}"
    )
    service_ok: dict[str, bool] = {}
    for svc in ("pg", "es"):
        section = row.get(svc)
        if not isinstance(section, dict):
            problems.append(f"{label}: missing {svc} section")
            service_ok[svc] = False
            continue
        limit_bytes = safe_int(section.get("limitBytes"))
        peak_bytes = safe_int(section.get("peakBytes"))
        peak_percent = safe_float(section.get("peakPercent"))
        events = section.get("memoryEvents")
        if (
            limit_bytes is None
            or peak_bytes is None
            or limit_bytes != MEMORY_LIMIT_BYTES
            or peak_bytes <= 0
            or not isinstance(events, dict)
            or not set(OOM_REQUIRED_KEYS) <= set(events)
            or any((val := safe_int(v)) is None or val < 0 for v in events.values())
        ):
            problems.append(f"{label}: invalid {svc} memory metrics")
            service_ok[svc] = False
            continue
        expected_peak_pct = safe_percent(peak_bytes, limit_bytes)
        if (
            peak_percent is None
            or expected_peak_pct is None
            or abs(peak_percent - expected_peak_pct) > 1e-6
        ):
            problems.append(f"{label}: invalid or missing {svc} peakPercent")
            service_ok[svc] = False
            continue
        oom = any(events.get(key, 0) != 0 for key in OOM_CHECK_KEYS)
        if section.get("oomObserved") is not oom:
            problems.append(
                f"{label}: {svc} oomObserved mismatch "
                f"(claimed={section.get('oomObserved')}, recomputed={oom})"
            )
        docker_oom = False
        if svc == "es":
            if type(section.get("dockerOomKilled")) is not bool:
                problems.append(f"{label}: invalid es dockerOomKilled")
                service_ok[svc] = False
                continue
            docker_oom = bool(section["dockerOomKilled"])
        recomputed_svc = (
            peak_bytes * 5 <= limit_bytes * 4 and not oom and not docker_oom
        )
        if section.get("passed") is not recomputed_svc:
            problems.append(
                f"{label}: forged/inconsistent {svc} passed flag "
                f"(claimed={section.get('passed')}, recomputed={recomputed_svc})"
            )
        service_ok[svc] = recomputed_svc

    heap_max = safe_int(row.get("jvmMaxHeapBytes"))
    heap_end = safe_int(row.get("jvmHeapEndBytes"))
    heap_ok = (
        heap_max is not None
        and heap_max == JVM_MAX_HEAP_BYTES
        and heap_end is not None
        and 0 <= heap_end <= heap_max
    )
    if not heap_ok:
        problems.append(f"{label}: invalid JVM heap bounds")

    app_cpu = safe_float(row.get("appCpuMeasuredSeconds"))
    es_cpu = safe_float(row.get("esCpuLifetimeSeconds"))
    es_throttled_periods = safe_int(row.get("esCpuThrottledPeriods"))
    es_throttled_seconds = safe_float(row.get("esCpuThrottledSeconds"))
    maven_rss = safe_int(row.get("timedMavenMaxRssKiB"))
    diag_ok = True
    if app_cpu is None or app_cpu < 0:
        problems.append(f"{label}: invalid or missing appCpuMeasuredSeconds")
        diag_ok = False
    if es_cpu is None or es_cpu < 0:
        problems.append(f"{label}: invalid or missing esCpuLifetimeSeconds")
        diag_ok = False
    if es_throttled_periods is None or es_throttled_periods < 0:
        problems.append(f"{label}: invalid or missing esCpuThrottledPeriods")
        diag_ok = False
    if es_throttled_seconds is None or es_throttled_seconds < 0:
        problems.append(f"{label}: invalid or missing esCpuThrottledSeconds")
        diag_ok = False
    if maven_rss is None or maven_rss <= 0:
        problems.append(f"{label}: invalid or missing timedMavenMaxRssKiB")
        diag_ok = False

    timeouts = safe_float(row.get("connectionTimeouts"))
    timeouts_ok = timeouts is not None and timeouts == 0.0
    if not timeouts_ok:
        problems.append(f"{label}: invalid or non-zero connectionTimeouts")
    exit_code = safe_int(row.get("mavenExitCode"))
    exit_ok = exit_code is not None and exit_code == 0
    oom_kill_flag = row.get("oomOrKilledProcessObserved")
    if type(oom_kill_flag) is not bool:
        problems.append(f"{label}: invalid oomOrKilledProcessObserved")
        oom_kill_ok = False
    else:
        if exit_code in (137, 9) and not oom_kill_flag:
            problems.append(f"{label}: exit code {exit_code} without OOM/kill flag")
        oom_kill_ok = not oom_kill_flag and exit_code not in (137, 9)

    recomputed = (
        service_ok.get("pg", False)
        and service_ok.get("es", False)
        and heap_ok
        and diag_ok
        and timeouts_ok
        and exit_ok
        and oom_kill_ok
    )
    if row.get("passed") is not recomputed:
        problems.append(
            f"{label}: forged/inconsistent resource cell passed flag "
            f"(claimed={row.get('passed')}, recomputed={recomputed})"
        )
    return recomputed


def verify_raw_cell_and_resources(
    location: Path,
    source_sha: str,
    scenario: str,
    clients: int,
    round_no: int,
    policy: str,
    perf_row: dict[str, Any],
    res_row: dict[str, Any],
) -> Any:
    """Independently recompute raw samples, route/recovery, and raw resource files."""
    waves = 240 if clients == 5 else 120
    fault = scenario in FAULT_SCENARIOS
    data = load_json(location / "cell.json")
    elapsed = safe_float(data.get("elapsedSeconds"))
    require(
        data["sha"] == source_sha
        and data["mode"] == "FULL_CELL"
        and data["scenario"] == scenario
        and data["clients"] == clients
        and data["round"] == round_no
        and data["policy"] == policy
        and data["waves"] == waves
        and data["datasetWords"] == 504
        and data["datasetCharacters"] == 300
        and data["links"] == 828
        and data["poolSize"] == 5
        and data["offeredRequests"] == ATTEMPTS_PER_CELL
        and data["completedRequests"] == ATTEMPTS_PER_CELL
        and data["completed"] is True
        and elapsed is not None
        and elapsed >= waves,
        "identity/configuration or workload completeness mismatch",
    )
    release_id = data["releaseId"]
    require(
        isinstance(release_id, str)
        and bool(UUID_PATTERN.fullmatch(release_id))
        and release_id == perf_row["releaseId"]
        and release_id == res_row["releaseId"],
        "raw cell releaseId mismatch",
    )

    schedule = data["schedule"]
    samples = data["samples"]
    require(
        len(schedule) == waves and len(samples) == ATTEMPTS_PER_CELL,
        "incomplete schedule or sample list",
    )
    wave_counts: Counter[str] = Counter()
    for wave in schedule:
        groups_in_wave = Counter(item["group"] for item in wave)
        require(
            len(wave) == clients
            and groups_in_wave["warm"] == 1
            and groups_in_wave["detail"] == 1
            and set(groups_in_wave) <= set(RAW_GROUPS),
            "invalid wave composition",
        )
        wave_counts.update(groups_in_wave)
    cold_count = waves * (clients - 2)
    expected_counts = dict(
        zip(COLD_SEGMENTS, (cold_count * n // 100 for n in (30, 20, 20, 15, 15)))
    )
    expected_counts.update(warm=waves, detail=waves)
    require(dict(wave_counts) == expected_counts, "workload distribution mismatch")

    seen: set[tuple[int, int]] = set()
    by_group: dict[str, list[dict[str, Any]]] = {group: [] for group in RAW_GROUPS}
    for sample in samples:
        wave_idx, slot_idx = sample["wave"], sample["slot"]
        require(
            type(wave_idx) is int
            and type(slot_idx) is int
            and 0 <= wave_idx < waves
            and 0 <= slot_idx < clients
            and (wave_idx, slot_idx) not in seen,
            "duplicate or invalid sample identity",
        )
        seen.add((wave_idx, slot_idx))
        group = sample["group"]
        require(group == schedule[wave_idx][slot_idx]["group"], "sample/plan mismatch")
        sample_nanos = safe_int(sample["nanos"])
        require(sample_nanos is not None and sample_nanos >= 0, "invalid latency")
        sample_sql_exec = safe_int(sample.get("sqlExecutions"))
        sample_sql_sel = safe_int(sample.get("sqlSelects"))
        require(
            sample_sql_exec is not None
            and sample_sql_exec >= 0
            and sample_sql_sel is not None
            and sample_sql_sel >= 0,
            "invalid or missing sample sqlExecutions/sqlSelects",
        )
        by_group[group].append(sample)

    raw_groups_map = data.get("groups")
    require(
        isinstance(raw_groups_map, dict) and set(ALL_GROUPS) <= set(raw_groups_map),
        "raw cell.json missing groups summary",
    )
    cell_sql_stats: dict[str, dict[str, int]] = {}

    for group in ALL_GROUPS:
        rows = (
            [sample for key in COLD_SEGMENTS for sample in by_group[key]]
            if group == "cold"
            else by_group[group]
        )
        good = [s for s in rows if s["status"] == 200 and s["failure"] is None]
        controlled = sum(s["status"] == 503 and s["failure"] is None for s in rows)
        unexpected = len(rows) - len(good) - controlled
        all_p95 = compute_p95_ms([s["nanos"] for s in rows])
        good_p95 = compute_p95_ms([s["nanos"] for s in good]) if good else None
        raw_max_sql_exec = max(int(s["sqlExecutions"]) for s in rows)
        raw_max_sql_sel = max(int(s["sqlSelects"]) for s in rows)
        raw_group_entry = raw_groups_map[group]
        require(
            isinstance(raw_group_entry, dict)
            and safe_int(raw_group_entry.get("maxSqlExecutions")) == raw_max_sql_exec
            and safe_int(raw_group_entry.get("maxSqlSelects")) == raw_max_sql_sel,
            f"raw cell.json groups.{group} maxSqlExecutions/maxSqlSelects "
            "disagrees with raw samples",
        )
        cell_sql_stats[group] = {
            "maxSqlExecutions": raw_max_sql_exec,
            "maxSqlSelects": raw_max_sql_sel,
        }
        raw_group_passed = recompute_group_passed(
            scenario, group, len(rows), controlled, unexpected, all_p95, good_p95
        )
        reported = perf_row["groups"][group]
        reported_503 = reported.get("controlled503", 0)
        reported_unexpected = reported.get(
            "unexpected", reported["attempts"] - reported["successes"] - reported_503
        )
        rep_all_p95 = safe_float(reported.get("attemptP95Ms"))
        raw_rep_good_p95 = reported.get("successP95Ms")
        rep_good_p95 = (
            None if raw_rep_good_p95 is None else safe_float(raw_rep_good_p95)
        )
        require(
            reported["attempts"] == len(rows)
            and reported["successes"] == len(good)
            and reported_503 == controlled
            and reported_unexpected == unexpected
            and rep_all_p95 is not None
            and abs(rep_all_p95 - all_p95) <= 1e-6
            and (
                (good_p95 is None and raw_rep_good_p95 is None)
                or (
                    good_p95 is not None
                    and rep_good_p95 is not None
                    and abs(rep_good_p95 - good_p95) <= 1e-6
                )
            )
            and reported["passed"] is raw_group_passed,
            f"raw samples disagree with verdict for group {group}",
        )

    search_count = waves * (clients - 1)
    if scenario in ("healthy", "recovery"):
        raw_route = (
            data["routeVerified"] is True
            and data["esSuccesses"] == search_count
            and all(
                data[k] == 0
                for k in (
                    "remoteFailures",
                    "missingIndexes",
                    "notReady",
                    "circuitOrBusy",
                )
            )
        )
    elif scenario == "missing":
        raw_route = (
            data["routeVerified"] is True
            and data["esSuccesses"] == 0
            and data["missingIndexes"] > 0
            and data["notReady"] > 0
        )
    else:
        raw_route = (
            data["routeVerified"] is True
            and data["esSuccesses"] == 0
            and data["remoteFailures"] > 0
            and data["missingIndexes"] == 0
        )
    require(
        raw_route is perf_row["routePassed"],
        "raw route proof disagrees with performance verdict",
    )

    if scenario != "healthy":
        probe_key = "recoveryProbeMs" if fault else "preMeasurementRecoveryMs"
        probe_val = safe_float(data.get(probe_key))
        rep_probe_val = safe_float(perf_row.get("recoveryProbeMs"))
        raw_recovery = (
            data["recoveryVerified"] is True
            and probe_val is not None
            and 0 <= probe_val <= RECOVERY_PROBE_GUARD_MS
        )
        require(
            raw_recovery is perf_row["recoveryPassed"]
            and probe_val is not None
            and rep_probe_val is not None
            and abs(rep_probe_val - probe_val) <= 1e-6,
            "raw recovery proof disagrees with performance verdict",
        )

    require(
        data["connectionTimeouts"] == perf_row["connectionTimeouts"]
        and data["connectionTimeouts"] == res_row["connectionTimeouts"],
        "raw connectionTimeouts disagrees with verdicts",
    )

    # Verify raw cgroup / log / identity files if present (required in CI).
    exit_code = parse_unsigned(read_stripped(location / "exit-code.txt"), "exit code")
    require(
        exit_code == perf_row["mavenExitCode"]
        and exit_code == res_row["mavenExitCode"],
        "raw Maven exit code disagrees with verdicts",
    )
    timing = read_stripped(location / "process-time.txt")
    rss = parse_timed_value(timing, "Maximum resident set size (kbytes)")
    require(
        parse_timed_value(timing, "Exit status") == exit_code
        and rss == res_row["timedMavenMaxRssKiB"],
        "raw GNU time RSS/exit disagrees with resource verdict",
    )
    pg_events = parse_counters(
        data["dbMemoryEvents"], "PG memory.events", OOM_REQUIRED_KEYS
    )
    es_peak = parse_unsigned(
        read_stripped(location / "es-memory.peak"), "ES peak", True
    )
    es_limit = parse_unsigned(
        read_stripped(location / "es-memory.max"), "ES limit", True
    )
    es_events = parse_counters(
        read_stripped(location / "es-memory.events"),
        "ES memory.events",
        OOM_REQUIRED_KEYS,
    )
    es_oom_text = read_stripped(location / "es-oom-killed.txt")
    require(es_oom_text in ("true", "false"), "invalid raw es-oom-killed.txt")
    es_docker_oom = es_oom_text == "true"

    quota_parts = read_stripped(location / "es-cpu.max").split()
    require(len(quota_parts) == 2, "invalid raw es-cpu.max")
    require(
        parse_unsigned(quota_parts[0], "ES cpu quota", True)
        == 2 * parse_unsigned(quota_parts[1], "ES cpu period", True),
        "raw ES CPU cap differs from 2 cores",
    )
    es_cpu_counters = parse_counters(
        read_stripped(location / "es-cpu.stat"),
        "ES cpu.stat",
        ES_CPU_REQUIRED_KEYS,
    )
    raw_es_cpu_seconds = safe_ratio(es_cpu_counters["usage_usec"], 1_000_000)
    raw_es_throttled_seconds = safe_ratio(es_cpu_counters["throttled_usec"], 1_000_000)
    require(
        raw_es_cpu_seconds is not None and raw_es_throttled_seconds is not None,
        "ES cpu.stat counter overflow",
    )
    raw_app_cpu_seconds = safe_float(data.get("processCpuSeconds"))
    require(
        raw_app_cpu_seconds is not None and raw_app_cpu_seconds >= 0,
        "invalid raw cell.json processCpuSeconds",
    )
    rep_app_cpu_seconds = safe_float(res_row.get("appCpuMeasuredSeconds"))
    require(
        rep_app_cpu_seconds is not None
        and abs(rep_app_cpu_seconds - raw_app_cpu_seconds) <= CPU_SECONDS_TOLERANCE,
        "raw cell.json processCpuSeconds disagrees with resource verdict appCpuMeasuredSeconds",
    )
    rep_es_cpu_seconds = safe_float(res_row.get("esCpuLifetimeSeconds"))
    require(
        rep_es_cpu_seconds is not None
        and abs(rep_es_cpu_seconds - raw_es_cpu_seconds) <= CPU_SECONDS_TOLERANCE,
        "raw es-cpu.stat usage_usec disagrees with resource verdict esCpuLifetimeSeconds",
    )
    rep_es_throttled_periods = safe_int(res_row.get("esCpuThrottledPeriods"))
    require(
        rep_es_throttled_periods is not None
        and rep_es_throttled_periods == es_cpu_counters["nr_throttled"],
        "raw es-cpu.stat nr_throttled disagrees with resource verdict esCpuThrottledPeriods",
    )
    rep_es_throttled_seconds = safe_float(res_row.get("esCpuThrottledSeconds"))
    require(
        rep_es_throttled_seconds is not None
        and abs(rep_es_throttled_seconds - raw_es_throttled_seconds)
        <= CPU_SECONDS_TOLERANCE,
        "raw es-cpu.stat throttled_usec disagrees with resource verdict esCpuThrottledSeconds",
    )
    cluster = load_json(location / "es-identity.json")
    container = read_stripped(location / "es-container-id.txt")
    require(
        cluster["cluster_name"] == "laoban-r0710-spike"
        and cluster["version"]["number"] == "8.19.26"
        and cluster["cluster_uuid"] == res_row["esClusterUuid"]
        and bool(CID_PATTERN.fullmatch(container))
        and container == res_row["esContainerId"],
        "raw ES identity/container disagrees with resource verdict",
    )

    oom_log = any(
        OOM_LOG_PATTERN.search(read_stripped(location / fname))
        for fname in ("maven.log", "elasticsearch.log")
    )
    raw_oom_or_kill = bool(oom_log or exit_code in (137, 9))
    require(
        data["dbMemoryPeakBytes"] == res_row["pg"]["peakBytes"]
        and data["dbMemoryLimit"] == res_row["pg"]["limitBytes"]
        and pg_events == res_row["pg"]["memoryEvents"]
        and es_peak == res_row["es"]["peakBytes"]
        and es_limit == res_row["es"]["limitBytes"]
        and es_events == res_row["es"]["memoryEvents"]
        and es_docker_oom is res_row["es"]["dockerOomKilled"]
        and data["jvmMaxHeapBytes"] == res_row["jvmMaxHeapBytes"]
        and data["jvmHeapUsedAfterBytes"] == res_row["jvmHeapEndBytes"]
        and raw_oom_or_kill is res_row["oomOrKilledProcessObserved"],
        "raw resource files disagree with resource verdict",
    )

    raw_cell_perf_ok = (
        all(perf_row["groups"][g]["passed"] for g in ALL_GROUPS)
        and raw_route
        and (scenario == "healthy" or perf_row["recoveryPassed"])
        and data["connectionTimeouts"] == 0
        and data["correctnessPassed"] is True
        and data["requiredAvailabilityPassed"] is True
        and data["cellLatencyAvailabilityPassed"] is True
        and exit_code == 0
    )
    require(
        raw_cell_perf_ok is perf_row["passed"],
        "raw cell pass flags disagree with performance verdict",
    )
    return schedule, cell_sql_stats


def _empty_raw_sql_summary() -> dict[str, dict[str, Any]]:
    return {
        policy: {
            "maxSqlExecutions": None,
            "maxSqlSelects": None,
            "byGroup": {group: None for group in ALL_GROUPS},
        }
        for policy in POLICIES
    }


def verify_raw_paired_evidence(
    raw_root: Path,
    source_sha: str,
    perf_index: dict[tuple[str, int, int, str], dict[str, Any]],
    res_index: dict[tuple[str, int, int, str], dict[str, Any]],
) -> tuple[bool, list[str], int, dict[str, dict[str, Any]]]:
    """Verify paired schedules, raw samples, SQL maxima, and raw resource files."""
    problems: list[str] = []
    verified_cells = 0
    raw_sql_summary = _empty_raw_sql_summary()
    for scenario in ALL_SCENARIOS:
        for clients in CLIENTS_LIST:
            for round_no in ROUNDS_LIST:
                folder_name = (
                    f"r505-healthy-full-{clients}-round-{round_no}"
                    if scenario == "healthy"
                    else f"r505-fault-{scenario}-{clients}-round-{round_no}"
                )
                schedules: list[Any] = []
                for policy in POLICIES:
                    label = f"{scenario}/{clients}/{round_no}/{policy}"
                    key = (scenario, clients, round_no, policy)
                    if key not in perf_index or key not in res_index:
                        problems.append(
                            f"raw {label}: missing verdict row for raw join"
                        )
                        continue
                    try:
                        schedule, cell_sql = verify_raw_cell_and_resources(
                            raw_root / folder_name / policy,
                            source_sha,
                            scenario,
                            clients,
                            round_no,
                            policy,
                            perf_index[key],
                            res_index[key],
                        )
                        schedules.append(schedule)
                        verified_cells += 1
                        p_sql = raw_sql_summary[policy]
                        for group, stats in cell_sql.items():
                            g_exec = stats["maxSqlExecutions"]
                            g_sel = stats["maxSqlSelects"]
                            if (
                                p_sql["maxSqlExecutions"] is None
                                or g_exec > p_sql["maxSqlExecutions"]
                            ):
                                p_sql["maxSqlExecutions"] = g_exec
                            if (
                                p_sql["maxSqlSelects"] is None
                                or g_sel > p_sql["maxSqlSelects"]
                            ):
                                p_sql["maxSqlSelects"] = g_sel
                            existing = p_sql["byGroup"][group]
                            if existing is None or (g_exec, g_sel) > (
                                existing["maxSqlExecutions"],
                                existing["maxSqlSelects"],
                            ):
                                p_sql["byGroup"][group] = {
                                    "maxSqlExecutions": g_exec,
                                    "maxSqlSelects": g_sel,
                                    "scenario": scenario,
                                    "clients": clients,
                                    "round": round_no,
                                }
                    except (
                        OSError,
                        ValueError,
                        KeyError,
                        TypeError,
                        AttributeError,
                        OverflowError,
                    ) as exc:
                        problems.append(f"raw {label}: {exc}")
                if len(schedules) == 2 and schedules[0] != schedules[1]:
                    problems.append(
                        f"raw {scenario}/{clients}/{round_no}: unpaired schedules"
                    )
    return (
        len(problems) == 0 and verified_cells == EXPECTED_TOTAL_CELLS,
        problems,
        verified_cells,
        raw_sql_summary,
    )


def _extract_group_metrics(
    entry: Any,
    scenario: str,
    group: str,
) -> dict[str, Any] | None:
    if not isinstance(entry, dict):
        return None
    attempts = safe_int(entry.get("attempts"))
    successes = safe_int(entry.get("successes"))
    controlled = safe_int(entry.get("controlled503", 0))
    attempt_p95 = safe_float(entry.get("attemptP95Ms"))
    raw_success_p95 = entry.get("successP95Ms")
    success_p95 = None if raw_success_p95 is None else safe_float(raw_success_p95)
    if (
        attempts is None
        or attempts <= 0
        or successes is None
        or successes < 0
        or controlled is None
        or controlled < 0
        or attempt_p95 is None
        or (raw_success_p95 is not None and success_p95 is None)
    ):
        return None
    raw_unexpected = entry.get("unexpected")
    if raw_unexpected is None:
        unexpected: int | None = attempts - successes - controlled
    else:
        unexpected = safe_int(raw_unexpected)
    if unexpected is None:
        return None
    budget_ms = safe_int(entry.get("budgetMs"))
    return {
        "attempts": attempts,
        "successes": successes,
        "controlled": controlled,
        "unexpected": unexpected,
        "attempt_p95": attempt_p95,
        "success_p95": success_p95,
        "budget_ms": (
            budget_ms if budget_ms is not None else expected_budget_ms(scenario, group)
        ),
    }


def _extract_service_peak(row: Any, svc: str) -> dict[str, Any] | None:
    if not isinstance(row, dict):
        return None
    section = row.get(svc)
    if not isinstance(section, dict):
        return None
    peak_bytes = safe_int(section.get("peakBytes"))
    limit_bytes = safe_int(section.get("limitBytes"))
    if peak_bytes is None or limit_bytes is None or limit_bytes <= 0:
        return None
    peak_percent = safe_float(section.get("peakPercent"))
    computed_percent = safe_percent(peak_bytes, limit_bytes)
    display_percent = peak_percent if peak_percent is not None else computed_percent
    if display_percent is None:
        return None
    events = section.get("memoryEvents")
    events_valid = (
        isinstance(events, dict)
        and set(OOM_REQUIRED_KEYS) <= set(events)
        and all(safe_int(v) is not None and v >= 0 for v in events.values())
    )
    no_oom = events_valid and not any(events.get(k, 0) != 0 for k in OOM_CHECK_KEYS)
    docker_ok = True if svc == "pg" else (section.get("dockerOomKilled") is False)
    return {
        "peakBytes": peak_bytes,
        "limitBytes": limit_bytes,
        "peakPercent": round(display_percent, 4),
        "scenario": row.get("scenario"),
        "clients": row.get("clients"),
        "round": row.get("round"),
        "passed": (peak_bytes * 5 <= limit_bytes * 4 and no_oom and docker_ok),
    }


def _sum_observed_attempts(perf_rows: list[tuple[str, dict[str, Any]]]) -> int:
    total = 0
    for _, row in perf_rows:
        if not isinstance(row, dict):
            continue
        groups = row.get("groups")
        if not isinstance(groups, dict):
            continue
        for group in RAW_GROUPS:
            entry = groups.get(group)
            if not isinstance(entry, dict):
                continue
            attempts = safe_int(entry.get("attempts"))
            if attempts is not None and attempts > 0:
                total += attempts
    return total


def summarize_regime(
    rows: list[tuple[str, dict[str, Any]]],
    scenarios: tuple[str, ...],
) -> dict[str, Any]:
    subset = [(sc, row) for sc, row in rows if sc in scenarios]
    group_summary: dict[str, Any] = {}
    for group in ALL_GROUPS:
        worst_attempt: dict[str, Any] | None = None
        worst_success: dict[str, Any] | None = None
        worst_503: dict[str, Any] | None = None
        total_attempts = 0
        total_successes = 0
        total_503 = 0
        total_unexpected = 0
        failed_cells = 0

        for scenario, row in subset:
            if not isinstance(row, dict):
                failed_cells += 1
                continue
            groups_map = row.get("groups")
            if not isinstance(groups_map, dict) or group not in groups_map:
                failed_cells += 1
                continue
            metrics = _extract_group_metrics(groups_map.get(group), scenario, group)
            if metrics is None:
                failed_cells += 1
                continue

            attempts = metrics["attempts"]
            successes = metrics["successes"]
            controlled = metrics["controlled"]
            unexpected = metrics["unexpected"]
            attempt_p95 = metrics["attempt_p95"]
            success_p95 = metrics["success_p95"]
            budget_ms = metrics["budget_ms"]
            rate_503 = safe_ratio(controlled, attempts)
            if rate_503 is None:
                failed_cells += 1
                continue

            total_attempts += attempts
            total_successes += successes
            total_503 += controlled
            total_unexpected += unexpected
            if not recompute_group_passed(
                scenario,
                group,
                attempts,
                controlled,
                unexpected,
                attempt_p95,
                success_p95,
            ):
                failed_cells += 1

            provenance = {
                "scenario": scenario,
                "clients": row.get("clients"),
                "round": row.get("round"),
            }
            if worst_attempt is None or attempt_p95 > worst_attempt["ms"]:
                worst_attempt = {
                    "ms": round(attempt_p95, 3),
                    "budgetMs": budget_ms,
                    **provenance,
                }
            if success_p95 is not None:
                if worst_success is None or success_p95 > worst_success["ms"]:
                    worst_success = {
                        "ms": round(success_p95, 3),
                        "budgetMs": budget_ms,
                        **provenance,
                    }
            if worst_503 is None or rate_503 > worst_503["rate"]:
                pct_503 = safe_percent(controlled, attempts)
                worst_503 = {
                    "rate": round(rate_503, 6),
                    "percent": round(pct_503, 4) if pct_503 is not None else None,
                    "count": controlled,
                    "attempts": attempts,
                    **provenance,
                }

        group_summary[group] = {
            "cells": len(subset),
            "failedCells": failed_cells,
            "totalAttempts": total_attempts,
            "totalSuccesses": total_successes,
            "totalControlled503": total_503,
            "totalUnexpected": total_unexpected,
            "worstAttemptP95": worst_attempt,
            "worstSuccessP95": worst_success,
            "worstControlled503": worst_503,
        }
    return group_summary


def collect_failing_cells(
    perf_rows: list[tuple[str, dict[str, Any]]],
    recomputed_perf_pass: dict[tuple[str, int, int, str], bool],
    recomputed_res_pass: dict[tuple[str, int, int, str], bool],
) -> list[dict[str, Any]]:
    failures: list[dict[str, Any]] = []
    for scenario, row in perf_rows:
        if not isinstance(row, dict):
            failures.append(
                {
                    "scenario": scenario,
                    "clients": None,
                    "round": None,
                    "policy": None,
                    "performancePassed": False,
                    "resourcePassed": False,
                    "routePassed": None,
                    "recoveryPassed": None,
                    "connectionTimeouts": None,
                    "mavenExitCode": None,
                    "failedGroups": [],
                }
            )
            continue
        key = safe_cell_key(row, scenario)
        perf_ok = recomputed_perf_pass.get(key, False) if key is not None else False
        res_ok = recomputed_res_pass.get(key, False) if key is not None else False
        if perf_ok and res_ok:
            continue
        failed_groups: list[dict[str, Any]] = []
        groups = row.get("groups")
        if isinstance(groups, dict):
            for group in ALL_GROUPS:
                if group not in groups:
                    failed_groups.append(
                        {
                            "group": group,
                            "attempts": None,
                            "successes": None,
                            "controlled503": None,
                            "controlled503Percent": None,
                            "unexpected": None,
                            "attemptP95Ms": None,
                            "successP95Ms": None,
                            "budgetMs": expected_budget_ms(scenario, group),
                        }
                    )
                    continue
                metrics = _extract_group_metrics(groups.get(group), scenario, group)
                if metrics is None:
                    entry = groups.get(group)
                    raw_budget = (
                        safe_int(entry.get("budgetMs"))
                        if isinstance(entry, dict)
                        else None
                    )
                    failed_groups.append(
                        {
                            "group": group,
                            "attempts": (
                                safe_int(entry.get("attempts"))
                                if isinstance(entry, dict)
                                else None
                            ),
                            "successes": (
                                safe_int(entry.get("successes"))
                                if isinstance(entry, dict)
                                else None
                            ),
                            "controlled503": (
                                safe_int(entry.get("controlled503"))
                                if isinstance(entry, dict)
                                else None
                            ),
                            "controlled503Percent": None,
                            "unexpected": (
                                safe_int(entry.get("unexpected"))
                                if isinstance(entry, dict)
                                else None
                            ),
                            "attemptP95Ms": (
                                round(p95, 3)
                                if isinstance(entry, dict)
                                and (p95 := safe_float(entry.get("attemptP95Ms")))
                                is not None
                                else None
                            ),
                            "successP95Ms": (
                                round(sp95, 3)
                                if isinstance(entry, dict)
                                and (sp95 := safe_float(entry.get("successP95Ms")))
                                is not None
                                else None
                            ),
                            "budgetMs": (
                                raw_budget
                                if raw_budget is not None
                                else expected_budget_ms(scenario, group)
                            ),
                        }
                    )
                    continue
                group_ok = recompute_group_passed(
                    scenario,
                    group,
                    metrics["attempts"],
                    metrics["controlled"],
                    metrics["unexpected"],
                    metrics["attempt_p95"],
                    metrics["success_p95"],
                )
                if not group_ok:
                    failed_groups.append(
                        {
                            "group": group,
                            "attempts": metrics["attempts"],
                            "successes": metrics["successes"],
                            "controlled503": metrics["controlled"],
                            "controlled503Percent": (
                                round(pct_503, 4)
                                if (
                                    pct_503 := safe_percent(
                                        metrics["controlled"], metrics["attempts"]
                                    )
                                )
                                is not None
                                else None
                            ),
                            "unexpected": metrics["unexpected"],
                            "attemptP95Ms": round(metrics["attempt_p95"], 3),
                            "successP95Ms": (
                                round(metrics["success_p95"], 3)
                                if metrics["success_p95"] is not None
                                else None
                            ),
                            "budgetMs": metrics["budget_ms"],
                        }
                    )
        failures.append(
            {
                "scenario": scenario,
                "clients": row.get("clients"),
                "round": row.get("round"),
                "policy": row.get("policy"),
                "performancePassed": perf_ok,
                "resourcePassed": res_ok,
                "routePassed": row.get("routePassed"),
                "recoveryPassed": row.get("recoveryPassed", True),
                "connectionTimeouts": row.get("connectionTimeouts"),
                "mavenExitCode": row.get("mavenExitCode"),
                "failedGroups": failed_groups,
            }
        )
    return failures


def summarize_policy(
    policy: str,
    perf_rows: list[tuple[str, dict[str, Any]]],
    res_rows: list[dict[str, Any]],
    recomputed_perf_pass: dict[tuple[str, int, int, str], bool],
    recomputed_res_pass: dict[tuple[str, int, int, str], bool],
) -> dict[str, Any]:
    p_perf = [
        (sc, row)
        for sc, row in perf_rows
        if isinstance(row, dict) and row.get("policy") == policy
    ]
    p_res = [
        row for row in res_rows if isinstance(row, dict) and row.get("policy") == policy
    ]

    healthy_rows = [(sc, row) for sc, row in p_perf if sc == "healthy"]
    fault_rows = [(sc, row) for sc, row in p_perf if sc in FAULT_SCENARIOS]
    recovery_rows = [(sc, row) for sc, row in p_perf if sc == "recovery"]

    probes = [
        probe
        for sc, row in p_perf
        if sc != "healthy"
        and (probe := safe_float(row.get("recoveryProbeMs"))) is not None
    ]
    pg_peaks = [
        peak for row in p_res if (peak := _extract_service_peak(row, "pg")) is not None
    ]
    es_peaks = [
        peak for row in p_res if (peak := _extract_service_peak(row, "es")) is not None
    ]
    worst_pg = max(pg_peaks, key=lambda item: item["peakBytes"], default=None)
    worst_es = max(es_peaks, key=lambda item: item["peakBytes"], default=None)

    app_cpus = [
        val
        for row in p_res
        if (val := safe_float(row.get("appCpuMeasuredSeconds"))) is not None
    ]
    es_cpus = [
        val
        for row in p_res
        if (val := safe_float(row.get("esCpuLifetimeSeconds"))) is not None
    ]
    jvm_heaps = [
        val
        for row in p_res
        if (val := safe_int(row.get("jvmHeapEndBytes"))) is not None
    ]
    maven_rss_values = [
        val
        for row in p_res
        if (val := safe_int(row.get("timedMavenMaxRssKiB"))) is not None
    ]
    timeout_values = [
        int(val)
        for _, row in p_perf
        if (val := safe_float(row.get("connectionTimeouts"))) is not None
        and 0 <= val <= MAX_BOUNDED_INT
    ]

    diagnostics = {
        "maxAppCpuMeasuredSeconds": round(max(app_cpus), 3) if app_cpus else None,
        "maxEsCpuLifetimeSeconds": round(max(es_cpus), 3) if es_cpus else None,
        "maxJvmHeapEndBytes": max(jvm_heaps) if jvm_heaps else None,
        "maxTimedMavenMaxRssKiB": (max(maven_rss_values) if maven_rss_values else None),
        "totalConnectionTimeouts": sum(timeout_values),
        "oomOrKilledCells": sum(
            1
            for row in p_res
            if row.get("oomOrKilledProcessObserved") is True
            or row.get("mavenExitCode") in (137, 9)
        ),
        "routeFailedCells": sum(
            1 for _, row in p_perf if row.get("routePassed") is not True
        ),
        "recoveryFailedCells": sum(
            1
            for sc, row in p_perf
            if sc != "healthy" and row.get("recoveryPassed") is not True
        ),
        "maxRecoveryProbeMs": round(max(probes), 3) if probes else None,
        "minRecoveryProbeMs": round(min(probes), 3) if probes else None,
    }
    return {
        "policy": policy,
        "observedCells": len(p_perf),
        "healthyPassedCells": sum(
            1
            for sc, r in healthy_rows
            if (key := safe_cell_key(r, sc)) is not None
            and recomputed_perf_pass.get(key, False)
        ),
        "healthyTotalCells": len(healthy_rows),
        "faultPassedCells": sum(
            1
            for sc, r in fault_rows
            if (key := safe_cell_key(r, sc)) is not None
            and recomputed_perf_pass.get(key, False)
        ),
        "faultTotalCells": len(fault_rows),
        "recoveryPassedCells": sum(
            1
            for sc, r in recovery_rows
            if (key := safe_cell_key(r, sc)) is not None
            and recomputed_perf_pass.get(key, False)
        ),
        "recoveryTotalCells": len(recovery_rows),
        "resourcePassedCells": sum(
            1
            for r in p_res
            if (key := safe_cell_key(r)) is not None
            and recomputed_res_pass.get(key, False)
        ),
        "resourceTotalCells": len(p_res),
        "regimes": {
            "healthy": summarize_regime(p_perf, ("healthy",)),
            "fault": summarize_regime(p_perf, FAULT_SCENARIOS),
            "recovery": summarize_regime(p_perf, ("recovery",)),
        },
        "byScenario": {
            scenario: summarize_regime(p_perf, (scenario,))
            for scenario in ALL_SCENARIOS
        },
        "resources": {
            "worstPg": worst_pg,
            "worstEs": worst_es,
            "diagnostics": diagnostics,
        },
        "failingCells": collect_failing_cells(
            p_perf, recomputed_perf_pass, recomputed_res_pass
        ),
    }


def evaluate_consolidated(
    healthy_verdict: dict[str, Any],
    fault_verdict: dict[str, Any],
    resource_verdict: dict[str, Any],
    source_sha: str,
    source_run_id: int,
    resource_run_id: int,
    raw_root: Path | None = None,
) -> dict[str, Any]:
    require(bool(SHA_PATTERN.fullmatch(source_sha)), "invalid source SHA")
    problems: list[str] = []

    if not isinstance(healthy_verdict, dict):
        problems.append("healthy verdict payload is not an object")
        healthy_verdict = {}
    if not isinstance(fault_verdict, dict):
        problems.append("fault verdict payload is not an object")
        fault_verdict = {}
    if not isinstance(resource_verdict, dict):
        problems.append("resource verdict payload is not an object")
        resource_verdict = {}

    raw_healthy_rows = healthy_verdict.get("rows")
    healthy_rows_list = raw_healthy_rows if isinstance(raw_healthy_rows, list) else []
    if not isinstance(raw_healthy_rows, list):
        problems.append("healthy verdict rows is not a list")

    raw_fault_rows = fault_verdict.get("rows")
    fault_rows_list = raw_fault_rows if isinstance(raw_fault_rows, list) else []
    if not isinstance(raw_fault_rows, list):
        problems.append("fault verdict rows is not a list")

    raw_res_rows = resource_verdict.get("rows")
    res_rows = list(raw_res_rows) if isinstance(raw_res_rows, list) else []
    if not isinstance(raw_res_rows, list):
        problems.append("resource verdict rows is not a list")

    if healthy_verdict.get("sha") != source_sha:
        problems.append("healthy verdict SHA mismatch")
    if healthy_verdict.get("evidenceComplete") is not True:
        problems.append("healthy verdict evidence incomplete")
    if (
        healthy_verdict.get("expectedCells") != EXPECTED_HEALTHY_CELLS
        or healthy_verdict.get("observedCells") != EXPECTED_HEALTHY_CELLS
        or len(healthy_rows_list) != EXPECTED_HEALTHY_CELLS
    ):
        problems.append("healthy verdict cell count != 12")
    if healthy_verdict.get("problems"):
        problems.append(f"healthy verdict has problems: {healthy_verdict['problems']}")

    if fault_verdict.get("sha") != source_sha:
        problems.append("fault verdict SHA mismatch")
    if fault_verdict.get("healthySha") != source_sha:
        problems.append("fault verdict healthySha mismatch")
    if fault_verdict.get("evidenceComplete") is not True:
        problems.append("fault verdict evidence incomplete")
    if (
        fault_verdict.get("expectedCells") != EXPECTED_FAULT_CELLS
        or fault_verdict.get("observedCells") != EXPECTED_FAULT_CELLS
        or len(fault_rows_list) != EXPECTED_FAULT_CELLS
    ):
        problems.append("fault verdict cell count != 48")
    if fault_verdict.get("problems"):
        problems.append(f"fault verdict has problems: {fault_verdict['problems']}")

    if resource_verdict.get("sourceSha") != source_sha:
        problems.append("resource verdict sourceSha mismatch")
    if resource_verdict.get("sourceRunId") != source_run_id:
        problems.append("resource verdict sourceRunId mismatch")
    if resource_verdict.get("sourceCompleted") is not True:
        problems.append("resource verdict sourceCompleted is not true")
    if resource_verdict.get("evidenceComplete") is not True:
        problems.append("resource verdict evidence incomplete")
    if (
        resource_verdict.get("expectedCells") != EXPECTED_TOTAL_CELLS
        or resource_verdict.get("observedCells") != EXPECTED_TOTAL_CELLS
        or len(res_rows) != EXPECTED_TOTAL_CELLS
    ):
        problems.append("resource verdict cell count != 60")
    if resource_verdict.get("problems") or resource_verdict.get(
        "performanceEvidenceProblems"
    ):
        problems.append("resource verdict contains problems")

    perf_rows: list[tuple[str, dict[str, Any]]] = []
    perf_index: dict[tuple[str, int, int, str], dict[str, Any]] = {}
    recomputed_perf_pass: dict[tuple[str, int, int, str], bool] = {}

    for row in healthy_rows_list:
        key = safe_cell_key(row, "healthy")
        if key is None:
            problems.append("malformed healthy row identity")
            continue
        if key in perf_index:
            problems.append(f"duplicate healthy row {key}")
        perf_index[key] = row
        perf_rows.append(("healthy", row))
        recomputed_perf_pass[key] = validate_and_recompute_perf_row(
            row, "healthy", problems
        )

    for row in fault_rows_list:
        key = safe_cell_key(row)
        if key is None:
            problems.append("malformed fault row identity")
            continue
        scenario = key[0]
        if key in perf_index:
            problems.append(f"duplicate fault row {key}")
        perf_index[key] = row
        perf_rows.append((scenario, row))
        recomputed_perf_pass[key] = validate_and_recompute_perf_row(
            row, scenario, problems
        )

    res_index: dict[tuple[str, int, int, str], dict[str, Any]] = {}
    recomputed_res_pass: dict[tuple[str, int, int, str], bool] = {}
    releases: set[str] = set()
    clusters: set[str] = set()
    containers: set[str] = set()

    for row in res_rows:
        key = safe_cell_key(row)
        if key is None:
            problems.append("malformed resource row identity")
            continue
        if key in res_index:
            problems.append(f"duplicate resource row {key}")
        res_index[key] = row
        release_id = row.get("releaseId")
        cluster_id = row.get("esClusterUuid")
        container_id = row.get("esContainerId")
        if not isinstance(release_id, str) or not UUID_PATTERN.fullmatch(release_id):
            problems.append(f"{key}: invalid releaseId {release_id}")
        if not isinstance(cluster_id, str) or cluster_id in ("", "_na_"):
            problems.append(f"{key}: invalid esClusterUuid {cluster_id}")
        if not isinstance(container_id, str) or not CID_PATTERN.fullmatch(container_id):
            problems.append(f"{key}: invalid esContainerId {container_id}")
        if release_id in releases:
            problems.append(f"reused releaseId {release_id}")
        if cluster_id in clusters:
            problems.append(f"reused esClusterUuid {cluster_id}")
        if container_id in containers:
            problems.append(f"reused esContainerId {container_id}")
        releases.add(str(release_id))
        clusters.add(str(cluster_id))
        containers.add(str(container_id))
        recomputed_res_pass[key] = validate_and_recompute_resource_row(row, problems)

    expected_keys = {
        (scenario, clients, round_no, policy)
        for scenario in ALL_SCENARIOS
        for clients in CLIENTS_LIST
        for round_no in ROUNDS_LIST
        for policy in POLICIES
    }
    if set(perf_index) != expected_keys:
        problems.append(
            "performance matrix keys mismatch: "
            f"missing={len(expected_keys - set(perf_index))}"
        )
    if set(res_index) != expected_keys:
        problems.append(
            "resource matrix keys mismatch: "
            f"missing={len(expected_keys - set(res_index))}"
        )
    for key in sorted(expected_keys & set(perf_index) & set(res_index)):
        if perf_index[key].get("releaseId") != res_index[key].get("releaseId"):
            problems.append(
                f"{key}: releaseId mismatch between performance and resource"
            )

    raw_verified = False
    raw_cells_verified = 0
    raw_sql_summary = _empty_raw_sql_summary()
    if raw_root is None:
        problems.append(
            "raw evidence missing (--raw-root omitted): "
            "summary-only evaluation is non-gating and cannot PASS"
        )
    elif not raw_root.is_dir():
        problems.append(f"raw evidence root not found or not a directory: {raw_root}")
    else:
        raw_ok, raw_problems, raw_cells_verified, raw_sql_summary = (
            verify_raw_paired_evidence(raw_root, source_sha, perf_index, res_index)
        )
        raw_verified = raw_ok
        problems.extend(raw_problems)
        if raw_cells_verified != EXPECTED_TOTAL_CELLS:
            problems.append(
                "raw evidence incomplete: verified "
                f"{raw_cells_verified}/{EXPECTED_TOTAL_CELLS} raw cells"
            )

    # Independently recompute top-level policy verdicts and detect forged flags.
    recomputed_healthy_policies = {
        policy: (
            len(healthy_rows_list) == EXPECTED_HEALTHY_CELLS
            and all(
                recomputed_perf_pass.get(("healthy", c, r, policy), False)
                for c in CLIENTS_LIST
                for r in ROUNDS_LIST
            )
        )
        for policy in POLICIES
    }
    recomputed_fault_policies = {
        policy: (
            recomputed_healthy_policies[policy]
            and len(fault_rows_list) == EXPECTED_FAULT_CELLS
            and all(
                recomputed_perf_pass.get((sc, c, r, policy), False)
                for sc in ("missing", "transport", "slow", "recovery")
                for c in CLIENTS_LIST
                for r in ROUNDS_LIST
            )
        )
        for policy in POLICIES
    }
    recomputed_resource_policies = {
        policy: (
            len(res_rows) == EXPECTED_TOTAL_CELLS
            and all(
                recomputed_res_pass.get((sc, c, r, policy), False)
                for sc in ALL_SCENARIOS
                for c in CLIENTS_LIST
                for r in ROUNDS_LIST
            )
        )
        for policy in POLICIES
    }
    recomputed_eligible = {
        policy: (
            recomputed_healthy_policies[policy]
            and recomputed_fault_policies[policy]
            and recomputed_resource_policies[policy]
        )
        for policy in POLICIES
    }

    if healthy_verdict.get("policies") != recomputed_healthy_policies:
        problems.append(
            "forged/inconsistent healthy_verdict.policies "
            f"(claimed={healthy_verdict.get('policies')}, "
            f"recomputed={recomputed_healthy_policies})"
        )
    expected_healthy_v = "PASS" if any(recomputed_healthy_policies.values()) else "HOLD"
    if healthy_verdict.get("verdict") != expected_healthy_v:
        problems.append(
            "forged/inconsistent healthy_verdict.verdict "
            f"(claimed={healthy_verdict.get('verdict')}, recomputed={expected_healthy_v})"
        )

    if fault_verdict.get("policies") != recomputed_fault_policies:
        problems.append(
            "forged/inconsistent fault_verdict.policies "
            f"(claimed={fault_verdict.get('policies')}, "
            f"recomputed={recomputed_fault_policies})"
        )
    expected_fault_v = "PASS" if any(recomputed_fault_policies.values()) else "HOLD"
    if fault_verdict.get("verdict") != expected_fault_v:
        problems.append(
            "forged/inconsistent fault_verdict.verdict "
            f"(claimed={fault_verdict.get('verdict')}, recomputed={expected_fault_v})"
        )

    if resource_verdict.get("resourcePolicies") != recomputed_resource_policies:
        problems.append(
            "forged/inconsistent resource_verdict.resourcePolicies "
            f"(claimed={resource_verdict.get('resourcePolicies')}, "
            f"recomputed={recomputed_resource_policies})"
        )
    if resource_verdict.get("performancePolicies") != recomputed_fault_policies:
        problems.append(
            "forged/inconsistent resource_verdict.performancePolicies "
            f"(claimed={resource_verdict.get('performancePolicies')}, "
            f"recomputed={recomputed_fault_policies})"
        )
    if resource_verdict.get("eligiblePolicies") != recomputed_eligible:
        problems.append(
            "forged/inconsistent resource_verdict.eligiblePolicies "
            f"(claimed={resource_verdict.get('eligiblePolicies')}, "
            f"recomputed={recomputed_eligible})"
        )
    expected_res_v = "PASS" if any(recomputed_resource_policies.values()) else "HOLD"
    expected_comb_v = "PASS" if any(recomputed_eligible.values()) else "HOLD"
    if resource_verdict.get("resourceVerdict") != expected_res_v:
        problems.append(
            "forged/inconsistent resource_verdict.resourceVerdict "
            f"(claimed={resource_verdict.get('resourceVerdict')}, "
            f"recomputed={expected_res_v})"
        )
    if resource_verdict.get("combinedVerdict") != expected_comb_v:
        problems.append(
            "forged/inconsistent resource_verdict.combinedVerdict "
            f"(claimed={resource_verdict.get('combinedVerdict')}, "
            f"recomputed={expected_comb_v})"
        )

    evidence_complete = (
        len(perf_rows) == EXPECTED_TOTAL_CELLS
        and len(res_rows) == EXPECTED_TOTAL_CELLS
        and raw_verified
        and raw_cells_verified == EXPECTED_TOTAL_CELLS
        and not problems
    )

    policy_summaries = {
        policy: summarize_policy(
            policy, perf_rows, res_rows, recomputed_perf_pass, recomputed_res_pass
        )
        for policy in POLICIES
    }
    for policy in POLICIES:
        policy_summaries[policy]["resources"]["diagnostics"]["rawSqlDiagnostics"] = (
            raw_sql_summary[policy]
        )

    eligible = {
        policy: evidence_complete and recomputed_eligible[policy] for policy in POLICIES
    }

    recommended_policy: str | None = None
    recommendation_rationale = "HOLD: no policy passed complete consolidated evidence"
    if evidence_complete:
        if eligible["control"]:
            recommended_policy = "control"
            if eligible["candidate"]:
                recommendation_rationale = (
                    "Both Control and Candidate passed synthetic MVP; prefer simpler "
                    "default Control and keep Candidate OFF per DEC-R4C-02/R5 handover"
                )
            else:
                recommendation_rationale = (
                    "Only Control passed all 30/30 synthetic MVP cells (Healthy, "
                    "Fault/Recovery, Resource); Candidate failed fault cells and "
                    "remains OFF"
                )
        elif eligible["candidate"]:
            recommended_policy = "candidate"
            recommendation_rationale = (
                "Only Candidate passed synthetic MVP; requires explicit PO/TL "
                "activation review and tested rollback (no automatic enablement)"
            )

    consolidated_verdict = (
        "PASS" if evidence_complete and recommended_policy is not None else "HOLD"
    )

    return {
        "schemaVersion": 2,
        "sourceSha": source_sha,
        "sourceRunId": source_run_id,
        "sourceRunAttempt": 1,
        "resourceRunId": resource_run_id,
        "scope": (
            "Synthetic 504-word MVP screening consolidation only; "
            "not real HSK1 acceptance, production sizing, or independent QA sign-off"
        ),
        "expectedCells": EXPECTED_TOTAL_CELLS,
        "observedCells": len(perf_rows),
        "expectedAttempts": EXPECTED_TOTAL_ATTEMPTS,
        "observedAttempts": _sum_observed_attempts(perf_rows),
        "rawPairedSchedulesVerified": raw_verified,
        "rawSamplesAndResourcesRecomputed": raw_verified,
        "rawCellsVerified": raw_cells_verified,
        "evidenceComplete": evidence_complete,
        "problems": problems,
        "eligiblePolicies": eligible,
        "recommendedSyntheticMvpPolicy": recommended_policy,
        "recommendationRationale": recommendation_rationale,
        "candidateDefault": "OFF",
        "consolidatedVerdict": consolidated_verdict,
        "scale50kVerdict": "HOLD",
        "realHsk1Acceptance": "BLOCKED",
        "productionSizingVerdict": "HOLD",
        "independentQaVerdict": "HOLD",
        "mergeVerdict": "HOLD",
        "policies": policy_summaries,
        "missingDiagnosticEvidence": list(MISSING_DIAGNOSTIC_EVIDENCE),
    }


def render_markdown(verdict: dict[str, Any]) -> str:
    lines: list[str] = [
        "# R505-07 Consolidated Synthetic MVP Verdict (Machine-Generated)",
        "",
        f"- Source SHA: `{verdict['sourceSha']}` (run `{verdict['sourceRunId']}`, attempt `{verdict['sourceRunAttempt']}`)",
        f"- Resource Run: `{verdict['resourceRunId']}`",
        f"- Observed cells: `{verdict['observedCells']}/{verdict['expectedCells']}` (`{verdict['observedAttempts']}/{verdict['expectedAttempts']}` attempts)",
        f"- Raw paired schedules & raw samples/resources recomputed: `{verdict['rawSamplesAndResourcesRecomputed']}` (`{verdict['rawCellsVerified']}` raw cells)",
        f"- Evidence complete: `{verdict['evidenceComplete']}`",
        f"- Eligible policies: `control={verdict['eligiblePolicies']['control']}`, `candidate={verdict['eligiblePolicies']['candidate']}`",
        f"- Recommended synthetic MVP policy: `{verdict['recommendedSyntheticMvpPolicy']}` (`candidateDefault={verdict['candidateDefault']}`)",
        f"- Consolidated verdict: `{verdict['consolidatedVerdict']}` | 50K: `{verdict['scale50kVerdict']}` | Real HSK1: `{verdict['realHsk1Acceptance']}` | Production sizing: `{verdict['productionSizingVerdict']}` | Independent QA: `{verdict['independentQaVerdict']}` | Merge: `{verdict['mergeVerdict']}`",
        "",
    ]
    if verdict["problems"]:
        lines.append("## Problems")
        for problem in verdict["problems"]:
            lines.append(f"- {problem}")
        lines.append("")

    lines.append("## Policy Summary")
    lines.append(
        "| Policy | Healthy | Fault | Recovery | Resource | Eligible | Worst PG Peak | Worst ES Peak | Max Recovery Probe (ms) |"
    )
    lines.append("|---|---|---|---|---|---|---:|---:|---:|")
    for policy in POLICIES:
        p = verdict["policies"][policy]
        pg = p["resources"]["worstPg"]
        es = p["resources"]["worstEs"]
        diag = p["resources"]["diagnostics"]
        pg_str = (
            f"{pg['peakPercent']:.2f}% ({pg['peakBytes']} B, {pg['scenario']}/{pg['clients']}c/r{pg['round']})"
            if pg
            else "N/A"
        )
        es_str = (
            f"{es['peakPercent']:.2f}% ({es['peakBytes']} B, {es['scenario']}/{es['clients']}c/r{es['round']})"
            if es
            else "N/A"
        )
        lines.append(
            f"| `{policy}` | {p['healthyPassedCells']}/{p['healthyTotalCells']} | "
            f"{p['faultPassedCells']}/{p['faultTotalCells']} | "
            f"{p['recoveryPassedCells']}/{p['recoveryTotalCells']} | "
            f"{p['resourcePassedCells']}/{p['resourceTotalCells']} | "
            f"{verdict['eligiblePolicies'][policy]} | {pg_str} | {es_str} | "
            f"{diag['maxRecoveryProbeMs']} |"
        )
    lines.append("")

    for regime in ("healthy", "fault", "recovery"):
        lines.append(f"## Worst Per-Group Metrics — `{regime}`")
        lines.append(
            "| Policy | Group | Budget (ms) | Worst Attempt P95 (ms) | Worst Success P95 (ms) | Worst 503 % | Failed Cells | Unexpected |"
        )
        lines.append("|---|---|---:|---|---|---|---:|---:|")
        for policy in POLICIES:
            groups = verdict["policies"][policy]["regimes"][regime]
            for group in ALL_GROUPS:
                g = groups[group]
                wa = g["worstAttemptP95"]
                ws = g["worstSuccessP95"]
                w5 = g["worstControlled503"]
                wa_s = (
                    f"{wa['ms']:.3f} ({wa['scenario']}/{wa['clients']}c/r{wa['round']})"
                    if wa
                    else "N/A"
                )
                ws_s = (
                    f"{ws['ms']:.3f} ({ws['scenario']}/{ws['clients']}c/r{ws['round']})"
                    if ws
                    else "N/A"
                )
                w5_s = (
                    f"{w5['percent']:.4f}% ({w5['count']}/{w5['attempts']}, {w5['scenario']}/{w5['clients']}c/r{w5['round']})"
                    if w5
                    else "N/A"
                )
                budget = wa["budgetMs"] if wa else "N/A"
                lines.append(
                    f"| `{policy}` | `{group}` | {budget} | {wa_s} | {ws_s} | {w5_s} | {g['failedCells']} | {g['totalUnexpected']} |"
                )
        lines.append("")

    lines.append("## Failing Cells Detail")
    any_failures = False
    for policy in POLICIES:
        for cell in verdict["policies"][policy]["failingCells"]:
            any_failures = True
            lines.append(
                f"### `{policy}` — `{cell['scenario']}` / {cell['clients']} clients / round {cell['round']} "
                f"(perf={cell['performancePassed']}, res={cell['resourcePassed']}, route={cell['routePassed']}, "
                f"recovery={cell['recoveryPassed']}, timeouts={cell['connectionTimeouts']}, exit={cell['mavenExitCode']})"
            )
            for fg in cell["failedGroups"]:
                lines.append(
                    f"- `{fg['group']}`: attemptP95={fg['attemptP95Ms']}ms, "
                    f"successP95={fg['successP95Ms']}ms (budget {fg['budgetMs']}ms), "
                    f"503={fg['controlled503']}/{fg['attempts']} ({fg['controlled503Percent']}%), "
                    f"unexpected={fg['unexpected']}"
                )
    if not any_failures:
        lines.append("- None")
    lines.append("")

    lines.append("## Resource Diagnostics & Missing Evidence")
    for policy in POLICIES:
        diag = verdict["policies"][policy]["resources"]["diagnostics"]
        sql_diag = diag.get("rawSqlDiagnostics") or {}
        lines.append(
            f"- `{policy}`: maxAppCpuMeasuredSeconds={diag['maxAppCpuMeasuredSeconds']}, "
            f"maxEsCpuLifetimeSeconds={diag['maxEsCpuLifetimeSeconds']}, "
            f"maxJvmHeapEndBytes={diag['maxJvmHeapEndBytes']}, "
            f"maxTimedMavenMaxRssKiB={diag['maxTimedMavenMaxRssKiB']}, "
            f"maxSqlExecutions={sql_diag.get('maxSqlExecutions')}, "
            f"maxSqlSelects={sql_diag.get('maxSqlSelects')}, "
            f"timeouts={diag['totalConnectionTimeouts']}, oomCells={diag['oomOrKilledCells']}"
        )
    for gap in verdict["missingDiagnosticEvidence"]:
        lines.append(f"- GAP: {gap}")
    lines.append("")
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--healthy", type=Path, required=True)
    parser.add_argument("--fault", type=Path, required=True)
    parser.add_argument("--resource", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--source-run-id", type=int, required=True)
    parser.add_argument("--resource-run-id", type=int, required=True)
    parser.add_argument("--raw-root", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--markdown-output", type=Path, default=None)
    args = parser.parse_args()

    result = evaluate_consolidated(
        load_json(args.healthy),
        load_json(args.fault),
        load_json(args.resource),
        args.sha,
        args.source_run_id,
        args.resource_run_id,
        raw_root=args.raw_root,
    )
    with args.output.open("x", encoding="utf-8") as target:
        json.dump(result, target, indent=2)
        target.write("\n")

    markdown = render_markdown(result)
    if args.markdown_output is not None:
        with args.markdown_output.open("x", encoding="utf-8") as target:
            target.write(markdown)

    compact = {key: value for key, value in result.items() if key not in ("policies",)}
    print("R505_CONSOLIDATED_GATE", json.dumps(compact))
    if result["consolidatedVerdict"] != "PASS":
        raise SystemExit(1)


if __name__ == "__main__":
    main()
