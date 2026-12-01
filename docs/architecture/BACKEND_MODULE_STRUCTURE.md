# Backend module structure
Architecture correction for Identity and Catalog, without changing HTTP contracts or Flyway V1–V6.
```
com.laoban
  identity/
    api/                 HTTP validation, request DTO, response mapping
    application/
      port/in/            RegistrationService, LoginService, PasswordResetService,
                          PasswordChangeService, AccountDeletionService
      port/out/           User/Otp/Grant/Session/RateLimitRepository,
                          PasswordHasher, TokenCrypto, AccessTokenIssuer
      model/              use-case result and OTP delivery event
      service/            implementations, transaction orchestration, shared OTP workflow
    domain/               UserAccount, AccountStatus, Role, OtpPurpose,
                          OtpChallenge, ActionGrant, RefreshSession, IdentityPolicy
    infrastructure/
      persistence/        Jdbc repository adapters, SQL and row mapping
      security/           BCrypt, HMAC, JWT signing/decoding
      mail/               SMTP listener AFTER_COMMIT
  catalog/
    api/
    application/         CatalogService, CatalogRepository ports, query projections, implementation
    domain/              CatalogSearch, normalization
    infrastructure/persistence/
  admin/api/             local status probe (no business service yet)
  shared/                cross-cutting security, HTTP errors, status
```
Dependencies point inward. Controller injects only a use-case interface. Application calls outbound ports, not JDBC/mail/JWT libraries; transaction scope stays at application service boundaries. Domain is plain Java. Infrastructure implements ports. Password reset, password change, and account deletion each have their own service interface and implementation, delegating only the shared OTP/grant mechanics to package-private AccountActionWorkflow. Transaction entry points stay on the public use-case methods; purpose checks remain explicit. OTP event is delivered synchronously after successful transaction commit; still not durable outbox. Existing SQL constraints and user->session lock order preserved. Read-model projections belong to application rather than HTTP package; catalog service owns repeatable-read snapshot. No JPA rewrite or new migrations, no mobile/admin web code changes.

## Quality gates
ArchUnit tests prevent direct API adapter/service-implementation dependencies, application infrastructure dependencies, and framework dependencies in domain. JUnit verifies domain rules and use cases using mocked outbound ports. Existing MockMvc/PostgreSQL and Mailpit suites remain. No skipped tests or contract changes intended. Future content/media modules follow this structure as features are added. A trivial static admin status probe needs no artificial business service.

Registration profile correction: V7 adds identity profile fields and a pending-registration adapter. Username/fullName are domain-validated; pending BCrypt hash and token HMAC bind activation to the same registration. Controller remains interface-only.
