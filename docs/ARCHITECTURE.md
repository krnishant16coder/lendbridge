# LendBridge — Architecture

> **Document scope:** system context, backend and frontend architecture, ledger separation, financial engine, authentication model, reporting pipeline, scheduled jobs, and key design decisions. Companion documents: [DATABASE_DESIGN.md](DATABASE_DESIGN.md), [API_DOCUMENTATION.md](API_DOCUMENTATION.md), [SECURITY.md](SECURITY.md), [BUSINESS_RULES.md](BUSINESS_RULES.md), [TESTING.md](TESTING.md), [DOCKER_GUIDE.md](DOCKER_GUIDE.md).

---

## 1. Overview

LendBridge is an **API-first financial records and account management system** for two completely independent books of business:

| Ledger | Business meaning | Counterparty role | Core tables |
|---|---|---|---|
| **Provider ledger** | Funds **received** by the organization from Funds Providers, and scheduled repayments back to those providers | `FUNDS_PROVIDER` | `funds_received`, `provider_due_schedules`, `provider_payments`, `provider_payment_allocations` |
| **Recipient ledger** | Funds **disbursed** by the organization to Funds Recipients, and scheduled collections back from those recipients | `FUNDS_RECIPIENT` | `funds_disbursed`, `recipient_due_schedules`, `recipient_payments`, `recipient_payment_allocations` |

The two ledgers **never share foreign keys, services, controllers, portal endpoints or reports that net them against each other**. Providers are never linked to recipients; the system never computes a combined net position. Administration sees both ledgers side by side, clearly labelled, and each ledger is always totalled independently.

The backend is a **stateless REST API** under `/api/v1`. The React single-page application is a pure client: it renders data and collects input, but **all financial calculations, status derivations, allocation decisions, permission checks and formatting-sensitive business rules are executed on the server**.

### Design principles

1. **API-first, client-independent.** Everything the web client does is available through documented REST endpoints (OpenAPI 3 at `/v3/api-docs`, Swagger UI at `/swagger-ui/index.html`). Nothing in the backend depends on the React application.
2. **Server-side financial truth.** EMI schedules, installment statuses, payment allocations and balances are produced only by backend domain code using `BigDecimal` and are persisted. The frontend performs no financial arithmetic; it formats and displays.
3. **Strict ledger independence.** Separate tables, repositories, services, DTOs, controllers, portals, statements and report sections per ledger.
4. **Immutable posted records.** A `DRAFT` record can be edited or cancelled. Once posted (`ACTIVE`) its terms and schedule are frozen. Payments are never edited or deleted — mistakes are corrected with reversible reversal entries that keep the full history.
5. **Auditable by construction.** Every state-changing administrative, financial, security and settings action writes an append-only audit entry with actor, action, entity, summary and structured metadata.
6. **Defense in depth.** Short-lived JWT access tokens, rotating hashed refresh tokens with reuse detection, HttpOnly cookies + double-submit CSRF for browsers, Bearer tokens for mobile clients, role- and ownership-scoped authorization, rate limiting, strict validation, secure private document storage, and hardened HTTP headers.
7. **Reproducible environments.** One `docker-compose.yml` starts MySQL, the backend API and the Vite dev server; a `test` profile runs the backend and frontend suites against disposable containers.

---

## 2. System context

```mermaid
flowchart LR
    subgraph Clients
        WEB["React SPA<br/>React 18 · TypeScript · Vite<br/>localhost:5173 / 15173"]
        MOB["Future mobile client<br/>(Bearer + refresh token in body)"]
    end

    subgraph Edge["Docker Compose network: lendbridge"]
        FE["frontend<br/>Vite dev server :5173"]
        BE["backend<br/>Spring Boot 3.5 · Java 21 :8080"]
        DB[("mysql<br/>MySQL 8.4 :3306")]
        VOL[("backend_storage<br/>private KYC documents")]
    end

    SMTP["SMTP relay<br/>(optional, MAIL_ENABLED)"]

    WEB -->|"HTTP :5173"| FE
    FE -->|"REST /api/v1<br/>cookies + X-CSRF-Token"| BE
    MOB -->|"REST /api/v1<br/>Authorization: Bearer"| BE
    BE -->|"JDBC / HikariCP"| DB
    BE -->|"LocalDocumentStorageService"| VOL
    BE -.->|"SMTP (optional)"| SMTP
```

**Runtime topology (default Compose ports; see [DOCKER_GUIDE.md](DOCKER_GUIDE.md) for override guidance):**

| Service | Default host port | Container port | Notes |
|---|---|---|---|
| `frontend` | `5173` (`FRONTEND_PORT`) | `5173` | Vite dev server, hot reload via polling, bind-mounts `./frontend` |
| `backend` | `8080` (`BACKEND_PORT`) | `8080` | Multi-stage image, non-root runtime user, health via `/actuator/health` |
| `mysql` | `3306` (`MYSQL_PORT`) | `3306` | MySQL 8.4, UTC, `utf8mb4_0900_ai_ci`, named volume `mysql_data` |

> On the machine where this project was built, unrelated services already occupied `3306`, `8080` and `5173`, so the local (git-ignored) `.env` maps `3307`, `18080` and `15173` respectively, with `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL` and `VITE_API_BASE_URL` kept consistent with those ports. The repository itself ships default ports in `.env.example`.

---

## 3. Technology stack

### Backend (`backend/`)

| Concern | Technology |
|---|---|
| Language / runtime | Java 21 |
| Framework | Spring Boot 3.5.16 (`web`, `security`, `data-jpa`, `validation`, `mail`, `actuator`) |
| Persistence | Hibernate/JPA (`ddl-auto: validate`), Spring Data JPA + Specifications, HikariCP |
| Database migrations | Flyway (`flyway-core` + `flyway-mysql`) |
| Database | MySQL 8.4, InnoDB, `DECIMAL(19,2)` money columns, UTC `DATETIME(6)` |
| Auth | Spring Security 6, JJWT 0.12.7 (HS256 access tokens), opaque rotating refresh tokens (SHA-256 hash persisted) |
| API docs | springdoc-openapi 2.8.17 (`/v3/api-docs`, `/swagger-ui/index.html`) |
| PDF generation | OpenPDF 2.4.1 |
| CSV generation | Built-in RFC-4180-style escaping in `ReportExporter` |
| Email | `spring-boot-starter-mail` (configurable SMTP; optional in development) |
| Scheduling | Spring `@Scheduled` with `@EnableScheduling` behind `lendbridge.scheduling.enabled` |
| Testing | JUnit 5, Mockito, Spring Boot Test + MockMvc, AssertJ, real MySQL test container |
| Build | Maven 3.9 (wrapper/incremental Docker layers) |

### Frontend (`frontend/`)

| Concern | Technology |
|---|---|
| UI framework | React 18.3 + TypeScript 5.7 |
| Build tool | Vite 6 |
| Routing | React Router 6 |
| Styling | Tailwind CSS 3.4, `clsx`, `tailwind-merge` |
| Server state | TanStack Query 5 |
| HTTP | Axios 1.7 (interceptors for CSRF header and single-flight silent refresh) |
| Forms & validation | React Hook Form 7 + Zod 3 (client-side UX validation only) |
| Charts | Recharts 2 |
| Icons | Lucide React |
| Testing | Vitest 3, jsdom 26, Testing Library (React 16, jest-dom, user-event) |

---

## 4. Repository layout

```
lendbridge/
├── backend/
│   ├── Dockerfile                     # stages: deps → build → runtime; deps → test
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/lendbridge/  # feature-first packages (see §5.1)
│       ├── main/resources/
│       │   ├── application.yml        # base configuration (env-driven)
│       │   ├── application-dev.yml    # dev logging profile
│       │   └── db/migration/
│       │       ├── V1__core_security_and_users.sql
│       │       ├── V2__financial_core.sql
│       │       └── V3__seed_reference_data.sql
│       └── test/
│           ├── java/com/lendbridge/   # unit + integration tests
│           └── resources/application-test.yml
├── frontend/
│   ├── Dockerfile                     # stages: deps → dev, deps → test, build → nginx prod
│   ├── index.html · vite.config.ts · tailwind.config.js · tsconfig*.json
│   └── src/
│       ├── auth/                      # AuthContext, ProtectedRoute guards
│       ├── components/                # ui.tsx, domain.tsx, charts.tsx, layout/, modals
│       ├── hooks/ · lib/              # api client, formatters, errors, constants, download
│       ├── pages/                     # auth, admin, portal, shared account pages
│       ├── types/api.ts               # DTO type definitions
│       └── test/setup.ts
├── docs/                              # ARCHITECTURE, DATABASE_DESIGN, API_DOCUMENTATION,
│                                      # SECURITY, BUSINESS_RULES, TESTING, DOCKER_GUIDE
├── docker-compose.yml                 # services: mysql, backend, frontend; profile "test"
├── .env.example                       # documented, secret-free template
├── .gitignore
└── README.md
```

---

## 5. Backend architecture

The backend is a **modular monolith**: a single deployable Spring Boot application organised into feature packages with clear boundaries. Each feature owns its entities, repositories, DTOs, services and controllers. Cross-cutting services (`audit`, `notification`, `settings`, `security`, `common`) are injected where needed.

### 5.1 Package map

| Package | Responsibility |
|---|---|
| `config` | `AppProperties` (typed configuration), `SecurityConfig` (filter chain, CORS, headers, BCrypt), `OpenApiConfig`, `SchedulingConfig` (conditional `@EnableScheduling`), `DataInitializer` (one-time bootstrap administrator) |
| `common` | `ApiError`, `PageResponse<T>`, `Times` (UTC clock abstraction for business date/time), `Money`, `References` (`FR-`/`FD-`/`PP-`/`RP-` display references), `Tokens` (secure random generation + hashing), `RequestIdFilter`, `RequestContext`, `ClientInfoResolver` |
| `exception` | `ApiException` (factories for 400/401/403/404/409/410/422 + field errors + pageable validation), `GlobalExceptionHandler` |
| `security` | `JwtService`, `JwtAuthenticationFilter`, `CsrfFilter`, `CookieService`, `RateLimitFilter`, `AuthRateLimiter`, `ApiErrorWriter`, `SecurityUtils` |
| `auth` | Login, refresh rotation, logout, invitation acceptance, password reset; `RefreshTokenRevoker` (`REQUIRES_NEW` family revocation), `PasswordPolicy` |
| `role` | `RoleName` enum (`ADMIN`, `FUNDS_PROVIDER`, `FUNDS_RECIPIENT`) |
| `user` | `User`, profile endpoints (`/users/me`), admin user directory & activation (`/admin/users`) |
| `invitation` | Admin invitation lifecycle (create/list/revoke), anonymous preview, expiry |
| `kyc` | KYC submission (multipart), document validation and private storage (`LocalDocumentStorageService`), admin review (approve/reject with reason), review history |
| `fundsreceived` | Provider ledger records: CRUD for drafts, post, cancel, listing, response assembly |
| `providerschedule` | `ProviderDueSchedule` entity/repository (installments, paid/remaining/status) |
| `providerpayment` | Payments returned to providers: record with allocation, reverse, list/get |
| `fundsdisbursed` | Recipient ledger records (mirror of `fundsreceived` for the recipient ledger) |
| `recipientschedule` | `RecipientDueSchedule` entity/repository |
| `recipientpayment` | Payments collected from recipients: record with allocation, reverse, list/get |
| `finance` | Pure domain logic: `FinancialCalculator`, `ScheduleDates`, `AllocationEngine`, `SchedulePaymentStatus`, `CalculationMethod`, `GeneratedInstallment` |
| `payment` | Shared payment vocabulary: `PaymentMethod`, `PaymentStatus`, `PaymentType`, `PaymentReversalController` (unified `POST /admin/payments/{id}/reverse`) |
| `dashboard` | `DashboardService` + `LedgerQueryRepository` (cross-ledger read queries), admin dashboard, provider portal, recipient portal |
| `schedule` | `AdminScheduleController` + `ScheduleQueryRepository` (read-only cross-ledger installment listing) |
| `report` | `ReportingService` (12 admin reports), `StatementService` (provider/recipient statements), `ReportExporter` (CSV/PDF via OpenPDF), `ReportFormat`, controllers |
| `notification` | `Notification`, `NotificationService` (in-app insert with optional dedupe key, optional SMTP email), `NotificationController` |
| `audit` | `AuditService`, `AuditAction`, `AdminAuditController` (read-only) |
| `settings` | `SystemSetting`, `SettingsService` (7 typed keys), `SettingsController` (public + admin) |
| `job` | `ScheduledJobs` (invitation expiry, schedule status refresh, due reminders) |

### 5.2 Layering and request flow

```
HTTP request
  │
  ├─ RequestIdFilter        → assigns/propagates X-Request-Id into MDC + response header
  ├─ RateLimitFilter        → per-IP+path fixed-window limiter on credential endpoints
  ├─ Spring Security CORS   → origin allow-list, credentials, exposed headers
  ├─ JwtAuthenticationFilter→ extracts token (Bearer header, or lb_access cookie for web)
  ├─ CsrfFilter             → double-submit check for cookie-authenticated unsafe methods
  ├─ Authorization rules    → /api/v1/admin/** ADMIN, /api/v1/provider/** FUNDS_PROVIDER, ...
  │
  ▼
Controller (thin: HTTP mapping, @Valid, delegates to service)
  ▼
Service (@Transactional: domain rules, ownership checks, pessimistic locks, audit, notifications)
  ▼
Repository (Spring Data JPA / Specifications / JPQL / native queries for read models)
  ▼
MySQL 8.4
```

- **Controllers** never contain business rules; they validate request DTOs with Jakarta Bean Validation, resolve the current actor via `SecurityUtils.currentUser()`, and map to `ResponseEntity`.
- **Services** own transaction boundaries, locking (`findByIdForUpdate` — `SELECT … FOR UPDATE`), state transitions and side effects (audit log + notification in the same transaction).
- **Entities are never returned from controllers.** Dedicated response records are built by the service layer (`*Dtos.java`).
- **Read models** that span both ledgers (admin dashboard, schedule listing, reports) go through dedicated read repositories and always keep ledger columns/totals separate.
- **Clock:** all business timestamps/dates come from `Times.now()` / `Times.today()` in UTC, so behaviour is deterministic and testable.
- **Global exception handling:** `GlobalExceptionHandler` + `ApiErrorWriter` render every failure through the single `ApiError` envelope (`timestamp`, `status`, `errorCode`, `message`, optional `fieldErrors`, `requestId`, `path`). Stack traces are never exposed (`server.error.include-*: never`).

### 5.3 Independent ledger design

The two ledgers are **parallel, not shared**:

| Aspect | Provider ledger | Recipient ledger |
|---|---|---|
| Record entity/table | `FundsReceived` / `funds_received` | `FundsDisbursed` / `funds_disbursed` |
| Counterparty FK | `provider_user_id → users.id` | `recipient_user_id → users.id` |
| Schedule entity/table | `ProviderDueSchedule` / `provider_due_schedules` | `RecipientDueSchedule` / `recipient_due_schedules` |
| Payment entity/table | `ProviderPayment` / `provider_payments` | `RecipientPayment` / `recipient_payments` |
| Allocation table | `provider_payment_allocations` | `recipient_payment_allocations` |
| Services | `FundsReceivedService`, `ProviderPaymentService` | `FundsDisbursedService`, `RecipientPaymentService` |
| Admin endpoints | `/api/v1/admin/funds-received`, `/admin/provider-payments` | `/api/v1/admin/funds-disbursed`, `/api/v1/admin/recipient-payments` |
| Portal | `/api/v1/provider/**` | `/api/v1/recipient/**` |
| Statement | `/api/v1/provider/statements` | `/api/v1/recipient/statements` |
| Reference prefix | `FR-000001`, `PP-000001` | `FD-000001`, `RP-000001` |

**No foreign key exists between any provider-ledger table and any recipient-ledger table**, and no provider user id is ever stored on a recipient-ledger row (or vice versa). Code that needs both ledgers (admin dashboard, admin schedule list, reports) merges **rows tagged with a `ledger` discriminator** and presents per-ledger subtotals; it never adds a provider total to a recipient total or derives one from the other. This is asserted in tests (see [TESTING.md](TESTING.md)).

### 5.4 Financial engine (`com.lendbridge.finance`)

Pure, side-effect-free classes (no Spring dependencies) that are unit-tested in isolation:

| Class | Role |
|---|---|
| `FinancialCalculator` | Reducing-balance EMI schedule generation. `EMI = P·r·(1+r)^n / ((1+r)^n − 1)`, `r = annualRate% / 12 / 100`, intermediate `MathContext.DECIMAL128`, monetary results `HALF_UP` to 2 decimals. Installments `1..n−1`: interest = round(opening × r), principal = EMI − interest (capped at opening); final installment absorbs all rounding so closing principal is exactly `0.00`. Zero-rate loans use `round(P / n)` with zero interest. |
| `ScheduleDates` | Due-date rule: installment 1 = `firstDueDate`; installment `i` = same day-of-month `i−1` months later, clamped to month length; if `firstDueDate` is the last day of its month, **every** installment falls on the last day of its month (e.g. 31 Jan → 28/29 Feb → 31 Mar). |
| `AllocationEngine` | Allocates a payment amount across installments supplied in oldest-first order. Supports partial, multi-installment and early payments (no rebate). Throws `ExceedsOutstandingException` when the amount cannot be fully allocated. |
| `SchedulePaymentStatus` | Derives the installment status from `(scheduled, paid, dueDate, today)`: `PAID` if remaining ≤ 0; else `OVERDUE` if due date passed; else `PARTIALLY_PAID` if any amount paid; else `DUE` if due today; else `UPCOMING`. |

Detailed rules and worked examples live in [BUSINESS_RULES.md](BUSINESS_RULES.md).

### 5.5 Concurrency and consistency

- **Record mutations** (update, post, cancel, payment recording, reversal) load the record with a **pessimistic write lock** (`SELECT … FOR UPDATE`), so concurrent postings against the same record serialise and the outstanding balance cannot be over-allocated.
- Payments are posted in a **single transaction**: create payment → allocate oldest-first → update each touched installment (`paid_amount`, `remaining_amount`, `payment_status`) → mark the record `COMPLETED` when every installment reaches `PAID` → write audit log → create notification.
- Reversal is also a single locked transaction: mark payment `REVERSED` with actor/time/reason, mark its allocation rows `reversed`, recompute only the affected installments from the remaining active allocations, reopen a `COMPLETED` record to `ACTIVE`, write audit + notification.
- Optimistic locking (`@Version`) guards the aggregate roots additionally.
- All list endpoints use a stable `PageResponse<T>` envelope (`content`, `page`, `size`, `totalElements`, `totalPages`); page size, page number and sort fields are validated against allow-lists (unknown sort fields, oversized pages, unsupported enum values and inverted date ranges return `400 VALIDATION_ERROR`).

### 5.6 Reporting and statements pipeline

```
ReportingService ──► ReportDtos.ReportResponse { key, title, subtitle, generatedAt, period, currency,
                                                   summary[], columns[], rows[], footer }
      │
      ├── format=json ──► application/json (Cache-Control: no-store)
      └── format=csv|pdf ──► ReportExporter ──► ExportFile { fileName, contentType, bytes }
                                                (Content-Disposition: attachment, no-store)
```

- Twelve admin reports: `overview`, `collections`, `outstanding`, `overdue`, `funds-received`, `funds-disbursed`, `provider-payments`, `recipient-payments`, `due-schedules`, `users`, `kyc`, `audit`.
- Statements are account-scoped (`StatementService`): the authenticated provider only ever gets provider-ledger data, the recipient only recipient-ledger data; `ADMIN` cannot call them (403).
- Currency display uses the `organization.name`, `currency.code`, `currency.symbol`, `support.email` and `statement.footer` settings at request time, so changes in Admin → Settings take effect immediately on dashboards, statements, reports and PDF/CSV exports.
- Money in reports/statements is rendered by server-side formatters (`ReportDtos.formatMoney`, `StatementService.formatMoney`) as `symbol + " " + grouped amount with 2 decimals`.

### 5.7 Notifications and email

- `NotificationService.notify(...)` inserts an in-app notification row; optional `dedupeKey` is backed by a unique `(user_id, dedupe_key)` index so recurring jobs cannot spam duplicates.
- Notification types: `INVITATION_SENT`, `INVITATION_ACCEPTED`, `WELCOME`, `KYC_SUBMITTED`, `KYC_APPROVED`, `KYC_REJECTED`, `FINANCIAL_RECORD_ACTIVATED`, `UPCOMING_DUE`, `PAYMENT_RECORDED`, `PAYMENT_REVERSED`.
- When `MAIL_ENABLED=true`, `EmailService` sends the corresponding email over SMTP. When `MAIL_ENABLED=false` (development/test default) email is skipped with no failure; invitation creation returns the `inviteUrl` in the response body **only** while mail is disabled so the flow can be exercised without an SMTP server. `/actuator/health` deliberately ignores mail health (`management.health.mail.enabled: false`) so an unreachable relay never marks the API down.

### 5.8 Scheduled jobs (`ScheduledJobs`)

Enabled only when `lendbridge.scheduling.enabled=true` (`SchedulingConfig` uses `@ConditionalOnProperty`). In the `test` profile it is disabled and tests call the job methods directly.

| Method | Default cron (`SCHEDULING_ENABLED`, `STATUS_REFRESH_CRON`, `DUE_REMINDER_CRON`) | Behaviour |
|---|---|---|
| `dailyMaintenance()` | `0 5 0 * * *` (00:05 UTC) | Marks overdue `PENDING` invitations as `EXPIRED`; refreshes stored `payment_status` on every installment in both ledgers against today's UTC date. |
| `dueReminders()` | `0 0 8 * * *` (08:00 UTC) | For each ledger, finds unpaid installments due within `due_reminder_days` (default 7, configurable in settings) and creates one `UPCOMING_DUE` notification per user and installment using dedupe key `due:{LEDGER}:{scheduleId}:{installmentNumber}`. |

### 5.9 Configuration and bootstrap

- All configuration is environment-driven (`application.yml` maps `DB_*`, `JWT_SECRET`, `MAIL_*`, `LENDBRIDGE_*`-equivalent `lendbridge.*` properties). See [DOCKER_GUIDE.md](DOCKER_GUIDE.md#5-environment-variables).
- `DataInitializer` creates the bootstrap administrator from `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` / `BOOTSTRAP_ADMIN_NAME` **only if no user with that email exists**; the password is validated against `PasswordPolicy`. Seeded roles come from Flyway `V3`.
- Startup fails fast if `JWT_SECRET` is shorter than 32 bytes.

---

## 6. Frontend architecture

### 6.1 Layers

| Layer | Files | Responsibility |
|---|---|---|
| Entry / routing | `main.tsx`, `App.tsx` | `QueryClientProvider` → `BrowserRouter` → `AuthProvider` → route table |
| Auth state | `auth/AuthContext.tsx` | Restores session with `GET /users/me` on mount, exposes `login`, `logout`, `reloadUser`, listens for `SESSION_EXPIRED_EVENT` |
| Route guards | `auth/ProtectedRoute.tsx` | `ProtectedRoute` (loading state → login redirect with `state.from` → role check → `/forbidden`), `PublicOnlyRoute`, `RoleHomeRedirect` (`/` → role home) |
| API client | `lib/api.ts` | Axios instance with `withCredentials`, `X-Client-Platform: web`, attaches `X-CSRF-Token` from the `lb_csrf` cookie on unsafe methods, single-flight silent refresh on 401 then retries the original request once, emits `SESSION_EXPIRED_EVENT` when refresh fails |
| Helpers | `lib/format.ts`, `errors.ts`, `download.ts`, `constants.ts`, `cn.ts` | Display formatting (including Indian digit grouping for INR-family symbols), API error extraction, blob download with `Content-Disposition` filename parsing, role/status label maps, class merging |
| Shared UI | `components/ui.tsx`, `domain.tsx`, `charts.tsx`, `toast.tsx`, `DocumentPreview.tsx`, `RecordFormModal.tsx`, `layout/AppLayout.tsx` | Buttons, fields, badges, alerts, modals, tables, amortization table, schedule tables, due lists, payment allocation chips, charts, toasts, responsive sidebar/topbar shell |
| Pages | `pages/auth/*`, `pages/admin/*`, `pages/portal/*`, `pages/KycPage.tsx`, `NotificationsPage.tsx`, `ProfilePage.tsx`, `ForbiddenPage.tsx`, `NotFoundPage.tsx` | One component per route; data via TanStack Query hooks calling the backend |

### 6.2 Route map

| Role | Routes |
|---|---|
| Public | `/login`, `/forgot-password`, `/reset-password`, `/accept-invitation?token=…` |
| Any authenticated | `/forbidden`, `/notifications`, `/profile`, `/` (role redirect) |
| `ADMIN` | `/admin`, `/admin/users`, `/admin/invitations`, `/admin/kyc`, `/admin/funds-received`, `/admin/provider-payments`, `/admin/funds-disbursed`, `/admin/recipient-payments`, `/admin/schedules`, `/admin/reports`, `/admin/audit`, `/admin/settings` |
| `FUNDS_PROVIDER` | `/provider`, `/provider/funds`, `/provider/funds/:id`, `/provider/schedule`, `/provider/payments`, `/provider/statement`, `/kyc` |
| `FUNDS_RECIPIENT` | `/recipient`, `/recipient/disbursements`, `/recipient/disbursements/:id`, `/recipient/schedule`, `/recipient/payments`, `/recipient/statement`, `/kyc` |
| Fallback | `*` → `NotFoundPage` |

`AuthContext` redirects to `ROLE_HOME[role]` after login; a `state.from` deep link is honoured only if it belongs to the signed-in role's own portal prefix. The UI never offers public sign-up: accounts exist only through admin invitations.

### 6.3 Server state and consistency

- TanStack Query manages caching, retries and invalidation; mutations invalidate the relevant query keys (e.g. recording a payment invalidates record detail, schedule, payments, dashboard and portal queries).
- The API client keeps the UI logged in across access-token expiry via one shared refresh promise (concurrent 401s wait on the same refresh call). Auth endpoints (`/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/accept-invitation`, `/auth/forgot-password`, `/auth/reset-password`, `/auth/invitation`) never trigger refresh-and-retry.
- Downloads (CSV/PDF reports and statements) are requested as blobs with the session cookies and CSRF header, then saved using the filename from `Content-Disposition`.
- **No financial logic in React:** the portal pages render `scheduledAmount`, `remainingAmount`, `totalPaidAmount`, `paymentStatus`, allocation rows and amortization schedules exactly as returned by the API, and only apply locale formatting via `formatMoney`. Record creation forms collect principal, rate, tenure, first due date and calculation method; the server generates the schedule on posting.

### 6.4 Look and feel

Tailwind design system with slate/indigo palette, rounded cards, `tabular-nums` for money columns, status pills (UPCOMING/DUE/PARTIALLY_PAID/PAID/OVERDUE, DRAFT/ACTIVE/COMPLETED/CANCELLED, KYC states, POSTED/REVERSED), dedicated ledger pills (`Provider ledger` / `Recipient ledger`) that keep the two books visually distinct, responsive layout (collapsible mobile navigation), loading skeletons/spinners, empty states, inline field errors and toast feedback.

---

## 7. End-to-end data flows

### 7.1 Provider ledger: invitation → KYC → funds received → payment

```mermaid
sequenceDiagram
    actor Admin
    actor Provider
    participant API as Spring Boot API
    participant DB as MySQL
    participant Mail as SMTP (optional)

    Admin->>API: POST /api/v1/admin/invitations {name,email,role:FUNDS_PROVIDER}
    API->>DB: insert invitations (token hash, expiry 72h) + audit + notify admins
    API-->>Admin: 201 {inviteUrl} (only when MAIL_ENABLED=false)
    Provider->>API: GET /api/v1/auth/invitation?token=…
    API-->>Provider: 200 {name, masked email, role, expiresAt, status}
    Provider->>API: POST /api/v1/auth/accept-invitation {token, password}
    API->>DB: create user + role, mark invitation ACCEPTED, audit
    Provider->>API: POST /api/v1/auth/login (X-Client-Platform: web)
    API-->>Provider: 200 profile + Set-Cookie lb_access/lb_refresh/lb_csrf
    Provider->>API: POST /api/v1/kyc/me (multipart: details + documents)
    API->>DB: store KYC PENDING + document metadata; file → private storage
    Admin->>API: PATCH /api/v1/admin/kyc/{id}/approve
    API->>DB: KYC APPROVED, review history, audit, notify provider
    Admin->>API: POST /api/v1/admin/funds-received {providerUserId, amountProvided, annualRate, tenureMonths, firstDueDate, …}
    API->>DB: insert funds_received (DRAFT), audit
    Admin->>API: POST /api/v1/admin/funds-received/{id}/post
    API->>DB: status ACTIVE; generate provider_due_schedules; audit; notify provider
    Admin->>API: POST /api/v1/admin/provider-payments {fundsReceivedId, amount, paymentDate, method, …}
    API->>DB: lock record; allocate oldest-first; update installments; complete if settled; audit; notify provider
    Provider->>API: GET /api/v1/provider/dashboard | funds | schedule | payments | statements
```

The **recipient ledger** follows the identical lifecycle with `FUNDS_RECIPIENT`, `/admin/funds-disbursed`, `/admin/recipient-payments`, `/recipient/**` and `FD-`/`RP-` references.

### 7.2 Payment reversal

1. `POST /api/v1/admin/payments/{id}/reverse` with `{paymentType: PROVIDER|RECIPIENT, reason}` (or the per-ledger alias `/admin/provider-payments/{id}/reverse`, `/admin/recipient-payments/{id}/reverse`).
2. Service locks the parent record, verifies the payment belongs to it and is still `POSTED`.
3. Payment → `REVERSED` (`reversedBy`, `reversedAt`, `reversalReason`); its allocation rows → `reversed=true`.
4. Each affected installment is recomputed from the **other active** allocations (so reversing one payment never erases another payment's allocation on the same installment).
5. If the record was `COMPLETED` it reopens to `ACTIVE`.
6. Audit `PAYMENT_REVERSED` (reason in metadata) + in-app/email notification to the account holder. Nothing is deleted; a second reversal is rejected with `422 PAYMENT_ALREADY_REVERSED`.

---

## 8. Key architectural decisions

| # | Decision | Rationale / consequence |
|---|---|---|
| 1 | **Two physical ledger models instead of one polymorphic table** | Makes cross-ledger contamination impossible at the schema level (no shared FKs), keeps queries simple and lets each ledger evolve independently. Cost: some structural duplication, mitigated by shared pure engine classes and DTO conventions. |
| 2 | **Generate schedules at posting time, not at draft creation** | Drafts can be edited freely; the persisted schedule always reflects posted terms. Posting snapshots `schedule_version = 1`. |
| 3 | **Store `payment_status` on installments but derive it from rules** | Fast filtering/sorting in SQL for admin lists and jobs, while `SchedulePaymentStatus.derive` remains the single source of truth; writes and the daily job keep the stored value fresh. |
| 4 | **Pessimistic lock on the parent record for every money mutation** | Prevents double allocation / overpayment under concurrent payments; simpler to reason about than optimistic retries for multi-row allocation updates. |
| 5 | **Reversal instead of editing/deleting payments** | Preserves an immutable financial history; allocations are recomputed from remaining active payments. |
| 6 | **Opaque refresh tokens (hashed at rest) with rotation and reuse detection** | A stolen refresh token can be used at most once; replay revokes the user's token family via a `REQUIRES_NEW` revoker so the revocation survives the rolled-back request transaction. |
| 7 | **Custom double-submit CSRF filter rather than Spring Security's CSRF** | The API is shared by cookie-based browsers and token-based mobile clients; the filter enforces `lb_csrf` cookie == `X-CSRF-Token` header only for cookie-authenticated unsafe requests and leaves Bearer/anonymous/refresh traffic untouched. |
| 8 | **Plain `Long` foreign-key ids in entities instead of JPA associations** (except `User.role`) | Explicit loading, no lazy-loading surprises with `open-in-view: false`, predictable SQL for financial reads. |
| 9 | **Flyway migrations + `ddl-auto: validate`** | The schema is an explicit, reviewable artefact; Hibernate only verifies mappings at startup. |
| 10 | **Clock abstraction (`Times`) and UTC everywhere** | Due-date and overdue logic depend on "today"; centralising it keeps tests deterministic regardless of host timezone. |
| 11 | **Rate limiter in memory (`AuthRateLimiter`)** | Zero external dependencies for a single-node deployment; documented as a known limitation for horizontal scaling (would move to Redis or an API gateway). |
| 12 | **No TEXT/JSON columns** | Metadata is stored as bounded `VARCHAR` JSON text and parsed in the service layer; keeps schema portable and bounded. |
| 13 | **Settings read live from the database** | Admin changes (organization name, currency, reminder windows, footer) apply immediately to new responses/exports without restart. |
| 14 | **Deliberately no public registration endpoint** | Invitation-only onboarding is a product requirement; the only account creation paths are invitation acceptance and the one-time bootstrap admin. |

---

## 9. Extension points

- **Mobile apps:** the mobile auth contract (JSON access + refresh tokens, `X-Client-Platform: mobile`, Bearer header, no CSRF) is already implemented and exercised in tests and the live smoke run.
- **Object storage:** `LocalDocumentStorageService` encapsulates KYC file storage behind `DocumentStorageService` (`store`, `load`); swapping to S3/Azure Blob/GCS means providing another implementation of that interface without touching `KycService`.
- **Distributed rate limiting / caching:** replace `AuthRateLimiter` with a Redis-backed implementation if the API is scaled horizontally.
- **Additional calculation methods:** `CalculationMethod` currently allows only `REDUCING_BALANCE` (enforced by validation and a DB `CHECK`); extending it requires a new strategy branch in `FinancialCalculator` and a migration relaxing the check constraint.
- **Email templates:** `EmailService` currently sends plain-text notifications; HTML templates can be layered on without changing callers.
