# Identity — Local API UAT
Backend-first; Java 21 + IntelliJ, PostgreSQL and Mailpit via Docker. Only synthetic accounts. No Mobile/Admin Web.
## 1. Infrastructure
From repo root (existing deploy/.env, keep existing DB password and volume):
```powershell
docker compose --env-file deploy/.env -f deploy/docker-compose.yml stop backend
docker compose --env-file deploy/.env -f deploy/docker-compose.yml up -d postgres mailpit
```
Mailpit UI: http://127.0.0.1:8025. SMTP: 127.0.0.1:1025. Both loopback only; no real email delivery.
## 2. Existing deploy/.env
Keep existing database settings; add the following keys (replace secret placeholders, do not commit .env):
```dotenv
SPRING_PROFILES_ACTIVE=local
DB_URL=jdbc:postgresql://127.0.0.1:5432/laoban
DB_USERNAME=laoban
DB_PASSWORD=<existing local postgres password>
IDENTITY_ENABLED=true
IDENTITY_OTP_SECRET=<independent random secret>
IDENTITY_JWT_SECRET=<independent random secret>
MAIL_HOST=127.0.0.1
MAIL_PORT=1025
MAIL_FROM=no-reply@laoban.test
PORT=8080
```
Use your actual DB port/name/user. Generate two distinct secrets (PowerShell):
```powershell
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
1..2 | ForEach-Object {
  $bytes = New-Object byte[] 32
  $rng.GetBytes($bytes)
  [Convert]::ToBase64String($bytes)
}
$rng.Dispose()
```
Copy one output per secret into your local .env; don't share or log them. Re-import .env in existing IntelliJ Run Configuration and Reload Maven. Restart LaoBanApplication. Flyway V3–V6 will migrate existing database, no volume reset. With Identity enabled local health also checks SMTP.
## 3. Test sequence
Import contracts/postman/identity-local.postman_collection.json. Use a fresh disposable email (example.test), set password variable to a synthetic 12+ character password, max 72 UTF-8 bytes. Copy OTP from Mailpit to otp variable for each purpose; do not run whole collection blindly. Do not export/share token-filled collection.
| Sequence | Expected |
|---|---|
| Register email | 202 generic |
| Resend immediately | 202, no second mail |
| Verify with OTP + password | 204 |
| Repeat verify | 400 |
| Login | 200, access and refresh stored by Postman |
| Me | 200, role USER |
| Refresh | 200, new pair, old access invalid |
| USER admin status | 403 |
| Logout | 204, old access rejected 401 |
| Reset request, new OTP, verify, confirm | 202, 200, 204; all sessions revoked |
| Set password variable to newPassword; login again | 200 |
| Change request with current password, new OTP, verify, confirm | 202, 200, 204; all sessions revoked |
| Update password variable; login again | 200 |
| Delete request, new OTP, verify, confirm (disposable user only) | 202, 200, 204 |
| Login after deletion | 401; row still present, status DELETED |
Guest GET /api/v1/admin/status -> 401. No admin account seeded. CI tests create ADMIN fixtures to validate 200 without production bootstrap.
## 4. Automated tests
Docker must be running. From backend/ with Java 21:
```powershell
mvn -B verify
```
Pure JUnit unit tests + MockMvc/PostgreSQL Testcontainers + real SMTP/Mailpit smoke test. GitHub Actions runs all existing suites and uploads backend-junit-reports (JUnit XML) even on failure. Review actual job result before merging. No production CD.
## 5. Remaining gates
Local email registration uses email-only request, sets password upon OTP proof to prevent pre-registration password takeover. Access 15 min; refresh absolute 30 days, immediate session revocation. OTP and action grants 5 min; purpose/session isolation, 60 sec resend, max 5 wrong attempts. Deleted user row/email retained and password hash cleared, re-registration blocked until reuse policy approved. Production deployment, SMTP/retry/cleanup/abuse controls, secure admin provisioning, offline lifetime/privacy retention and device cleanup remain open. No frontend work.
