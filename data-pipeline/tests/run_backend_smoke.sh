#!/usr/bin/env bash
# CI-only isolated PostgreSQL and Spring Boot. Never uses a developer database.
set -euo pipefail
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
if [[ "${GITHUB_ACTIONS:-}" != "true" ]]; then
    echo "This test is reserved for disposable GitHub Actions runners."
    exit 1
fi
export DB_USERNAME=postgres
export DB_PASSWORD="$(openssl rand -hex 24)"
export DB_URL=jdbc:postgresql://127.0.0.1:15433/laoban_ci
export SPRING_PROFILES_ACTIVE=local
export IDENTITY_ENABLED=true
export IDENTITY_OTP_SECRET="$(openssl rand -base64 48)"
export IDENTITY_JWT_SECRET="$(openssl rand -base64 48)"
export MANAGEMENT_HEALTH_MAIL_ENABLED=false
export PORT=18080
export LAOBAN_ADMIN_EMAIL=pipeline-ci@example.test
export LAOBAN_ADMIN_PASSWORD="$(openssl rand -hex 24)"

docker run --rm -d --name "$container" \
    -e POSTGRES_PASSWORD="$DB_PASSWORD" -e POSTGRES_DB=laoban_ci \
    -p 127.0.0.1:15433:5432 postgres:17-alpine >/dev/null
for i in $(seq 1 60); do
    if docker exec "$container" pg_isready -U postgres -d laoban_ci >/dev/null; then
        break
    fi
    sleep 1
done
docker exec "$container" pg_isready -U postgres -d laoban_ci >/dev/null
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
    exit 1
fi
# Ephemeral fixture only, not a default account or application provisioning API.
docker exec -i "$container" psql -U postgres -d laoban_ci -v ON_ERROR_STOP=1 <<SQL
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO identity_users
    (id, email, username, full_name, password_hash, role, status, email_verified_at)
VALUES
    (gen_random_uuid(), 'pipeline-ci@example.test', 'pipeline_ci', 'CI Fixture',
     crypt('$LAOBAN_ADMIN_PASSWORD', gen_salt('bf', 12)), 'ADMIN', 'ACTIVE', now());
SQL
python ../data-pipeline/tests/backend_smoke.py
