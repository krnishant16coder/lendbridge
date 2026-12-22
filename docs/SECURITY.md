# LendBridge — Security

> This document describes the security model as implemented in the codebase, the controls that back each property, what is covered by automated tests, and the operational steps required before a production deployment. Companion documents: [ARCHITECTURE.md](ARCHITECTURE.md), [API_DOCUMENTATION.md](API_DOCUMENTATION.md), [BUSINESS_RULES.md](BUSINESS_RULES.md), [DOCKER_GUIDE.md](DOCKER_GUIDE.md).

---

## 1. Security objectives

| Objective | How it is met |
|---|---|
| Only invited users can obtain an account | No public registration endpoint exists. Accounts are created by accepting an admin invitation or by the one-time bootstrap administrator (`DataInitializer`). |
| Users only see their own ledger and their own data | URL-prefix role rules (`/admin/**`, `/provider/**`, `/recipient/**`) plus service-layer ownership filtering (`provider_user_id` / `recipient_user_id` = caller). Foreign resources return `404`. |
| Posted financial records cannot be silently altered | `DRAFT` records are editable; `ACTIVE`/`COMPLETED` records reject edits; payments are never updated or deleted, only reversed with a mandatory reason and full audit trail. |
| Stolen browser credentials are not trivially usable | Access token in `HttpOnly` cookie, refresh token in `HttpOnly; SameSite=Strict` cookie scoped to `/api/v1/auth`, double-submit CSRF header required on cookie-authenticated writes. |
| Stolen refresh tokens have a single use | Refresh tokens are opaque 256-bit random values, stored only as SHA-256 hashes, rotated on every use; replay of an already-rotated token revokes the whole token family. |
| Passwords are hard to crack offline | BCrypt strength 12; a 10–100 character policy with character-class requirements; login uses a dummy hash check for unknown emails to reduce timing/user-enumeration signals. |
| KYC documents stay private | Files live outside the web root in a private storage abstraction, only served through an authenticated, ownership-checked download endpoint that writes a `KYC_DOCUMENT_ACCESSED` audit entry. Uploads are type-, size- and signature-validated. |
| Every sensitive action is attributable | Append-only audit log with actor, action, entity, summary, JSON metadata, client IP and request id. |
| Credential endpoints resist brute force | Per-IP + path sliding-window rate limiter (default 20 requests/minute) on login, forgot/reset password, invitation preview and invitation acceptance. |
| Errors do not leak internals | Uniform `ApiError` envelope; stack traces, SQL, and framework messages are never included (`server.error.include-*: never`). |

---

## 2. Authentication

### 2.1 Access tokens (JWT, HS256)

- Issued by `JwtService` with `iss = lendbridge` (configurable `lendbridge.security.jwt-issuer`), `sub = user id`, claims `role` and `email`, `jti` (random UUID), `iat`, `exp` (15 minutes by default, `ACCESS_TOKEN_MINUTES`).
- Signed with HMAC-SHA256 using `JWT_SECRET`. Startup fails fast if the secret is missing or shorter than 32 bytes.
- `JwtAuthenticationFilter` accepts the token from `Authorization: Bearer <jwt>` **or** from the `lb_access` cookie when no Bearer header is present.
- On every request the filter **reloads the user from the database** and rejects the token unless the account exists, is `ACTIVE`, and its current role still equals the `role` claim. Deactivation or role change therefore takes effect immediately for both web and mobile sessions; there is no server-side access-token denylist (the access token simply expires within 15 minutes and can no longer authenticate once the user is inactive).
- Invalid/expired tokens are ignored by the filter; the request continues unauthenticated and receives `401 UNAUTHENTICATED` from the entry point when it hits a protected endpoint.

### 2.2 Refresh tokens (opaque, rotating, hashed)

| Property | Implementation |
|---|---|
| Generation | 32 random bytes from `SecureRandom`, URL-safe Base64 (`Tokens`). The raw value is returned to the client once and never stored. |
| Storage | `refresh_tokens.token_hash` = hex SHA-256 of the raw token (unique index). |
| Lifetime | 7 days (`REFRESH_TOKEN_DAYS`); `expires_at` stored in UTC. |
| Client binding | `client_type` (`WEB`/`MOBILE`) must match on refresh, so a mobile refresh token cannot be replayed through the cookie channel or vice versa. |
| Rotation | Each successful refresh marks the presented token revoked (`revoked_at`) and issues a new token whose `replaced_by_id` points to its predecessor. |
| Reuse detection | Presenting an already-revoked token (other than a concurrent request for the same token that is still within its transaction) revokes the entire **token family** for that user via `RefreshTokenRevoker` (`@Transactional(propagation = REQUIRES_NEW)` so the revocation commits even though the refresh request fails) and returns `401 INVALID_REFRESH_TOKEN`. |
| Revocation | Logout (current token), password reset (all tokens for the user), user deactivation (implemented in user administration), reuse detection (all tokens). |
| Missing token | `401 INVALID_REFRESH_TOKEN` — no distinction is revealed about why a token was rejected. |
| Expired token | `401 REFRESH_TOKEN_EXPIRED`. |

### 2.3 Web vs mobile contracts

Selected by request header `X-Client-Platform: web | mobile` (default `web`).

**Web** — the login/refresh response sets three cookies and omits the raw tokens from the JSON body (it does include `csrfToken` so JavaScript can bootstrap the header):

| Cookie | Value | HttpOnly | SameSite | Path | Max-Age | Secure |
|---|---|---|---|---|---|---|
| `lb_access` | JWT access token | ✔ | `Lax` | `/` | access TTL (15 min) | `COOKIE_SECURE` |
| `lb_refresh` | opaque refresh token | ✔ | `Strict` | `/api/v1/auth` | refresh TTL (7 days) | `COOKIE_SECURE` |
| `lb_csrf` | random CSRF token | ✘ (readable by the SPA) | `Lax` | `/` | refresh TTL (7 days) | `COOKIE_SECURE` |

The refresh cookie is scoped to `/api/v1/auth` so it is only sent to `/auth/refresh` and `/auth/logout`. Note that `SameSite=Strict` on `lb_refresh` means cross-site top-level navigations back into the app do not carry the refresh cookie; the SPA recovers by requiring login only if the access token has also expired. `COOKIE_SECURE=false` is intended **only** for plain `http://localhost` development; production must set `COOKIE_SECURE=true` behind HTTPS.

**Mobile** — no cookies are written. The response body contains `accessToken` and `refreshToken` plus `tokenType: "Bearer"`; the client sends `Authorization: Bearer <accessToken>` and passes `{ "refreshToken": "..." }` with `X-Client-Platform: mobile` to `/auth/refresh` and `/auth/logout`. Bearer requests are not CSRF-checked because browsers do not attach the header automatically.

### 2.4 CSRF protection (double-submit cookie)

Implemented by `CsrfFilter` (Spring Security's built-in CSRF is disabled because the API serves both cookie and bearer clients):

1. Applies only when the request was authenticated via the `lb_access` **cookie** (the filter records `lendbridge.authSource=cookie|bearer` on the request).
2. Applies only to unsafe methods (`POST`, `PUT`, `PATCH`, `DELETE`); `GET`, `HEAD`, `OPTIONS`, `TRACE` are exempt.
3. Requires the `lb_csrf` cookie and the `X-CSRF-Token` header to both be present and byte-equal (`MessageDigest.isEqual`).
4. Failure → `403 CSRF_TOKEN_INVALID` rendered through `ApiErrorWriter` with the standard envelope and request id.
5. Anonymous requests (login, accept-invitation, forgot/reset password, refresh) and Bearer-authenticated requests are exempt.

The SPA (`frontend/src/lib/api.ts`) reads `lb_csrf` from `document.cookie` and attaches `X-CSRF-Token` to every unsafe request via an Axios request interceptor.

### 2.5 Password policy and storage

`PasswordPolicy.validate(password)` is enforced wherever a password is set (invitation acceptance, password reset, and bootstrap admin creation in `DataInitializer`):

- Length 10–100 characters.
- At least one uppercase letter, one lowercase letter, one digit and one special character (non-alphanumeric).
- No whitespace characters.
- Violations are returned as `400 VALIDATION_ERROR` with a `fieldErrors` entry for `password` containing every unmet rule.

Passwords are hashed with `BCryptPasswordEncoder(12)`. Login compares against a pre-computed dummy BCrypt hash when the email is unknown so the response time does not reveal account existence, and returns the same `401 INVALID_CREDENTIALS` ("Invalid email or password.") for unknown email, wrong password. Inactive accounts with correct credentials receive `403 ACCOUNT_INACTIVE`.

### 2.6 Invitations and password reset tokens

- Both use 32-byte `SecureRandom` tokens, stored only as SHA-256 hashes (`invitations.token_hash`, `password_reset_tokens.token_hash`).
- Invitations expire after 72 hours (`INVITATION_EXPIRY_HOURS`); reset tokens after 30 minutes (`PASSWORD_RESET_EXPIRY_MINUTES`). Reset tokens are single-use (`used_at`).
- Unknown tokens → `404 INVITATION_NOT_FOUND` (invitations) / `400 INVALID_RESET_TOKEN`; expired, revoked or used invitations → `410 INVITATION_NOT_VALID`; expired reset tokens → `400 RESET_TOKEN_EXPIRED`.
- `POST /api/v1/auth/forgot-password` always returns `202` with a neutral message, regardless of whether the email belongs to an active account, so the endpoint cannot be used to enumerate users. When a password reset completes, all refresh tokens for the user are revoked.
- The invitation preview endpoint returns the invitee name, **masked** email, role, expiry and status — never the raw token, inviter email or internal ids.
- Invitation creation returns `inviteUrl` in the API response **only while email delivery is disabled** (`MAIL_ENABLED=false`, development/test). In production with SMTP enabled the link is delivered only by email.

### 2.7 Bootstrap administrator

`DataInitializer` runs at startup. If **no administrator account exists yet** and `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` are both non-blank, it validates the password against `PasswordPolicy` and creates an `ACTIVE` `ADMIN` account in role `1` (`DataInitializer` fails startup if the configured password violates the policy). Once any administrator exists it does nothing, so changing the environment variables later never overwrites or resets the account. If no administrator exists and the variables are blank it logs a warning and continues without an admin; if the email already belongs to a non-admin user it logs a warning and skips creation. **Production:** set a unique, strong `BOOTSTRAP_ADMIN_PASSWORD` for the first start (or create the admin and then remove the variables), and change the password through the app/API after first login.

---

## 3. Authorization

### 3.1 Role-based access control

Exactly three roles exist (`roles` table, seeded in `V3`): `ADMIN`, `FUNDS_PROVIDER`, `FUNDS_RECIPIENT`. Spring Security maps them to authorities `ROLE_ADMIN`, `ROLE_FUNDS_PROVIDER`, `ROLE_FUNDS_RECIPIENT`.

| Path | Required role |
|---|---|
| `/api/v1/admin/**` | `ADMIN` |
| `/api/v1/provider/**` | `FUNDS_PROVIDER` |
| `/api/v1/recipient/**` | `FUNDS_RECIPIENT` |
| `/api/v1/kyc/**` | any authenticated user; the service rejects `ADMIN` with `403 KYC_NOT_APPLICABLE` and scopes every operation to the caller |
| `/api/v1/users/me`, `/api/v1/notifications/**` | any authenticated user, scoped to caller |
| `/api/v1/auth/*` (public endpoints), `/api/v1/settings/public`, `/actuator/health/**`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui/**` | public |
| Everything else | authenticated |

- Unauthenticated → `401 UNAUTHENTICATED`; wrong role → `403 FORBIDDEN` (both via `ApiErrorWriter`, with the standard JSON envelope).
- `/api/v1/admin/**`, `/api/v1/provider/**` and `/api/v1/recipient/**` are disjoint: a provider cannot call recipient endpoints and vice versa. This is verified by integration tests and the live smoke run.

### 3.2 Ownership / object-level checks

Role checks alone never expose another account's data:

- Portal endpoints (`/provider/**`, `/recipient/**`) derive the account id exclusively from the authenticated principal (`SecurityUtils.currentUser()`), not from request parameters. Record/schedule/payment lookups add `AND provider_user_id = :me` (or `recipient_user_id = :me`). Records that do not belong to the caller — or do not exist — return `404` so existence is not disclosed.
- `/api/v1/kyc/me` operates only on the caller's own KYC case. `GET /api/v1/kyc/documents/{documentId}` allows the owning user or an `ADMIN`; everyone else receives `404 KYC_DOCUMENT_NOT_FOUND`.
- `/api/v1/notifications/{id}/read` updates only notifications whose `user_id` is the caller (`404` otherwise).
- Admin endpoints operate on all accounts by design; there is no provider/recipient cross-visibility outside admin surfaces.

### 3.3 Deactivated accounts

- Login is refused (`403 ACCOUNT_INACTIVE`).
- The JWT filter rejects existing access tokens on the next request because it reloads the user and checks `status == ACTIVE`.
- Deactivation revokes the user's refresh tokens, so silent refresh fails.
- Posting a `funds_received` / `funds_disbursed` draft requires the counterparty to still be an active provider/recipient (`422 PROVIDER_INACTIVE` / `RECIPIENT_INACTIVE`). Draft creation already validates the counterparty role and status.
- `PATCH /api/v1/admin/users/{id}/deactivate` on the caller's own account returns `422 CANNOT_MODIFY_SELF` so an administrator cannot lock themselves out.

---

## 4. Input validation and abuse resistance

| Area | Control |
|---|---|
| Request DTOs | Jakarta Bean Validation (`@NotBlank`, `@Size`, `@Email`, `@Pattern`, `@DecimalMin`/`@DecimalMax`, `@Digits`, `@Min`, `@Max`, `@Past`, `@NotNull`) on every request body and multipart field; violations → `400 VALIDATION_ERROR` with field-level messages. |
| Financial inputs | Money `0.01–999999999999.99` with ≤ 2 decimals; annual rate `0–100` with ≤ 4 decimals; tenure `1–600`; dates not in the future for `dateReceived`, `disbursementDate`, `paymentDate`; payment amount must be ≤ outstanding (checked under lock). |
| Type coercion | Invalid enum values, malformed dates, malformed JSON and type mismatches are converted to `400 VALIDATION_ERROR` / `INVALID_PARAMETER` by `GlobalExceptionHandler` — framework exception text is not echoed. |
| Pagination & sorting | `page ≥ 0`; `size` 1–100 (default 20); `sort` restricted to an allow-list per endpoint with direction `asc|desc` only. Unknown fields, bad sizes or directions → `400 VALIDATION_ERROR`. No user-controlled column names ever reach SQL. |
| SQL injection | All persistence goes through Spring Data JPA derived queries, JPQL with named parameters, Criteria/Specifications, or native queries with bound parameters. Search parameters (`q`) are bound, never concatenated. |
| Date range filters | Reversed ranges (`from > to`) return `400 VALIDATION_ERROR` with a `from` field error instead of silently returning empty results. |
| Oversized payloads | Multipart limits: 5 MB per file, 30 MB per request. JSON request bodies are bounded by the servlet container defaults. Free-text columns are bounded by `@Size` matching `VARCHAR` limits so overlong input fails validation instead of at the database. |
| Mass assignment | Controllers accept dedicated request records; entities are never bound directly from JSON (`id`, `status`, `role`, `createdBy`, etc. cannot be injected). |
| Credential endpoint rate limiting | `RateLimitFilter` + `AuthRateLimiter` implement a per-IP + path sliding 60-second window for `POST /api/v1/auth/login`, `/forgot-password`, `/reset-password` and `/accept-invitation`, and `GET /api/v1/auth/invitation`. Limit = `AUTH_RATE_LIMIT_PER_MINUTE` (default 20; `≤ 0` disables). Rejection → `429 RATE_LIMIT_EXCEEDED` with `Retry-After: 60`. The client IP is derived from the socket by default; forwarding headers (`X-Forwarded-For`) are honoured only when `TRUST_PROXY_HEADERS=true` (set this only behind a trusted reverse proxy). Stale window entries are evicted by a scheduled task. |
| Unknown routes / methods | Require authentication like any other unmapped path, or return `405 METHOD_NOT_ALLOWED` / `404` through the error envelope; the audit log API is strictly read-only (write methods → `405`). |
| Identifier enumeration | The system uses sequential numeric ids internally, but every portal lookup is ownership-scoped (404). Reference numbers (`FR-`, `PP-`, …) are display-only and carry no authority. |

### 4.1 File upload security (KYC)

`KycService` + `LocalDocumentStorageService`:

- Allowed content: PDF, PNG, JPEG only, based on the part's declared content type.
- **Magic-byte validation** of the file content against the declared type: `%PDF-` for PDF, `89 50 4E 47 0D 0A 1A 0A` for PNG, `FF D8 FF` for JPEG. A file that does not match is rejected with `400 VALIDATION_ERROR` on `documents`.
- Size: **max 5 MB per file**; count: at least one file on first submission, **at most 5 documents in total per KYC case** (existing + newly uploaded on resubmission).
- File names: the original name is sanitised (path components stripped, control characters removed, length capped) and stored only as display metadata. The stored name is a random `UUID` + safe extension derived from the validated type — user input never influences the stored path.
- Storage location: `${STORAGE_LOCAL_PATH}/kyc` (Docker volume `backend_storage:/app/storage`, outside any static web root; the API never serves it as static content). `resolveSafely` normalises the resolved path and rejects any `..`, `/` or `\` in the stored name and any path that escapes the storage root.
- Download: `GET /api/v1/kyc/documents/{documentId}` requires authentication, checks ownership or `ADMIN` role, serves the bytes with `Content-Type` from the stored metadata and `Content-Disposition: attachment; filename="<sanitised original name>"`, and writes audit action `KYC_DOCUMENT_ACCESSED` (actor, document id, KYC id, owning user id). Responses should not be cached by intermediaries (authorization is per request).
- KYC identity numbers are masked (`••••1234`-style) in admin KYC reports; admins see the full value only in the KYC detail view needed for review. KYC is **not** required to post financial records (documented business rule), it is a compliance workflow.

---

## 5. Transport, headers, CORS

### 5.1 Security headers (Spring Security)

| Header | Value |
|---|---|
| `X-Frame-Options` | `DENY` |
| `X-Content-Type-Options` | `nosniff` |
| `Referrer-Policy` | `SAME_ORIGIN` |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` (sent on HTTPS requests; harmless on HTTP) |
| `Cache-Control` | Spring Security's default no-cache headers on authenticated API responses; exports add `Cache-Control: no-store` explicitly. |

`server.error.include-stacktrace`, `include-message`, `include-binding-errors` = `never`, and the whitelabel error page is disabled. `RequestIdFilter` puts a request id in MDC, the response header `X-Request-Id`, error envelopes and audit entries.

### 5.2 CORS

`SecurityConfig.corsConfigurationSource`:

- Allowed origins: exactly the comma-separated list in `CORS_ALLOWED_ORIGINS` (default `http://localhost:5173`). Credentials are allowed, so wildcard origins are **not** supported by design.
- Allowed methods: `GET, POST, PUT, PATCH, DELETE, OPTIONS`.
- Allowed headers: `Authorization, Content-Type, X-CSRF-Token, X-Request-Id, X-Client-Platform, Accept, Accept-Language`.
- Exposed headers: `X-Request-Id, Content-Disposition` (the SPA reads the filename for downloads).
- `allowCredentials: true`, preflight cache 3600 s.

### 5.3 TLS

The application itself serves plain HTTP on port 8080; TLS is expected to be terminated by a reverse proxy / load balancer. `server.forward-headers-strategy: framework` lets the app honour standard forwarding headers for generated URLs. For any non-local deployment: terminate TLS 1.2+, set `COOKIE_SECURE=true`, restrict `CORS_ALLOWED_ORIGINS` to the real SPA origin, and set `APP_BASE_URL` to the public HTTPS origin. If running behind a proxy also review `TRUST_PROXY_HEADERS` (enabling it makes rate limiting trust `X-Forwarded-For`, so only enable it when the proxy strips client-supplied values).

---

## 6. Data protection and privacy

| Data | Protection |
|---|---|
| Passwords | BCrypt(12) hash only; never logged or returned by any API. |
| Refresh / reset / invitation tokens | SHA-256 hash only in the database; raw values only in the response/email that delivers them. |
| Password reset logs | `EmailServiceImpl` logs suppressed emails (including reset URL) only when `MAIL_ENABLED=false`; ensure `MAIL_ENABLED=true` in production and restrict log access. |
| KYC documents | Private volume, random stored names, no static serving, audited downloads. |
| KYC details | Visible to the owning user and admins; masked in admin reports. |
| Audit metadata | Structured JSON is truncated to the column limit (4000 chars) before insert. |
| Logs | Log pattern includes request id, thread and logger — never request bodies, passwords or tokens. Hibernate SQL logging is `WARN`. Spring Security is `WARN` except where raised for diagnostics. |
| Error responses | Uniform message set; no stack traces, SQL fragments, class names or internal paths. |
| Secrets in source | None. `.env` is git-ignored; only `.env.example` with placeholders is committed. Docker Compose fails fast if `MYSQL_ROOT_PASSWORD`, `MYSQL_PASSWORD` or `JWT_SECRET` are missing. |
| Actuator | Only `health` and `info` are exposed; `show-details: never`; mail health disabled so optional SMTP never marks the service down; no `/env`, `/beans`, `/heapdump` or `/metrics` exposure. |
| Swagger / OpenAPI | Publicly reachable in this build for reviewer convenience (schemas only, no secrets). Restrict `/v3/api-docs/**` and `/swagger-ui/**` at the proxy or via configuration in a hardened production deployment. |

### 6.1 Ledger isolation as a security property

Provider-ledger and recipient-ledger tables have no foreign keys between them, and the portal controllers are hard-wired to `ledger = PROVIDER` or `ledger = RECIPIENT` derived from the caller's role and account id. A provider token can therefore never read, submit, pay or export anything in the recipient ledger, and the two ledgers are never netted in dashboards or reports. See [DATABASE_DESIGN.md](DATABASE_DESIGN.md) and [BUSINESS_RULES.md](BUSINESS_RULES.md).

---

## 7. Audit logging

`AuditService` appends an `audit_logs` row inside the same transaction as the action it records. Captured fields: `actor_user_id`, actor email snapshot, `action`, `entity_type`, `entity_id`, `summary`, JSON `metadata`, client IP and `request_id`.

Actions recorded: `INVITATION_CREATED`, `INVITATION_REVOKED`, `INVITATION_ACCEPTED`, `USER_ACTIVATED`, `USER_DEACTIVATED`, `USER_PROFILE_UPDATED`, `PASSWORD_RESET_REQUESTED`, `PASSWORD_RESET_COMPLETED`, `KYC_SUBMITTED`, `KYC_APPROVED`, `KYC_REJECTED`, `KYC_DOCUMENT_ACCESSED`, `FUNDS_RECEIVED_CREATED`, `FUNDS_RECEIVED_POSTED`, `FUNDS_RECEIVED_CANCELLED`, `FUNDS_DISBURSED_CREATED`, `FUNDS_DISBURSED_POSTED`, `FUNDS_DISBURSED_CANCELLED`, `PROVIDER_PAYMENT_RECORDED`, `RECIPIENT_PAYMENT_RECORDED`, `PAYMENT_REVERSED`, `SETTINGS_UPDATED`.

The admin audit API is read-only (writes return `405`). Reversal entries carry the reason in `metadata`; settings updates carry before/after values. There is no update or delete path for audit rows in the application.

---

## 8. Automated security test coverage

Executed in the `test` profile (see [TESTING.md](TESTING.md)):

| Area | Where it is exercised |
|---|---|
| Unauthenticated access → 401 envelope, role separation (provider/recipient blocked from admin and each other's portals: 403) | `AuthAndSecurityIntegrationTest`, `FundsLedgerIntegrationTest`, `DashboardReportsStatementsIntegrationTest`; live smoke |
| Web login cookie flags (`HttpOnly`, `SameSite`, `Path`), cookie-based auth, missing/invalid CSRF → `403 CSRF_TOKEN_INVALID`, valid CSRF accepted | `AuthAndSecurityIntegrationTest`; live smoke |
| Mobile login: tokens in body, no `Set-Cookie`, Bearer access, Bearer write without CSRF, refresh via body | `AuthAndSecurityIntegrationTest`; live smoke |
| Refresh rotation, reuse detection revoking the family, refresh after logout failure | `AuthAndSecurityIntegrationTest`; live smoke |
| Password policy, weak password rejection on accept-invitation/reset | `PasswordPolicyTest` (6 tests), `AuthAndSecurityIntegrationTest` |
| Password reset flow (request always 202, token single-use, sessions revoked) | `AuthAndSecurityIntegrationTest` |
| Invitation lifecycle: create, duplicate pending 409, preview masking, accept, reuse/revoked/expired 410 | `AuthAndSecurityIntegrationTest`; live smoke |
| Deactivation blocks login/refresh/access; self-deactivation rejected | `AuthAndSecurityIntegrationTest` (user admin section) |
| KYC: role restriction (`KYC_NOT_APPLICABLE`), file type/signature/size/count validation, path-traversal-safe storage, owner/admin-only download, masked report value | `KycIntegrationTest` (3 tests); live smoke |
| Ownership isolation: provider cannot fetch another provider's record/payment (404), recipient cannot access provider endpoints | `FundsLedgerIntegrationTest`, `PaymentsIntegrationTest`, `DashboardReportsStatementsIntegrationTest` |
| Overpayment rejected under lock, reversal restores balances, double reversal rejected, audit metadata contains reason | `PaymentsIntegrationTest`, `FundsLedgerIntegrationTest`; live smoke |
| Audit read-only (405 for writes) | `NotificationsAuditSettingsJobsIntegrationTest` |
| Export headers (`Content-Disposition: attachment`, `Cache-Control: no-store`), CSV formula/quote escaping | `ReportExporterTest` (10 tests), `DashboardReportsStatementsIntegrationTest` |

**Not covered by automated tests (execute manually / in a later phase):** browser-level CSP or XSS testing of the SPA, live SMTP delivery with real credentials, penetration testing, load testing of the rate limiter under concurrency, and TLS/proxy configuration outside Docker.

---

## 9. Known limitations and production checklist

### Limitations (by design for this scope)

1. **In-memory rate limiter** — state is per backend instance; horizontally scaled deployments need a shared store (Redis) or gateway-level limiting.
2. **No refresh-token denylist for access tokens** — an access token remains cryptographically valid until its short expiry; the filter mitigates this by reloading the user's status on every request (so deactivation is immediate), but a password reset does not invalidate a still-valid 15-minute access token. Keep `ACCESS_TOKEN_MINUTES` small.
3. **Local file storage for KYC** — single-node volume. The `DocumentStorageService` abstraction allows swapping to encrypted object storage with server-side encryption and lifecycle policies.
4. **Public Swagger UI / OpenAPI** — intentional for evaluation; restrict in production.
5. **No multi-factor authentication** — not part of the specified scope.
6. **No content-security-policy header** — the API is JSON-only; the SPA is served by Vite (dev) or `nginx.conf` (prod image) in this project and should receive a CSP at the edge when deployed.
7. **Sequential numeric ids** — mitigated by ownership-scoped 404s; not considered secret.

### Production deployment checklist

- [ ] Generate fresh `JWT_SECRET` (≥ 32 bytes, e.g. `openssl rand -base64 48`) and strong MySQL root/app passwords; never reuse `.env.example` placeholders.
- [ ] Set a strong, unique `BOOTSTRAP_ADMIN_PASSWORD`; sign in and change it (or remove the variable after first boot — the initializer is a no-op once the user exists). For a truly hardened setup, pre-create the admin and unset the bootstrap variables.
- [ ] `SPRING_PROFILES_ACTIVE=prod` (or `dev` without SQL logging), `LOG_LEVEL_ROOT=INFO`, `COOKIE_SECURE=true`, `MAIL_ENABLED=true` with real SMTP and `MAIL_SMTP_AUTH`/`MAIL_STARTTLS` as required by the relay.
- [ ] Set `APP_BASE_URL` and `CORS_ALLOWED_ORIGINS` to the public HTTPS origins only; enable `TRUST_PROXY_HEADERS=true` only behind a trusted proxy that overwrites forwarding headers.
- [ ] Serve the SPA over HTTPS (the `prod` target of `frontend/Dockerfile` builds static assets served by nginx); put the API behind TLS termination.
- [ ] Restrict Swagger/OpenAPI and `/actuator/**` at the proxy if not needed publicly.
- [ ] Replace `LocalDocumentStorageService` with encrypted object storage or ensure the storage volume is encrypted and backed up; keep KYC files out of web-served directories.
- [ ] Review `AUTH_RATE_LIMIT_PER_MINUTE` and the proxy-level rate limits; if running multiple backend replicas, move rate limiting to Redis/gateway.
- [ ] Back up MySQL (`mysql_data`) and the KYC storage volume; define audit-log retention/archival.
- [ ] Confirm `SCHEDULING_ENABLED=true` on exactly one instance (or accept idempotent dedupe-keyed reminders).
