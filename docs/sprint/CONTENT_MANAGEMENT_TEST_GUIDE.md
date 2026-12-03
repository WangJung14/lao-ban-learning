# Content management — local UAT
## 1. Run
From repo root:
```bash
git fetch origin
git switch --track origin/feature/backend-content-management
docker compose --env-file deploy/.env -f deploy/docker-compose.yml up -d postgres mailpit
```
If branch exists locally, switch to it then pull --ff-only. Stop backend container if running; run LaoBanApplication in IntelliJ Java 21 with existing deploy/.env, IDENTITY_ENABLED=true. Flyway V8–V15 add content tables; never delete the volume or rewrite old migrations. Existing identity and public demo catalog remain. No new secrets or infrastructure.
## 2. Operator ADMIN (local only)
Register and verify a disposable account with current identity APIs. In trusted PostgreSQL client replace the email placeholder with that verified account, check the returned row and commit only if correct:
```sql
BEGIN;
UPDATE identity_users
SET role='ADMIN', updated_at=now()
WHERE email=lower('admin-demo@example.test') AND status='ACTIVE' AND email_verified_at IS NOT NULL
RETURNING id,email,role;
UPDATE identity_sessions
SET revoked_at=now()
WHERE user_id IN (SELECT id FROM identity_users WHERE email=lower('admin-demo@example.test') AND status='ACTIVE' AND role='ADMIN' AND email_verified_at IS NOT NULL)
AND revoked_at IS NULL;
COMMIT;
```
Use ROLLBACK instead of COMMIT if the wrong account or no row is returned. No endpoint, no default administrator, no plaintext database password insert. Login again for JWT with ADMIN role. Don't commit credentials.
## 3. UAT
Open http://localhost:8080/swagger-ui.html or import contracts/postman/content-management-local.postman_collection.json. Set adminEmail/adminPassword privately; main workflow captures token and IDs, then creates curriculum, managed draft level, topic, word, character, revisions, import and audit. Run individually; character identity is global, reuse existing character if duplicate. Poll import until terminal state. Optional archive/retry/cancel calls require appropriate state; use disposable records. All writes are ADMIN-only, guest/user denied. Public GET /api/v1/words/{newWordId} returns 404 until publishing exists. Do not export a populated collection.
## 4. Import
POST /api/v1/admin/imports requires UUID Idempotency-Key (same actor/key/raw bytes returns same job). JSON envelope 5 MiB max, 1–1000 items, CREATE_ONLY and schemaVersion 1.0. Required source name/license reference is provenance metadata, not legal clearance. POST validate -> VALIDATED or VALIDATION_FAILED; GET errors returns paginated per-row errors/warnings. POST apply -> QUEUED; local scheduler claims, applies in one transaction, then COMPLETED or FAILED. No committed rows until completion. Retry up to three total claims with same validated draft version; otherwise submit new job. CANCEL allowed before processing. Invalid rows do not write vocabulary. Input schema: contracts/schemas/content-import.schema.json. Use synthetic content only.
## 5. Automated
Run Docker, then from backend: mvn -B verify. CI retains identity, catalog, architecture, SMTP, other workspace jobs. JUnit reports artifact. No production CD.
## 6. Explicit limitations
Local/test only, no publish, media, offline or frontend. One managed draft per level; legacy demo draft unchanged, clone active published snapshot instead. Curriculum archive currently requires no levels and no release history; level archive requires no released history/words; topic archive requires no linked words. Draft names/order are overlays, not live base metadata; later publishing must implement metadata snapshot readers and release lifecycle. Character revision links pin exact revision; editing word spelling/pinyin clears links. Only CREATE_ONLY import enabled, no UPDATE_EXISTING/UPSERT or cross-level attach-existing-word API yet. Word duplicate checks exact normalized content within target draft; similar Hanzi warnings in import, no auto-merge or linguistic correctness guarantee. Job validation synchronous (bounded), apply async; no live percent-complete estimate. Audit successes transactional and worker failures separate; not full security audit of every denied request. Production authorization, DB least privilege, retention and content license review still open.
