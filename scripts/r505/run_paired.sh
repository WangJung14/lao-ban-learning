#!/usr/bin/env bash
# R505 CI-only paired workload: preserve the existing benchmark and own each container by ID.
set -Eeuo pipefail
: "${RUNNER_TEMP:?}" "${GITHUB_ACTIONS:?}" "${GITHUB_RUN_ID:?}" "${GITHUB_RUN_ATTEMPT:?}" "${R07_SOURCE_SHA:?}" "${SCENARIO:?}" "${CLIENTS:?}" "${ROUND:?}" "${MODE:?}"
test "$GITHUB_ACTIONS" = true
test "$(git rev-parse HEAD)" = "$R07_SOURCE_SHA"
case "$SCENARIO" in healthy|missing|transport|slow|recovery) ;; *) exit 2;; esac
case "$CLIENTS" in 5|10) ;; *) exit 2;; esac
case "$ROUND" in 1|2|3) ;; *) exit 2;; esac
case "$MODE" in smoke|full) ;; *) exit 2;; esac

sudo sysctl -w vm.max_map_count=1048576
mkdir -p r505-evidence backend/target/r505
cpuset=$(python -c 'import os; a=sorted(os.sched_getaffinity(0)); assert len(a)>=2; print(",".join(map(str,a[:2])))')
order="control candidate"
if [ "$ROUND" = 2 ]; then order="candidate control"; fi
smoke=true
if [ "$MODE" = full ]; then smoke=false; fi
owner="r505-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT-$SCENARIO-$CLIENTS-$ROUND"
cidfile="$RUNNER_TEMP/$owner.cid"
proxy_pid=""
failed=0
evidence=""

cleanup() {
  local rc=0 cid actual
  if [ -n "$proxy_pid" ]; then
    kill "$proxy_pid" 2>/dev/null || true
    wait "$proxy_pid" 2>/dev/null || true
    proxy_pid=""
  fi
  if [ -s "$cidfile" ]; then
    cid=$(cat "$cidfile")
    if ! [[ "$cid" =~ ^[0-9a-f]{64}$ ]]; then
      echo "Invalid container ID; refusing cleanup" >&2
      return 1
    fi
    actual=$(docker inspect --format '{{index .Config.Labels "laoban.r505.owner"}}' "$cid") || return 1
    if [ "$actual" != "$owner" ]; then
      echo "Container ownership mismatch; refusing cleanup" >&2
      return 1
    fi
    # No --rm race. Remove this exact owned container synchronously, not a name.
    docker rm -f "$cid" || return 1
    rm -f "$cidfile"
  fi
  # Do not proceed if either loopback listener is still alive.
  python - <<'PY'
import socket
for port in (19210, 19211):
    with socket.socket() as conn:
        conn.settimeout(1)
        if conn.connect_ex(("127.0.0.1", port)) == 0:
            raise SystemExit(f"Unexpected listener remains on {port}")
PY
  rc=$?
  return "$rc"
}
on_exit() {
  local rc=$?
  trap - EXIT
  if ! cleanup; then rc=1; fi
  exit "$rc"
}
trap on_exit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
test ! -e "$cidfile"
# Refuse unexpected listeners before starting or deleting anything.
cleanup

for policy in $order; do
  evidence="$PWD/r505-evidence/$policy"
  mkdir -p "$evidence"
  test ! -e backend/target/r505/cell.json
  test ! -e "$cidfile"
  name="$owner-$policy"
  docker run -d --cidfile "$cidfile" --name "$name" --label "laoban.r505.owner=$owner" --memory=2g --memory-swap=2g --cpus=2 -p 127.0.0.1:19210:9200 -e discovery.type=single-node -e cluster.name=laoban-r0710-spike -e xpack.security.enabled=false -e "ES_JAVA_OPTS=-Xms1g -Xmx1g" docker.elastic.co/elasticsearch/elasticsearch:8.19.26
  cid=$(cat "$cidfile")
  printf '%s\n' "$cid" > "$evidence/es-container-id.txt"
  ready=false
  for i in $(seq 1 90); do
    if curl --fail --silent --max-time 3 http://127.0.0.1:19210/_cluster/health >/dev/null; then ready=true; break; fi
    sleep 2
  done
  test "$ready" = true
  curl --fail --silent http://127.0.0.1:19210/ > "$evidence/es-identity.json"
  echo healthy > "$RUNNER_TEMP/r505-fault-mode"
  python -u scripts/r505/diagnostic_proxy.py --mode-file "$RUNNER_TEMP/r505-fault-mode" > "$evidence/fault-proxy.log" 2>&1 &
  proxy_pid=$!
  proxy_ready=false
  for i in $(seq 1 30); do
    if curl --fail --silent --max-time 1 http://127.0.0.1:19211/healthz >/dev/null; then proxy_ready=true; break; fi
    sleep 1
  done
  test "$proxy_ready" = true
  enabled=false; limit=0; wait=0; waiters=0
  if [ "$policy" = candidate ]; then enabled=true; limit=2; wait=500; waiters=16; fi
  set +e
  (cd backend && /usr/bin/time -v -o "$evidence/process-time.txt" taskset -c "$cpuset" mvn -B -Dtest=CatalogPerformanceBenchmark -DargLine="-Xmx768m -XX:ActiveProcessorCount=2 -Djdk.httpclient.HttpClient.log=errors" -Dr07.words=504 -Dr07.poolSize=5 -Dr0716.paired=true -Dr4.resources=true -Dr4.dbMemoryMiB=2048 -Dr4.dbCpus=2 -Dr4.faultFile="$RUNNER_TEMP/r505-fault-mode" -Dr4.coldLimit="$limit" -Dr4.waitMs="$wait" -Dr4.maxWaiters="$waiters" -Dr4.earlyAdmission="$enabled" -Dr4.pageWindow="$enabled" -Dr4.singleFlight="$enabled" -Dr5.mvp=true -Dr5.smoke="$smoke" -Dr5.scenario="$SCENARIO" -Dr5.policy="$policy" -Dr5.clients="$CLIENTS" -Dr5.round="$ROUND" test) 2>&1 | tee "$evidence/maven.log"
  status=${PIPESTATUS[0]}
  set -e
  # Preserve cell result before any Docker evidence collection or teardown.
  if [ -f backend/target/r505/cell.json ]; then
    mv backend/target/r505/cell.json "$evidence/cell.json"
  else
    status=1
  fi
  printf '%s\n' "$status" > "$evidence/exit-code.txt"
  cp backend/target/surefire-reports/TEST-*.xml "$evidence/" || true
  for field in memory.max memory.peak memory.events cpu.max cpu.stat; do
    docker exec "$cid" cat "/sys/fs/cgroup/$field" > "$evidence/es-$field" || true
  done
  docker logs "$cid" > "$evidence/elasticsearch.log" 2>&1 || true
  docker inspect --format '{{.State.OOMKilled}}' "$cid" > "$evidence/es-oom-killed.txt"
  cleanup
  echo "R505_TEARDOWN_OK $name $cid"
  if [ "$status" != 0 ]; then failed=1; fi
done
test "$failed" = 0
