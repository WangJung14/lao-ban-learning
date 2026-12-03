#!/usr/bin/env bash
# CI-only isolated PostgreSQL and Spring Boot. Never uses a developer database.
set -euo pipefail
if [[ "${GITHUB_ACTIONS:-}" != "true" ]]; then
    echo "This test is reserved for disposable GitHub Actions runners."
    exit 1
fi
workdir="$(mktemp -d)"
container="laoban-pipeline-ci-${GITHUB_RUN_ID:-$$}-${GITHUB_RUN_ATTEMPT:-1}"
backend_pid=""
cleanup() {
    if [[ -n "$backend_pid" ]]; then
        kill "$backend_pid" 2>/dev/null || true
        wait "$backend_pid" 2>/dev/null || true
    fi
    docker rm -f "$container" >/dev/null 2>&1 || true
    rm -rf "$workdir"
}
trap cleanup EXIT
export DB_USERNAME=postgres
export DB_PASSWORD="$(openssl rand -hex 24)"
export DB_URL=jdbc:postgresql://127.0.0.1:15433/laoban_ci
export SPRING_PROFILES_ACTIVE=local
export IDENTITY_ENABLED=true
export MEDIA_STORAGE_ENABLED=true
export MEDIA_STORAGE_ROOT="$workdir/media"
export IDENTITY_OTP_SECRET="$(openssl rand -base64 48)"
export IDENTITY_JWT_SECRET="$(openssl rand -base64 48)"
export MANAGEMENT_HEALTH_MAIL_ENABLED=false
export PORT=18080
export LAOBAN_ADMIN_EMAIL=pipeline-ci@example.test
export LAOBAN_ADMIN_PASSWORD="$(openssl rand -hex 24)"

echo "Starting disposable PostgreSQL"
docker run --rm -d --name "$container" \
    -e POSTGRES_PASSWORD="$DB_PASSWORD" -e POSTGRES_DB=laoban_ci \
    -p 127.0.0.1:15433:5432 postgres:17-alpine >/dev/null
db_ready=false
for i in $(seq 1 60); do
    # The init-only temporary server listens on a Unix socket, not TCP.
    if docker exec "$container" pg_isready -h 127.0.0.1 -U postgres -d laoban_ci >/dev/null 2>&1; then
        db_ready=true
        break
    fi
    sleep 1
done
if [[ "$db_ready" != true ]]; then
    echo "Disposable PostgreSQL did not become TCP-ready."
    exit 1
fi
echo "PostgreSQL ready; starting backend jar"
java -jar target/laoban-backend-0.0.1-SNAPSHOT.jar >"$workdir/backend.log" 2>&1 &
backend_pid=$!
ready=false
for i in $(seq 1 90); do
    if curl --silent --fail http://127.0.0.1:18080/api/v1/levels >/dev/null; then
        ready=true
        break
    fi
    if ! kill -0 "$backend_pid" 2>/dev/null; then
        break
    fi
    sleep 1
done
if [[ "$ready" != true ]]; then
    echo "Disposable backend failed readiness; inspect setup."
    grep -E "APPLICATION FAILED TO START|Exception|Caused by:|Error starting" "$workdir/backend.log" | cut -c 1-240 | tail -15 || true
    exit 1
fi
# Ephemeral fixture only, not a default account or application provisioning API.
echo "Backend ready; creating isolated ADMIN fixture"
docker exec -i "$container" psql -U postgres -d laoban_ci -v ON_ERROR_STOP=1 <<SQL
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO identity_users
    (id, email, username, full_name, password_hash, role, status, email_verified_at)
VALUES
    (gen_random_uuid(), 'pipeline-ci@example.test', 'pipeline_ci', 'CI Fixture',
     crypt('$LAOBAN_ADMIN_PASSWORD', gen_salt('bf', 12)), 'ADMIN', 'ACTIVE', now());
SQL
echo "Running real CLI smoke"
python ../data-pipeline/tests/backend_smoke.py
