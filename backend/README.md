# Backend
Java 21, Maven 3.9+, Spring Boot 3.5.x, PostgreSQL 17. Backend-first: no mobile or admin web required.

From repository root (PowerShell):
```powershell
# Only copy on first setup; keep existing local password/volume consistent.
if (!(Test-Path deploy/.env)) { Copy-Item deploy/.env.example deploy/.env }
docker compose --env-file deploy/.env -f deploy/docker-compose.yml up -d --build
```
Set a local-only password in deploy/.env before first start. Health: http://localhost:8080/actuator/health; Swagger (local only): http://localhost:8080/swagger-ui.html.
Local/test profiles seed 20 synthetic words; production has no seed and exposes only health and public catalog GET endpoints.
To run Maven tests with Docker active: `cd backend; mvn -B verify`. Use Java 21.
Import [Postman collection](../contracts/postman/catalog-local.postman_collection.json); run the whole collection against a clean local demo DB. Fixture counts are deliberate. Do not run against production.
See [Backend-first roadmap](../docs/sprint/BACKEND_FIRST.md). Identity approval, Maven Wrapper, dependency review, content licensing remain open. No production deployment.
