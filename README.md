# LendBridge

**LendBridge** is an API-first financial records and account management system for two independent books of business: **funds received** from Funds Providers (provider ledger) and **funds disbursed** to Funds Recipients (recipient ledger). It provides invitation-only onboarding with manual KYC review, reducing-balance repayment schedules, oldest-first payment allocation with immutable reversal-based corrections, account dashboards and statements, twelve administrative reports in JSON/CSV/PDF, an audit trail, in-app/email notifications, and a React + TypeScript web client.

The Spring Boot REST API is the single source of financial truth. The React SPA is a pure client — every financial calculation, status derivation, allocation and permission check happens on the server.

> **Ledger rule:** provider and recipient ledgers are completely independent. Providers are never linked to recipients; balances are never netted; admin views show both ledgers side by side with separate totals.

---

## Contents

- [Feature overview](#feature-overview)
- [Technology stack](#technology-stack)
- [Repository layout](#repository-layout)
- [Quick start with Docker](#quick-start-with-docker)
- [Using the application](#using-the-application)
- [Running the tests](#running-the-tests)
- [API and documentation](#api-and-documentation)
- [Configuration](#configuration)
- [Security highlights](#security-highlights)
- [Known limitations and notes](#known-limitations-and-notes)
- [Documentation index](#documentation-index)

---

## Feature overview

### Roles and access

| Role | Capabilities |
|---|---|
| **ADMIN** | Users directory and activation/deactivation; invitations; KYC review (approve/reject with reason); create/update/post/cancel funds-received and funds-disbursed drafts; record and reverse payments in both ledgers; cross-ledger schedule view; admin dashboard; 12 reports (JSON/CSV/PDF); audit log; system settings. |
| **FUNDS_PROVIDER** | Provider portal: dashboard, account, own posted funds-received records and schedule, payments returned, provider account statement (JSON/CSV/PDF), own KYC submission, notifications, profile. |
| **FUNDS_RECIPIENT** | Recipient portal: dashboard, account, own posted funds-disbursed records and schedule, payments collected, recipient account statement (JSON/CSV/PDF), own KYC submission, notifications, profile. |

- **Invitation-only registration** — there is no public sign-up. Admins invite providers and recipients; the invitee sets a password through a 72-hour single-use link. A bootstrap administrator is created once at first start from environment variables.
- **Strict role boundaries** — `/api/v1/admin/**`, `/api/v1/provider/**` and `/api/v1/recipient/**` are enforced by Spring Security; portal queries are additionally ownership-scoped (foreign resources return `404`).
- **KYC workflow** — multipart submission with details and up to 5 identity documents (PDF/PNG/JPEG, ≤ 5 MB each, magic-byte verified, stored privately), manual admin approval/rejection with reason, resubmission after rejection, audited private document downloads.

### Financial engine

- **Reducing-balance EMI** using `BigDecimal` (`DECIMAL128` intermediate, `HALF_UP` to 2 decimals):
  `EMI = P·r·(1+r)^n / ((1+r)^n − 1)`, `r = annualRate / 12 / 100`; zero-rate loans use straight-line `round(P / n, 2)`.
- **Final-installment adjustment** absorbs rounding so principal is amortised to exactly `0.00`; earlier installments equal the rounded EMI.
- **Month-end consistency** — if the first due date is the last day of its month, every installment falls on the last day of its month; otherwise the same day-of-month is clamped to shorter months.
- **Two separate schedules** — `provider_due_schedules` and `recipient_due_schedules` — generated only when a draft is **posted**; drafts have no schedule.
- **Installment statuses** — `UPCOMING`, `DUE`, `PARTIALLY_PAID`, `PAID`, `OVERDUE`, derived from scheduled/paid amounts and due date vs today (UTC), recalculated on every payment/reversal and by the daily job.
- **Record lifecycle** — `DRAFT → ACTIVE → COMPLETED`, `DRAFT → CANCELLED`; posted records are immutable; a reversal that leaves any installment unpaid reopens `COMPLETED → ACTIVE`.
- **Payments** — allocated oldest-first; partial, multi-installment and early payments allowed (no rebate); overpayment rejected with `422 PAYMENT_EXCEEDS_OUTSTANDING` under a pessimistic lock on the parent record; record becomes `COMPLETED` when all installments are fully paid.
- **Reversal, never edit/delete** — payments are immutable once posted; reversal requires a reason, keeps history, marks the payment `REVERSED` and its allocations reversed, and recomputes the affected installments from remaining active allocations.
- **Display references** derived from ids: `FR-000001` (funds received), `FD-000001` (funds disbursed), `PP-000001` (provider payment), `RP-000001` (recipient payment).

### Reporting, audit, notifications and settings

- **Admin dashboard** with independent provider/recipient ledger statistics, 12 monthly flow points, upcoming dues, overdue installments, recent payments and recent activity.
- **Portal dashboards and statements** scoped to the signed-in account and its ledger only (opening/closing outstanding, principal posted, payments in period, open installments, footer).
- **12 admin reports** — overview, collections, outstanding, overdue, funds-received, funds-disbursed, provider-payments, recipient-payments, due-schedules, users, kyc (masked identity numbers), audit (latest 5,000) — each available as JSON, CSV (RFC 4180 with formula-injection protection) or valid PDF (OpenPDF), returned as attachments with `Cache-Control: no-store`.
- **Audit trail** — append-only log covering invitations, users, password resets, KYC (including document access), financial record lifecycle, payments, reversals (reason in metadata) and settings changes with before/after values; read-only API.
- **Notifications** — in-app notifications with unread count, mark-read and mark-all-read; optional SMTP email delivery (`MAIL_ENABLED`), working without SMTP in development; deduplicated due-soon reminders.
- **Scheduled jobs** — daily invitation expiry and schedule status refresh (default 00:05 UTC) plus due-reminder notifications within the configurable `due_reminder_days` window (default 08:00 UTC).
- **Live settings** — organization name, currency code/symbol, due-soon window, due-reminder window, support email and statement footer, editable by admins and applied immediately.

---

## Technology stack

| Backend (`backend/`) | Frontend (`frontend/`) |
|---|---|
| Java 21, Spring Boot 3.5.16 | React 18.3, TypeScript 5.7 |
| Spring Security 6, JJWT 0.12.7 | Vite 6, React Router 6 |
| Spring Data JPA / Hibernate, MySQL 8.4 | Tailwind CSS 3.4 |
| Flyway (`V1`–`V3`), `ddl-auto: validate` | TanStack Query 5, Axios 1.7 |
| springdoc-openapi 2.8.17 (Swagger UI) | React Hook Form 7 + Zod 3 |
| OpenPDF 2.4.1 (PDF exports) | Recharts, Lucide React |
| Spring Mail (optional SMTP), Spring Scheduling | Vitest 3 + Testing Library (77 tests) |
| JUnit 5, Mockito, MockMvc (73 tests) | `tsc --noEmit`, `vite build` |

Runtime: Docker Compose with `mysql:8.4`, a multi-stage `backend/Dockerfile` (Maven build → Temurin 21 JRE Alpine, non-root) and a multi-stage `frontend/Dockerfile` (Node 22 Alpine dev/test/build → nginx prod).

---

## Repository layout

```
lendbridge/
├── backend/
│   ├── Dockerfile                  # deps → build → runtime; deps → test
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/lendbridge/
│       │   ├── audit/ auth/ common/ config/ dashboard/ exception/ finance/
│       │   ├── fundsdisbursed/ fundsreceived/ invitation/ job/ kyc/ notification/
│       │   ├── payment/ providerpayment/ providerschedule/ recipientpayment/
│       │   ├── recipientschedule/ report/ role/ schedule/ security/ settings/ user/
│       ├── main/resources/
│       │   ├── application.yml, application-dev.yml
│       │   └── db/migration/V1__core_security_and_users.sql,
│       │                     V2__financial_core.sql, V3__seed_reference_data.sql
│       └── test/java/com/lendbridge/  # 6 unit + 6 integration test classes
├── frontend/
│   ├── Dockerfile, nginx.conf, vite.config.ts, tailwind.config.js
│   └── src/
│       ├── auth/                   # AuthContext, ProtectedRoute, PublicOnlyRoute, RoleHomeRedirect
│       ├── components/             # ui, domain, charts, modals, layout, toast
│       ├── hooks/, lib/, types/    # api client, formatters, errors, download, constants
│       ├── pages/                  # auth, admin, portal, shared pages
│       └── **/*.test.ts(x)         # 13 Vitest files
├── docs/
│   ├── ARCHITECTURE.md             # system design, module map, data flows, decisions
│   ├── DATABASE_DESIGN.md          # ERD, every table, constraints, indexes, retention
│   ├── API_DOCUMENTATION.md        # full endpoint reference, envelopes, cURL examples
│   ├── SECURITY.md                 # threat model, controls, test coverage, production checklist
│   ├── BUSINESS_RULES.md           # calculation, schedule, status, payment, KYC, reporting rules
│   ├── TESTING.md                  # executed commands and actual results
│   ├── DOCKER_GUIDE.md             # running, testing, backups, env reference, troubleshooting
│   └── MANUAL_WALKTHROUGH.md       # guided hands-on walkthrough for admin, provider and recipient
├── scripts/
│   └── e2e-smoke.ps1               # live black-box smoke test (96 assertions, local override ports)
├── docker-compose.yml              # mysql, backend, frontend + profile "test"
├── .env.example                    # documented template, no secrets
├── .gitignore
└── README.md
```

---

## Quick start with Docker

### Prerequisites

- Docker Engine 24+ with Compose v2 (`docker compose`).
- Free host ports **3306**, **8080** and **5173** — or remap them in `.env` (see [docs/DOCKER_GUIDE.md §3](docs/DOCKER_GUIDE.md#3-services-ports-and-local-overrides)).
- No local JDK, Maven, Node or MySQL is needed.

### Start the stack

```bash
cd lendbridge

# 1) Create your local environment file
cp .env.example .env                 # PowerShell: Copy-Item .env.example .env

# 2) Edit .env — at minimum set strong values for:
#    MYSQL_ROOT_PASSWORD, MYSQL_PASSWORD, JWT_SECRET (>= 32 bytes)
#    e.g. JWT_SECRET from: openssl rand -base64 48

# 3) Build and start everything (MySQL, backend API, Vite frontend)
docker compose up -d --build
docker compose ps
```

Wait until the services report healthy (MySQL healthcheck → backend starts, Flyway migrates, bootstrap admin created → frontend dev server). Then open:

| What | Default URL |
|---|---|
| Web application | http://localhost:5173 |
| API base | http://localhost:8080/api/v1 |
| Swagger UI | http://localhost:8080/swagger-ui/index.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| Health check | http://localhost:8080/actuator/health |

**Bootstrap administrator** (from `.env.example`): `admin@lendbridge.local` / `ChangeMe@2026!`. It is created only on first start while no administrator exists. Change the password after signing in; never use these defaults outside local development.

> **Port overrides:** if 3306/8080/5173 are taken (as they were on the machine this project was built on), set `MYSQL_PORT`, `BACKEND_PORT`, `FRONTEND_PORT` and keep `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL` and `VITE_API_BASE_URL` consistent with them. The local overrides used during development were `3307` / `18080` / `15173`. See the [Docker Guide](docs/DOCKER_GUIDE.md#3-services-ports-and-local-overrides).

> **Data safety:** `docker compose down` stops and removes containers but keeps the named volumes (`mysql_data`, `backend_storage`). Never use `docker compose down -v` routinely — it deletes the database and all uploaded KYC documents.

---

## Using the application

### Typical walkthrough

> A full, tab-by-tab manual runbook with test data, expected EMI figures and checklist is in [docs/MANUAL_WALKTHROUGH.md](docs/MANUAL_WALKTHROUGH.md).

1. **Sign in as admin** at `/login` (`admin@lendbridge.local`).
2. **Invite accounts** at *Invitations* — choose role `FUNDS_PROVIDER` or `FUNDS_RECIPIENT`. While email is disabled (`MAIL_ENABLED=false`, the default in `.env.example`), the response includes a copyable invitation link; open it in a browser (or share it), review the invitation, set a password meeting the policy and accept.
3. **Provider/recipient signs in**, submits **KYC** (`/kyc`) with personal details and identity documents (PDF/PNG/JPEG). Admin reviews and approves/rejects under *KYC Review*.
4. **Admin creates funds received** (provider ledger) at *Funds Received* — draft, then **Post** to generate the repayment schedule. The provider is notified and can see the record, schedule and dashboard immediately.
5. **Admin records a provider payment** at *Provider Payments* (partial, multi-installment or full). Allocation goes to the oldest unpaid installment first; overpayment is rejected. Mistakes are corrected with **Reverse** (mandatory reason), which restores the affected installments and reopens a completed record if needed.
6. **Same flow for the recipient ledger** under *Funds Disbursed* and *Recipient Payments*.
7. **Explore dashboards, schedules, reports and statements**:
   - Admin: *Dashboard*, *Schedules* (both ledgers, filter by ledger/status/date), *Reports* (12 reports, JSON table view + CSV/PDF download), *Audit Log*.
   - Provider: `/provider` dashboard, `/provider/funds`, `/provider/schedule`, `/provider/payments`, `/provider/statement` (JSON view + CSV/PDF).
   - Recipient: `/recipient` dashboard, `/recipient/disbursements`, `/recipient/schedule`, `/recipient/payments`, `/recipient/statement`.
8. **Admin settings** at *Settings* update organization name, currency, due windows, support email and statement footer live.
9. **Notifications** (bell icon / `/notifications`) and **Profile** (`/profile`) are shared by all roles.

### Route map

| Role | Routes |
|---|---|
| Public | `/login`, `/forgot-password`, `/reset-password`, `/accept-invitation` |
| Any authenticated | `/`, `/profile`, `/notifications`, `/forbidden` |
| Admin | `/admin`, `/admin/users`, `/admin/invitations`, `/admin/kyc`, `/admin/funds-received`, `/admin/provider-payments`, `/admin/funds-disbursed`, `/admin/recipient-payments`, `/admin/schedules`, `/admin/reports`, `/admin/audit`, `/admin/settings` |
| Provider | `/provider`, `/provider/funds`, `/provider/funds/:id`, `/provider/schedule`, `/provider/payments`, `/provider/statement`, `/kyc` |
| Recipient | `/recipient`, `/recipient/disbursements`, `/recipient/disbursements/:id`, `/recipient/schedule`, `/recipient/payments`, `/recipient/statement`, `/kyc` |

### Web and mobile authentication

- **Web (default, `X-Client-Platform: web`):** login sets `lb_access` (HttpOnly JWT, 15 min), `lb_refresh` (HttpOnly, `SameSite=Strict`, path `/api/v1/auth`, 7 days) and `lb_csrf` (readable CSRF cookie). Unsafe cookie-authenticated requests must send `X-CSRF-Token: <lb_csrf>`. The SPA refreshes silently on `401` with single-flight rotation.
- **Mobile (`X-Client-Platform: mobile`):** no cookies; login/refresh return `accessToken` and `refreshToken` in the JSON body; send `Authorization: Bearer <accessToken>` and pass `refreshToken` in the body to `/auth/refresh` and `/auth/logout`. Bearer requests are exempt from CSRF.
- Refresh tokens are opaque, stored only as SHA-256 hashes, rotated on every use, and re-presenting a rotated token returns `401 INVALID_REFRESH_TOKEN` and revokes the whole token family.

---

## Running the tests

The `test` Compose profile provides disposable `mysql-test` (tmpfs data directory), `backend-test` (Maven test stage) and `frontend-test` (Vitest) services that never touch development data.

```bash
# Backend: Spring Boot integration tests against real MySQL 8.4 + unit tests
docker compose --profile test run --rm --build backend-test

# Frontend: Vitest + Testing Library
docker compose --profile test run --rm frontend-test
```

### Results actually executed for this delivery

| Suite | Result |
|---|---|
| Backend (`backend-test` in Docker, log `lb-backend-test-4.log`) | **73 tests, 0 failures, 0 errors, 0 skipped — BUILD SUCCESS** (47 unit + 26 integration) |
| Frontend (`frontend-test` in Docker and local `npx vitest run`, logs `lb-frontend-test-1.log` and `lb-frontend-test-2.log`) | **13 test files, 77 tests passed** |
| Frontend static checks | `npx tsc --noEmit` exit 0; `npm run build` succeeded (Vite 6.4.6, 2,163 modules, main JS 1,082.13 kB / gzip 302.24 kB; advisory chunk-size warning only) |
| Live end-to-end smoke against the running Compose stack (script `scripts/e2e-smoke.ps1`, log `e2e-smoke-6.log`) | **96/96 assertions passed** (auth, CSRF, invitations, KYC multipart upload + download, both ledgers, payments, overpayment rejection, reversal, dashboards, 12 reports, CSV/PDF exports, statements, audit, settings, refresh rotation/reuse, mobile bearer flow, Swagger) |
| Swagger / OpenAPI | `GET /v3/api-docs` 200 with expected paths; `/swagger-ui/index.html` 200 |

Not covered by automated runs (stated as gaps, not claimed): real-browser Playwright/E2E sessions, live SMTP delivery (`MAIL_ENABLED=false` in tests), load/performance testing, TLS/proxy hardening, and the `frontend` Docker `prod` nginx target. Details and reproduction commands are in [docs/TESTING.md](docs/TESTING.md).

---

## API and documentation

- **Interactive Swagger UI:** `/swagger-ui/index.html` (default `http://localhost:8080/swagger-ui/index.html`; this workspace's remapped port was `18080`).
- **OpenAPI 3 JSON:** `/v3/api-docs`.
- **Human-readable API reference:** [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) — conventions, error envelope `ApiError` (`timestamp, status, errorCode, message, fieldErrors, requestId, path`), pagination envelope `PageResponse<T>` (`content, page, size, totalElements, totalPages`), every endpoint grouped by controller, and cURL walkthrough.
- **Health:** `/actuator/health` (public; mail health deliberately ignored so optional SMTP never marks the API down).

Quick cURL example (web cookie flow):

```bash
BASE=http://localhost:8080/api/v1
curl -s -c cookies.txt -H "Content-Type: application/json" \
  -d '{"email":"admin@lendbridge.local","password":"ChangeMe@2026!"}' \
  $BASE/auth/login
CSRF=$(awk '$6=="lb_csrf" {print $7}' cookies.txt)
curl -s -b cookies.txt -H "X-CSRF-Token: $CSRF" -H "Content-Type: application/json" \
  -d '{"name":"Asha Provider","email":"asha@example.com","role":"FUNDS_PROVIDER"}' \
  $BASE/admin/invitations
```

---

## Configuration

Copy `.env.example` to `.env` and adjust. The most important variables:

| Variable | Purpose |
|---|---|
| `MYSQL_ROOT_PASSWORD`, `MYSQL_PASSWORD` | Required MySQL secrets (Compose refuses to start without them). |
| `JWT_SECRET` | Required HS256 signing key, **≥ 32 bytes** (`openssl rand -base64 48`); startup fails fast otherwise. |
| `MYSQL_PORT`, `BACKEND_PORT`, `FRONTEND_PORT` | Host port mappings (defaults 3306, 8080, 5173). |
| `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL`, `VITE_API_BASE_URL` | Must agree with the browser-facing frontend/backend URLs. |
| `COOKIE_SECURE` | `false` for local HTTP; `true` behind HTTPS. |
| `BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_PASSWORD`, `BOOTSTRAP_ADMIN_NAME` | One-time bootstrap admin while no administrator exists. |
| `ACCESS_TOKEN_MINUTES`, `REFRESH_TOKEN_DAYS`, `AUTH_RATE_LIMIT_PER_MINUTE` | Auth token lifetimes and credential endpoint rate limit. |
| `MAIL_ENABLED`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_*` | Optional SMTP delivery; disabled by default (invitation `inviteUrl` returned by API). |
| `SCHEDULING_ENABLED`, `STATUS_REFRESH_CRON`, `DUE_REMINDER_CRON` | Background jobs. |
| `STORAGE_LOCAL_PATH` | Private KYC storage (mapped to volume `backend_storage` in Compose). |
| `SPRING_PROFILES_ACTIVE`, `LOG_LEVEL_ROOT`, `LOG_LEVEL_APP` | Profile and logging. |

Full descriptions, defaults and troubleshooting are in [docs/DOCKER_GUIDE.md](docs/DOCKER_GUIDE.md). `.env` is git-ignored; `.env.example` contains placeholders only and no real secrets.

---

## Security highlights

- Invitation-only registration; no public sign-up; opaque single-use invitation and password-reset tokens stored hashed and expiring (72 h / 30 min).
- BCrypt(12) passwords with a 10–100 character policy (upper, lower, digit, special, no whitespace); uniform `INVALID_CREDENTIALS` responses and dummy-hash timing equalisation.
- Short-lived JWT access tokens; user status and role are re-checked from the database on every request so deactivation is immediate; refresh token rotation with reuse detection revoking the whole token family.
- Web: HttpOnly cookies + double-submit CSRF (`lb_csrf` cookie must equal `X-CSRF-Token`); refresh cookie `SameSite=Strict` scoped to `/api/v1/auth`. Mobile: Bearer tokens in JSON, exempt from CSRF.
- URL-prefix role rules + ownership-scoped portal queries (foreign resources → `404`); audit log API is read-only (`405` on writes).
- Credential endpoint rate limiting (default 20/min per IP + path, `429` with `Retry-After`).
- KYC uploads: type allow-list, magic-byte verification, 5 MB per file, max 5 documents, random UUID stored names, path-traversal guard, private volume, audited downloads.
- Security headers (`X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy: SAME_ORIGIN`, HSTS), strict CORS allow-list with credentials, generic error envelopes without stack traces, `Cache-Control: no-store` on exports, CSV formula-injection neutralisation.
- Least-privilege containers: backend runtime image runs as non-root `lendbridge`; Actuator exposes only `health` and `info` with `show-details: never`.

The full control-by-control description, automated coverage and production checklist are in [docs/SECURITY.md](docs/SECURITY.md).

---

## Known limitations and notes

- **In-memory rate limiter** — per backend instance; use a shared store or gateway limiter when scaling horizontally.
- **KYC document storage** — local volume via `LocalDocumentStorageService` (behind a storage abstraction); use encrypted object storage in production.
- **Swagger/OpenAPI is public** in this build for evaluation; restrict at the proxy in production.
- **Local file storage / SMTP** were the only options exercised; SMTP delivery was tested only in disabled mode.
- **No browser-driven E2E suite** (Playwright/Cypress) or load tests were run; see [docs/TESTING.md §7](docs/TESTING.md#7-not-covered--limitations).
- **KYC approval is a compliance workflow, not a posting prerequisite** — records can be posted for any active provider/recipient regardless of KYC status (as specified).
- **Business dates are UTC** — "today", status transitions, not-in-the-future checks and reminder windows use UTC.
- **Stale local test reports** — if you see an old `backend/target/surefire-reports` folder from earlier local Maven runs, ignore it; the authoritative backend run is the Docker `backend-test` service against `mysql-test`.
- **Harmless log warnings** — Flyway notes that MySQL 8.4 is newer than its tested range; Mockito's dynamic agent self-attach warning on JDK 21; Vite's >500 kB chunk advisory for the main JS bundle.

---

## Documentation index

| Document | Contents |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | System context, design principles, technology stack, repository layout, backend package map and request flow, ledger separation, financial engine, concurrency, reporting pipeline, notifications/jobs, frontend architecture and routes, end-to-end data flows, architectural decisions, extension points. |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | Conventions, ERD, migration history, every table (identity/security, provider ledger, recipient ledger), derived values and invariants, indexes, lifecycle/retention, Docker persistence. |
| [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) | Conventions, error and pagination envelopes, web vs mobile auth, role access matrix, complete endpoint reference by area (auth, profile/notifications, KYC, users/invitations, funds received/disbursed, payments/reversals, dashboards/portals, statements, schedules, reports, audit, settings), cURL walkthrough, OpenAPI/Swagger. |
| [docs/SECURITY.md](docs/SECURITY.md) | Security objectives, JWT/refresh/cookie/CSRF design, password and token policies, authorization and ownership checks, input/upload validation, rate limiting, headers/CORS/TLS, data protection, audit logging, automated security test coverage, limitations and production checklist. |
| [docs/BUSINESS_RULES.md](docs/BUSINESS_RULES.md) | Roles and onboarding, ledger independence, references, EMI formula and worked schedules, due-date rules, record lifecycle, installment status rules, payment allocation and reversal with worked example, KYC rules, notifications, scheduled jobs, settings, dashboards/reports/statements definitions, time/currency rules, rule-to-code-and-test map. |
| [docs/TESTING.md](docs/TESTING.md) | Strategy, how to run, per-class/per-file results of the executed runs, live smoke coverage (96 assertions), static checks/build, re-running instructions, gaps not covered. |
| [docs/DOCKER_GUIDE.md](docs/DOCKER_GUIDE.md) | Quick start, services and ports, local overrides, common operations, complete environment variable reference, test profile, volumes/backup/restore, Dockerfile stage reference, troubleshooting, production notes. |
| [docs/MANUAL_WALKTHROUGH.md](docs/MANUAL_WALKTHROUGH.md) | Guided manual walkthrough across all three roles: invitations, KYC review, both ledgers, EMI schedules, payments and reversals, portal tabs, statements, reports, audit, settings, notifications, admin KYC behaviour and logout confirmation. |
| [LendBridge-Project-Details.pdf](LendBridge-Project-Details.pdf) | Printable 22-page project dossier: executive summary, architecture, data model, financial rules, API/security, frontend, Docker runbook, executed test results, documentation index and handover checklist. |
