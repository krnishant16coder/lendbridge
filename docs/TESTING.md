# LendBridge — Testing

> This document records the testing strategy, **exactly what was executed and the results observed**, how to reproduce every run, and what is intentionally not covered. Only results that were actually produced by the commands shown here are reported.

---

## 1. Test strategy

| Layer | Tooling | Scope |
|---|---|---|
| Backend unit tests (47) | JUnit 5, AssertJ | Pure financial engine (`FinancialCalculator`, `ScheduleDates`, `AllocationEngine`, `SchedulePaymentStatus`), password policy, report/CSV/PDF export formatting and injection hardening. No Spring context, fast. |
| Backend integration tests (26) | Spring Boot Test + MockMvc, JUnit 5, real MySQL 8.4 (`mysql-test`), Flyway migrations applied on startup | Full HTTP stack through the Spring Security filter chain against a real database: auth/cookies/CSRF/mobile bearer/refresh rotation/reuse, invitations, KYC multipart upload and download, ledger lifecycles, payment allocation/reversal, dashboards, reports (JSON/CSV/PDF), statements, notifications, audit, settings, scheduled jobs, OpenAPI. |
| Frontend unit/component tests (77 in 13 files) | Vitest 3 + jsdom 26 + Testing Library 16 + user-event | Formatters, error normalization, API client interceptors (CSRF header, single-flight refresh, session-expired event), download helper, auth context, route guards, login/invitation pages, shared domain components (schedule tables, due lists, status badges), layout logout confirmation and role-aware profile KYC display. |
| Static checks | TypeScript `tsc --noEmit`, Vite production build | Type safety and production bundling of the SPA. |
| Live end-to-end smoke (96 assertions) | PowerShell script against running Docker Compose stack (`frontend` + `backend` + `mysql`) | Black-box verification of the deployed stack through real HTTP: cookies, CSRF, multipart KYC, payments, reversals, exports, refresh rotation, mobile bearer flow, Swagger. |

---

## 2. How to run the tests

All test commands are executed from the repository root (`D:\Workspace\lendbridge` on the build machine). The compose `test` profile starts disposable containers — `mysql-test` uses `tmpfs` for its data directory, so it never touches the development database or its volume.

```bash
# Backend: 73 tests against disposable MySQL 8.4 (builds the `test` stage image first)
docker compose --profile test run --rm --build backend-test

# Frontend: 77 tests
docker compose --profile test run --rm frontend-test

# Both (backend then frontend)
docker compose --profile test run --rm --build backend-test
docker compose --profile test run --rm frontend-test
```

In this workspace, unrelated containers occupied the default host ports, so the local git-ignored `.env` remaps host ports; the commands were run with the project files explicit:

```powershell
docker compose -f D:\Workspace\lendbridge\docker-compose.yml --env-file D:\Workspace\lendbridge\.env --profile test run --rm --build backend-test
docker compose -f D:\Workspace\lendbridge\docker-compose.yml --env-file D:\Workspace\lendbridge\.env --profile test run --rm frontend-test
```

Local (non-Docker) equivalents used during development of the test suites:

```powershell
# Frontend (Node 22 installed locally)
cd D:\Workspace\lendbridge\frontend
npx vitest run
npx tsc --noEmit
npm run build
```

Backend test configuration lives in `backend/src/test/resources/application-test.yml` and is overridden by the compose `backend-test` environment: `SPRING_PROFILES_ACTIVE=test`, database `lendbridge_test` at `mysql-test:3306`, `SCHEDULING_ENABLED=false` (job methods invoked directly in tests), `AUTH_RATE_LIMIT_PER_MINUTE=100000` (so test loops are not throttled), `MAIL_ENABLED=false`, `COOKIE_SECURE=false`, bootstrap admin `admin@test.lendbridge.local`, storage path `/tmp/lendbridge-test-storage`. Integration tests share one Spring context and one database, so they generate unique emails (`uniqueEmail(prefix)`), restore global settings after mutating them, and avoid assertions on global aggregates that other tests can affect.

---

## 3. Backend test results (executed)

**Command:** `docker compose -f D:\Workspace\lendbridge\docker-compose.yml --env-file D:\Workspace\lendbridge\.env --profile test run --rm --build backend-test`
**Observed result (last run):** `Tests run: 73, Failures: 0, Errors: 0, Skipped: 0` · `BUILD SUCCESS` · total time 01:03 min.
**Full log:** `C:\Users\prash\AppData\Local\Temp\opencode\lb-backend-test-4.log`.

### 3.1 Unit tests — 47 passed

| Class | Tests | What is verified |
|---|---:|---|
| `finance.FinancialCalculatorTest` | 10 | Reducing-balance EMI formula (`100000 @ 12% / 12 → 8884.88`), zero-rate straight-line EMI (`12000 / 12 → 1000.00`, `10000 / 3 → 3333.33`), single-installment loan, exact principal amortisation with final-installment rounding adjustment, zero-rate rounding confined to final installment, month-end due dates preserved in the schedule, high-precision rates and long tenures, exact `DECIMAL128` monthly-rate division, HALF_UP rounding, invalid input rejection (non-positive principal, > 2 decimal principal, negative rate, tenure < 1 or > 600, null first due date). |
| `finance.ScheduleDatesTest` | 7 | Installment 1 on `firstDueDate`; mid-month day preserved; clamping to shorter months (31 Jan → 28/29 Feb → 31 Mar); month-end rule keeps every installment at month end; leap years; year boundaries; `installmentNumber < 1` rejected. |
| `finance.AllocationEngineTest` | 8 | Oldest installment first; partial payment of first installment; exact multi-installment allocation; fully paid / null remaining skipped; overpayment rejected with the outstanding amount in `ExceedsOutstandingException`; payment rejected when nothing outstanding; non-positive amounts and empty targets rejected; only supplied targets allocated in given order. |
| `finance.SchedulePaymentStatusTest` | 6 | Fully paid is `PAID` regardless of due date; unpaid past due is `OVERDUE`; partially paid past due stays `OVERDUE`; partially paid future is `PARTIALLY_PAID`; unpaid due today is `DUE`; unpaid future is `UPCOMING`. |
| `auth.PasswordPolicyTest` | 6 | Strong passwords accepted; null/short rejected; > 100 rejected; each missing character class reported; whitespace rejected; all violations collected together. |
| `report.ReportExporterTest` | 10 | CSV starts with UTF-8 BOM and formats every column type; zero rate and nulls; empty rows; RFC 4180 escaping **and spreadsheet formula-injection neutralisation**; PDF produces valid `%PDF-` documents with or without rows and with extra sections; PDF money/rate formatting; non-WinAnsi and `₹` sanitation; report format parsing is case-insensitive and rejects unknown values; money formatting HALF_UP with optional symbol. |

### 3.2 Integration tests — 26 passed (real MySQL 8.4, Flyway, full security filter chain)

| Class | Tests | Test methods and coverage |
|---|---:|---|
| `api.AuthAndSecurityIntegrationTest` | 9 | `loginSetsHttpOnlyCookiesAndReturnsCsrfToken`; `unauthenticatedRequestsAndInvalidCredentialsAreRejected`; `csrfDoubleSubmitIsRequiredForCookieAuthenticatedMutations`; `invitationOnlyOnboardingFlow`; `mobileBearerFlowIsExemptFromCsrfAndRotatesRefreshTokens`; `webRefreshRotatesCookiesAndDetectsTokenReuse`; `roleIsolationIsEnforcedAcrossWorkspaces`; `deactivationRevokesAccessImmediatelyAndReactivationRestoresIt`; `forgotPasswordIsNonEnumeratingAndResetRevokesSessions`. |
| `api.NotificationsAuditSettingsJobsIntegrationTest` | 5 | `notificationsLifecycleUnreadCountsOwnershipAndPagination`; `auditTrailIsSearchableDetailedAndImmutable` (incl. `405` on writes); `settingsUpdateValidationAuditAndLiveEffect`; `scheduledJobsExpireInvitationsRefreshStatusesAndSendDueRemindersOnce` (invokes `ScheduledJobs` directly, checks dedupe); `adminUsersSearchStatusChangesAndOpenApiDocument`. |
| `api.FundsLedgerIntegrationTest` | 4 | `fundsReceivedDraftUpdatePostAndImmutability`; `fundsReceivedValidationAndDraftCancellation`; `zeroRateMonthEndAndInterestBearingSchedules`; `fundsDisbursedLifecycleValidationAndPortalIsolation`. |
| `api.PaymentsIntegrationTest` | 2 | `providerPaymentAllocationSettlementReversalAndFilters`; `recipientPaymentAllocationReversalAndPortalFilters` — allocation oldest-first, overpayment 422, completion, reversal restoring balances, reopening `COMPLETED → ACTIVE`, second reversal 422, filters. |
| `api.KycIntegrationTest` | 3 | `kycSubmissionApprovalAndPrivateDocumentAccess`; `kycValidationAndRoleRestrictions` (file type/signature/size/count, admin `KYC_NOT_APPLICABLE`); `kycRejectionAndResubmission`. |
| `api.DashboardReportsStatementsIntegrationTest` | 3 | `portalDashboardsAndAdminDashboardReflectIndependentLedgers`; `adminReportsEndpointsFiltersFormatsAndValidation` (all 12 reports, CSV/PDF attachment headers, invalid format/range → 400); `accountStatementsJsonCsvPdfAndValidation` (ledger ownership, 403 across portals, exports). |

### 3.3 Non-failing warnings observed in the backend test log

- Flyway: "MySQL 8.4 is newer than this version of Flyway and support has not been tested" — informational.
- Mockito: dynamic Java agent self-attach warning (`-XX:+EnableDynamicAgentLoading` suggestion) — harmless on JDK 21.
- Springdoc: minor OpenAPI generation notices during context startup — no effect on tests.
- `DataInitializer` logs a warning at startup if no administrator exists and `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` are not configured (normal during test context setup only if bootstrap credentials are absent — the test profile supplies them).

No test was skipped, ignored or disabled.

---

## 4. Frontend test results (executed)

**Docker command:** `docker compose -f D:\Workspace\lendbridge\docker-compose.yml --env-file D:\Workspace\lendbridge\.env --profile test run --rm frontend-test`
**Local command:** `npx vitest run` in `D:\Workspace\lendbridge\frontend`
**Observed result (both runs):** **13 test files passed, 77 tests passed**, 0 failed, 0 skipped. Docker run duration 9.42 s (rebuilt after adding the two files below); logs `C:\Users\prash\AppData\Local\Temp\opencode\lb-frontend-test-1.log` (11 files / 72 tests, before the logout and profile additions) and `lb-frontend-test-2.log` (13 files / 77 tests).

| Test file | Tests | Focus |
|---|---:|---|
| `src/lib/format.test.ts` | 10 | Date/time/date-time display, money formatting for INR-family symbols (Indian digit grouping: `12,34,567.89`) vs western grouping for other currencies (fixed `groupDigits` bug found by these tests), percentage and label helpers. |
| `src/lib/constants.test.ts` | 4 | Role labels/homes, status label/tone maps, payment method labels, navigation definitions. |
| `src/lib/errors.test.ts` | 6 | Extraction of `ApiError` envelope message/field errors, fallback messages for network/unknown errors. |
| `src/lib/api.test.ts` | 8 | Axios instance config (`withCredentials`, `X-Client-Platform: web`), attaching `X-CSRF-Token` from `lb_csrf` on unsafe methods only, single-flight refresh on 401 and retry of the original request, no refresh loop for auth endpoints, emitting `SESSION_EXPIRED_EVENT` when refresh fails. |
| `src/lib/download.test.ts` | 3 | Filename parsing from `Content-Disposition` (quoted/unquoted), anchor download invocation, revoking object URL. |
| `src/auth/AuthContext.test.tsx` | 5 | Session bootstrap via `GET /users/me`, login/logout state transitions, `reloadUser`, reacting to `SESSION_EXPIRED_EVENT`. |
| `src/auth/ProtectedRoute.test.tsx` | 10 | Loading state, redirect to `/login` preserving intended destination, role gate → `/forbidden`, `PublicOnlyRoute` for authenticated users, `RoleHomeRedirect` per role. |
| `src/components/domain.test.tsx` | 11 | Status badges, schedule table rendering of server-provided amounts (no client recalculation), due list rendering overdue/due-soon rows, allocation chips, money display, empty states. |
| `src/pages/auth/PasswordChecklist.test.tsx` | 2 | Each password rule indicator evaluated independently (uppercase/lowercase/digit/special/length/no whitespace). |
| `src/pages/auth/LoginPage.test.tsx` | 7 | Form validation, submit + redirect to role home, server error display, password visibility toggle, forgot-password link. |
| `src/pages/auth/AcceptInvitationPage.test.tsx` | 6 | Missing-token state, preview loading/success/expired states, password checklist integration, submit success state, error handling. |
| `src/components/layout/AppLayout.test.tsx` | 3 | Sidebar **Logout** button label, cancel keeps the session, confirm calls `logout()` and navigates to `/login`; header menu Logout uses the same confirmation dialog. |
| `src/pages/ProfilePage.test.tsx` | 2 | Admin profile shows “KYC — Not applicable for administrators” with no KYC prompt; provider profile still shows the KYC status. |

### 4.1 Static checks and production build (executed after the final frontend code changes)

- `npx tsc --noEmit` → exit code 0 (run as part of `npm run build` below and separately earlier).
- `npm run build` (`tsc --noEmit && vite build`) → **succeeded** (re-run after the logout/KYC profile changes): Vite 6.4.6, 2,163 modules transformed, main JS bundle 1,082.13 kB (gzip 302.24 kB). The only warning is Vite's advisory that the main JS chunk exceeds 500 kB after minification (Recharts contributes the bulk) — not an error; route-level code splitting is a possible future optimisation.

---

## 5. Live end-to-end smoke test (executed)

**Script:** `C:\Users\prash\AppData\Local\Temp\opencode\lb-smoke\e2e-smoke.ps1` — an identical copy is kept in the repository at [`scripts/e2e-smoke.ps1`](../scripts/e2e-smoke.ps1) (SHA-256 `9B1FDE6B…EF4476`; the copy hard-codes the local override ports `18080`/`15173` described below).
**Target:** running Docker Compose stack (`lendbridge-frontend-1`, `lendbridge-backend-1`, `lendbridge-mysql-1`) on this machine's remapped ports — frontend `http://localhost:15173`, API `http://localhost:18080`, MySQL `localhost:3307`.
**Result (final run, log `e2e-smoke-6.log`):** **`ALL 96 LIVE SMOKE ASSERTIONS PASSED`**.

What the 96 assertions cover, in order:

1. **Stack & public surface** — frontend serves 200 at `/`, SPA fallback returns the app for `/login`, `/src/main.tsx` is transformed by Vite; `GET /api/v1/settings/public` returns the seven settings; CORS preflight from the frontend origin succeeds for `X-CSRF-Token` and `X-Client-Platform`; `/actuator/health` is UP.
2. **Admin web login** — `POST /api/v1/auth/login` with `X-Client-Platform: web` returns user + `csrfToken` and sets `lb_access` (HttpOnly), `lb_refresh` (HttpOnly, `Path=/api/v1/auth`), `lb_csrf`; a cookie-authenticated POST without `X-CSRF-Token` returns `403 CSRF_TOKEN_INVALID`; with the header it succeeds.
3. **Onboarding** — admin creates an invitation (`201`, `inviteUrl` pointing at the frontend `/accept-invitation?token=…`); anonymous preview returns the invitee name and masked email; acceptance with a policy-compliant password returns `201`; the new provider logs in; provider receives `WELCOME` notification; provider is blocked from `/api/v1/admin/**` with `403`.
4. **KYC** — provider submits KYC as `multipart/form-data` with a PDF document (magic-byte validation passes); admin lists pending KYC, views detail, downloads the document (audit `KYC_DOCUMENT_ACCESSED`), approves it; provider sees `KYC_APPROVED` notification and the case status; notifications list, unread count, mark-one-read, mark-all-read all verified.
5. **Second account & isolation** — a recipient is invited, accepts, logs in, is blocked from provider endpoints and admin endpoints with `403`, and provider is blocked from recipient endpoints.
6. **Provider ledger (funds received)** — draft created (`FR-…`, empty schedule, zero totals); posting generates 3 installments and moves the record to `ACTIVE`; re-posting is rejected `422 RECORD_NOT_EDITABLE`; a 4,000 payment is allocated oldest-first and installment 1 becomes `PARTIALLY_PAID`; an overpayment of 26,000.01 is rejected `422 PAYMENT_EXCEEDS_OUTSTANDING`; provider dashboard shows totalPaid 4,000 / totalOutstanding 26,000; provider sees the record via `/provider/funds/{id}`, payment via `/provider/payments?fundsReceivedId=…`; provider schedule lists the installments.
7. **Recipient ledger (funds disbursed)** — draft created and posted with 12 % p.a. over 2 months; sum of scheduled installments equals `totalScheduledAmount` and final closing principal is zero; a 5,000 recipient payment is recorded (`RP-…`) and allocated; the unified reversal endpoint (`POST /api/v1/admin/payments/{id}/reverse` with `paymentType: RECIPIENT` and a reason) restores balances; a second reversal returns `422 PAYMENT_ALREADY_REVERSED`; recipient dashboard and account endpoints show ledger `RECIPIENT`.
8. **Admin views** — admin dashboard returns both ledgers separately and 12 monthly flow points; reports: `overview` JSON, CSV export (attachment, contains provider payment reference) and a valid `%PDF-` PDF; `collections` lists the `PP-` reference; `outstanding` rows present; `due-schedules` present; invalid report format `xlsx` returns `400 VALIDATION_ERROR`; inverted range returns `400` with a field error on `from`.
9. **Statements** — provider statement JSON has ledger `PROVIDER` and footer containing "system-generated record"; CSV contains the `PP-` reference; PDF is valid; recipient statement has ledger `RECIPIENT`; recipient is refused the provider statement (`403`).
10. **Admin schedules, audit, settings** — `/api/v1/admin/schedules` returns both ledgers' rows; audit log contains `PAYMENT_REVERSED` with the reason in metadata and the provider payment entries; all 7 settings listed.
11. **Token lifecycle** — web refresh rotates cookies and the refresh token; mobile login (`X-Client-Platform: mobile`) returns `tokenType: Bearer`, tokens in the body and **no** `Set-Cookie`; Bearer access works on `/users/me` and `/recipient/dashboard`; mobile refresh rotates the pair; Bearer write succeeds without CSRF; reuse of a rotated refresh token returns `401 INVALID_REFRESH_TOKEN` and revokes the family so the next refresh fails; admin logout returns `204` and `/users/me` then returns `401`.
12. **Documentation endpoints** — `/v3/api-docs` returns 200 with `/api/v1/auth/login` and `/api/v1/admin/reports/overview`; `/swagger-ui/index.html` returns 200.

**Operational note:** the auth rate limiter allows 20 requests per minute per IP + auth path (default). Because the smoke script performs several logins and invitation actions from one IP, a second smoke run within the same minute gets `429 RATE_LIMIT_EXCEEDED` on an auth call — this is the limiter working as designed. The final passing run was executed after waiting ~65 seconds; the test profile raises the limit to 100000 because integration tests perform many auth calls.

**Script pitfall fixed during development:** the multipart helper needed a typed `[byte[]]$FileBytes` parameter for PowerShell 5.1; the smoke script expects logout to return `204`; it asserts schedule rows only after posting because drafts have no schedule.

---

## 6. How to re-run the live smoke test

```powershell
# 1) Stack must be running and healthy (uses the local git-ignored .env with remapped ports)
docker compose -f D:\Workspace\lendbridge\docker-compose.yml --env-file D:\Workspace\lendbridge\.env up -d --build
Invoke-WebRequest http://localhost:18080/actuator/health      # expect 200 {"status":"UP"}

# 2) Ensure at least 60 seconds passed since the previous smoke run (auth rate limit per IP+path is 20/min)

# 3) Run the script (it generates unique emails on every run)
powershell -ExecutionPolicy Bypass -File D:\Workspace\lendbridge\scripts\e2e-smoke.ps1 *>&1 |
    Tee-Object -FilePath C:\Users\prash\AppData\Local\Temp\opencode\lb-smoke\e2e-smoke-7.log
# Expect final line: ALL 96 LIVE SMOKE ASSERTIONS PASSED
```

The script expects the stack on the local override ports (`15173` frontend / `18080` API). On a machine using the default `.env.example` ports (`5173` / `8080`), either set the same overrides in your `.env` or replace every `18080` with `8080` and `15173` with `5173` in `scripts/e2e-smoke.ps1` (the base URLs at the top plus the full URLs used for cookies, OpenAPI and Swagger UI) before running. The bootstrap admin credentials used by the script are the `.env.example` defaults (`admin@lendbridge.local` / `ChangeMe@2026!`); adjust them in the script if your `.env` differs. The script creates new users with timestamped emails on each run and does not delete data, so repeated runs accumulate test accounts in the development database.

---

## 7. Not covered / limitations

The following were **not executed** in this phase and are stated as gaps rather than claimed:

- **Browser-driven UI E2E** (Playwright/Cypress): all page interactions were exercised via component tests (Vitest + Testing Library) and the live stack was verified via HTTP and Vite asset serving, but no automated real-browser session (clicking through every screen, visual regression, accessibility audit) was run.
- **Real SMTP delivery**: email sending was verified only in disabled mode (`MAIL_ENABLED=false`, 202/201 flows and suppressed-email logging); no live SMTP server was available to assert actual delivery. The mail health indicator is deliberately disabled, so `/actuator/health` does not test SMTP either.
- **Load / performance / concurrency stress**: pessimistic locking and overpayment protection are tested functionally, not under parallel load; the in-memory rate limiter is not tested under multi-instance conditions.
- **TLS / reverse proxy / hardened production deployment**: Compose serves HTTP on localhost; TLS termination, HSTS over real HTTPS and proxy trust settings were not exercised.
- **Docker `down -v`**: never run by design (would delete the MySQL and KYC storage volumes).
- **The `frontend` Docker `prod` nginx target**: the production build succeeded locally via `npm run build`, but the nginx `prod` image target was not started or smoke-tested (Compose uses the `dev` target).
- **Backend tests inside the local Maven installation**: the authoritative backend run is the Docker `backend-test` service against `mysql-test`; an old `backend/target/surefire-reports` folder from an earlier local run is stale and should be ignored (Docker test log is authoritative).

---

## 8. Summary of executed results

| Suite | Command | Result | Log |
|---|---|---|---|
| Backend unit + integration | `docker compose … --profile test run --rm --build backend-test` | **73 passed**, 0 failed, 0 errors, 0 skipped; BUILD SUCCESS | `lb-backend-test-4.log` |
| Frontend unit/component | `docker compose … --profile test run --rm --build frontend-test` (and local `npx vitest run`) | **13 files, 77 tests passed** | `lb-frontend-test-2.log` |
| Frontend typecheck | `npx tsc --noEmit` | exit 0 | — |
| Frontend production build | `npm run build` | success (main JS 1,082.13 kB / gzip 302.24 kB; chunk-size advisory only) | — |
| Live E2E smoke | `e2e-smoke.ps1` against Compose stack | **96/96 assertions passed** | `e2e-smoke-6.log` |
| Swagger / OpenAPI | live HTTP check (`/v3/api-docs`, `/swagger-ui/index.html`) | 200, expected paths present | `e2e-smoke-6.log` |
