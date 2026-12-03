# Identity/Admin review — implementation status
Identity now has a local/test-only opt-in implementation: [IDENTITY_IMPLEMENTATION.md](IDENTITY_IMPLEMENTATION.md). This supersedes the earlier token-link proposal with six-digit email OTP and soft deletion. See [OpenAPI](../../contracts/openapi/identity.json), [Postman](../../contracts/postman/identity-local.postman_collection.json) and [local test guide](../sprint/IDENTITY_TEST_GUIDE.md).

## Still blocked for production
- OPEN-01: production SMTP, offline session lifetime/device cleanup, secure admin provisioning, email reuse/restore, privacy retention/anonymization, browser cookie/CSRF. Local policy uses immediate access revocation and a 30-day refresh family; no offline grant yet.
- Production abuse prevention, durable email delivery/retry/outbox, key rotation, session/OTP/rate-window retention cleanup, privacy and security review. Local fixed-window quotas are not production distributed protection.
- Admin CRUD remains denied; only local ADMIN status probe is available. No default account, no self-role elevation. Draft management needs schema/revision/audit review before writes.
- No client implementation in mobile/ or admin-web/. No deployment. Catalog GET remains public.
