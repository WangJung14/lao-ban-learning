# Identity implementation — local/test only
FR-113–122; NFR-023–026. Backend-first. User confirmed 6-digit email OTP for reset/change and soft deletion. Proposed verification OTP also reused for signup. Remaining decisions: offline duration, production SMTP, admin provisioning, web cookie/CSRF, retention/anonymization, re-registration and recovery of deleted accounts. No production auth or admin writes until reviewed.
Provisional local implementation: email-only start of registration, then OTP + password activation (mobile may retain entered password in memory until verification). This prevents an unverified registration from fixing the victim's eventual password. Normalized email is unique including deleted rows until reuse policy approved. BCrypt password minimum 12 Java string characters, maximum 72 UTF-8 bytes, no trimming; no secrets in logs. Registration/resend return generic 202, valid OTP 5 min, 60 sec resend delay, 5 attempts per code, 5 sends/hour/email, local IP quota. Store OTP as keyed HMAC bound to challenge id/purpose. Configure Mailpit only on loopback. Email sent after DB commit, failure may require resend. No offline rights are issued. Subsequent slices below implement login/session, reset/change, logout/deletion separately. No production release.

## Login slice
Access JWT 15 minutes, HMAC SHA-256 with independent key, DB-backed session check on every bearer request. POST login generic 401 for invalid credentials or local quota exhaustion; GET me, POST logout current session (revocation immediate). Refresh implemented in next slice. No admin rights granted by registration; admin endpoints still denied. Local rate limits fixed hourly windows, not production distributed anti-abuse.

## Refresh slice
30-day absolute session expiry; opaque 256-bit token, HMAC at rest; rotate atomically under user/session locks, replay revokes family, previous JWT invalid immediately. Access expiry capped at family expiry. V5 revokes pre-refresh sessions once. Client must serialize refresh calls. No offline authorization grant. Reuse policy and production cleanup still pending.

## Password reset slice
Request generic 202, verify OTP into a 5-minute HMAC-hashed one-time action token, confirm new password. User row lock serializes verification/confirmation; reset invalidates all sessions, pending OTPs and grants. No user status change or deleted account recovery. Rate limits local only, SMTP delivery failure generic. Test password reset with Mailpit and a synthetic account.

## Password change slice
Authenticated current password proof, OTP and action grant tied to user + originating session. Only the current session may complete change; all sessions revoked after success. Reset and change tokens are not interchangeable. Request returns generic 400 for invalid proof/quota; valid resend cooldown returns 202. Login again after change.

## Account deletion slice
Soft delete: status DELETED, deleted_at set, password credential cleared; user ID/email row remains, sessions and outstanding OTP/grants revoked atomically. Current password and session-bound OTP/action grant required. Confirm is POST /api/v1/auth/account-deletion/confirm rather than DELETE with request body; explicit action for gateway compatibility. No restoration or email reuse until approved; no physical row deletion. Device cleanup remains mobile work, legal retention/anonymization remains a release gate. Only synthetic accounts for local testing.

## RBAC slice
Local GET /api/v1/admin/status is ADMIN-only; guest 401, USER 403, ADMIN 200. All other admin endpoints denied until individual contracts and CRUD are implemented. Registration never accepts a role. Tests provision synthetic ADMIN using SQL; production bootstrap is not implemented. Feature disabled means even auth routes deny access. Swagger declares bearer scheme. Production keeps identity disabled regardless of opt-in flag.

## Additional testing
Pure JUnit crypto tests, concurrent refresh replay integration test, real SMTP registration/activation through a pinned Mailpit container and PostgreSQL Testcontainers. CI keeps previous regression suites and uploads JUnit reports. Mailpit Docker and API references: https://mailpit.axllent.org/docs/install/docker/ and https://mailpit.axllent.org/docs/api-v1/. Only synthetic addresses, no external delivery.
