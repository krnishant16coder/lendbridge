# LendBridge — API Documentation

> **Base path:** `/api/v1` · **Interactive docs:** Swagger UI at `http://localhost:8080/swagger-ui/index.html` (local override in this workspace: `http://localhost:18080/swagger-ui/index.html`) · **OpenAPI JSON:** `/v3/api-docs` · **Health:** `/actuator/health` (public)

This document is the human-readable companion to the live OpenAPI specification. Request/response field names below match the JSON exactly (Jackson `default-property-inclusion: non_null` — fields with `null` values are omitted from responses).

---

## 1. Conventions

| Topic | Rule |
|---|---|
| Content type | `application/json; charset=UTF-8` (KYC submission: `multipart/form-data`; CSV/PDF exports: `text/csv` / `application/pdf`). |
| Dates | `YYYY-MM-DD` (`LocalDate`). |
| Timestamps | ISO-8601 without offset, in **UTC** (e.g. `2026-12-22T03:48:03.829787`). |
| Money | JSON numbers with 2 decimals (`"amount": 30000.00`). Server-side arithmetic uses `BigDecimal`/`DECIMAL(19,2)`, `HALF_UP`. |
| Rates | JSON numbers, annual percentage (`"annualRate": 12.0000` means 12 % p.a.; `0` allowed). |
| Identifiers | Numeric `id`s everywhere in requests/responses. Display references (`FR-000001`, `FD-000003`, `PP-000014`, `RP-000002`) are read-only strings computed from ids. |
| Request correlation | Optional `X-Request-Id` request header is echoed in the response and in error bodies/audit entries; one is generated when absent. |
| Client platform | Send `X-Client-Platform: web` (default) or `X-Client-Platform: mobile`. This selects the authentication response contract (cookies vs JSON tokens). |
| Pagination | Query params `page` (0-based, default `0`) and `size` (default `20`, maximum 100). Responses use `{ "content": [...], "page": 0, "size": 20, "totalElements": 42, "totalPages": 3 }`. |
| Sorting | `sort=field,asc|desc` (single field). Each endpoint documents its allow-list; unsupported fields return `400 VALIDATION_ERROR` with a `fieldErrors` entry for `sort`. |
| Validation failures | `400 VALIDATION_ERROR` with `fieldErrors: [{ "field": "...", "message": "..." }]` (this includes field-level business validation such as inverted date ranges or unsupported enums). |
| Business-state failures | `422` with a specific `errorCode` (e.g. `PAYMENT_EXCEEDS_OUTSTANDING`, `RECORD_NOT_EDITABLE`). |

### 1.1 Error envelope

Every non-2xx response (including filter-level 401/403/429) uses the same shape:

```json
{
  "timestamp": "2026-12-22T03:48:03.829787",
  "status": 422,
  "errorCode": "PAYMENT_EXCEEDS_OUTSTANDING",
  "message": "Payment amount exceeds the total outstanding amount of 26000.00.",
  "fieldErrors": null,
  "requestId": "9f1c0f2a-3b7e-4a2f-9d6e-2f5b1c8e7a10",
  "path": "/api/v1/admin/provider-payments"
}
```

Common HTTP statuses and codes:

| HTTP | `errorCode` examples | Meaning |
|---|---|---|
| 400 | `VALIDATION_ERROR`, `INVALID_PARAMETER`, `INVALID_UPLOAD`, `RESET_TOKEN_EXPIRED`, `INVALID_RESET_TOKEN` | Malformed/invalid input or parameter |
| 401 | `UNAUTHENTICATED`, `INVALID_CREDENTIALS`, `INVALID_REFRESH_TOKEN`, `REFRESH_TOKEN_EXPIRED` | Missing/invalid credentials or token |
| 403 | `FORBIDDEN`, `CSRF_TOKEN_INVALID`, `ACCOUNT_INACTIVE`, `KYC_NOT_APPLICABLE` | Authenticated but not allowed |
| 404 | `*_NOT_FOUND` (`USER_NOT_FOUND`, `FUNDS_RECEIVED_NOT_FOUND`, `AUDIT_LOG_NOT_FOUND`, …) | Resource absent or not owned by the caller |
| 405 | `METHOD_NOT_ALLOWED` | Unsupported method (e.g. `DELETE /admin/audit-logs/{id}`) |
| 409 | `INVITATION_ALREADY_PENDING`, `EMAIL_ALREADY_REGISTERED` | Conflict with current state |
| 410 | `INVITATION_NOT_VALID` | Invitation expired, revoked or already used |
| 422 | `PAYMENT_EXCEEDS_OUTSTANDING`, `PAYMENT_ALREADY_REVERSED`, `RECORD_NOT_EDITABLE`, `RECORD_NOT_CANCELLABLE`, `RECORD_NOT_ACTIVE`, `RECORD_COMPLETED`, `KYC_ALREADY_APPROVED`, `KYC_NOT_PENDING`, `CANNOT_MODIFY_SELF`, `PROVIDER_INACTIVE`, `RECIPIENT_INACTIVE` | Well-formed request that violates a business rule |
| 429 | `RATE_LIMIT_EXCEEDED` | Too many requests to a credential endpoint |
| 500 | `INTERNAL_ERROR` | Unexpected server error (no stack trace/details leak) |

### 1.2 Authentication

Two equivalent client contracts share the same endpoints:

**Web (default, `X-Client-Platform: web`)** — tokens live in HttpOnly cookies set by `POST /api/v1/auth/login` and rotated by `/auth/refresh`:

| Cookie | Flags | Purpose |
|---|---|---|
| `lb_access` | `HttpOnly`, `SameSite=Lax`, `Path=/` | Short-lived JWT access token (default 15 min) |
| `lb_refresh` | `HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth` | Opaque rotating refresh token (default 7 days) |
| `lb_csrf` | readable by JS, `SameSite=Lax`, `Path=/` | Double-submit CSRF token |

For **cookie-authenticated unsafe requests** (`POST`, `PUT`, `PATCH`, `DELETE`) the client must send `X-CSRF-Token: <value of lb_csrf>`; otherwise `403 CSRF_TOKEN_INVALID`. The login response also includes `csrfToken` in the JSON body for bootstrapping. `GET`/`HEAD`/`OPTIONS` never need the header.

**Mobile (`X-Client-Platform: mobile`)** — no cookies are set. Login/refresh responses include `accessToken` and `refreshToken`; send `Authorization: Bearer <accessToken>` on every request and `{ "refreshToken": "..." }` in the body of `/auth/refresh` and `/auth/logout`. Bearer-authenticated requests are exempt from CSRF. Tokens in the JSON body are never returned for web requests.

Refresh tokens are **single-use and rotating**: every successful refresh invalidates the presented token and issues a new one. Re-presenting a rotated token returns `401 INVALID_REFRESH_TOKEN` and revokes the user's token family (all sessions).

### 1.3 Role access

| Path prefix | ADMIN | FUNDS_PROVIDER | FUNDS_RECIPIENT |
|---|---|---|---|
| `/api/v1/auth/**` (public auth endpoints), `/api/v1/settings/public` | public | public | public |
| `/api/v1/users/me`, `/api/v1/notifications/**` | ✔ | ✔ | ✔ |
| `/api/v1/kyc/**` | — (403) | ✔ own | ✔ own |
| `/api/v1/admin/**` | ✔ | 403 | 403 |
| `/api/v1/provider/**` | 403 | ✔ own | 403 |
| `/api/v1/recipient/**` | 403 | 403 | ✔ own |
| `/actuator/health`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui/**` | public | public | public |

Portal endpoints are **ownership-scoped**: requesting a record, schedule or payment that does not belong to the authenticated account returns `404` (existence is not disclosed). Deactivated accounts are rejected at login (`403 ACCOUNT_INACTIVE`) and existing sessions stop working.

---

## 2. Authentication endpoints (`/api/v1/auth`)

| Method | Path | Auth | Description |
|---|---|---|---|
| POST | `/login` | public (rate-limited) | Authenticate with email + password |
| POST | `/refresh` | refresh cookie (web) or body `refreshToken` (mobile) | Rotate refresh token and obtain a new access token |
| POST | `/logout` | refresh cookie or body `refreshToken` | Revoke the presented refresh token (and clear web cookies) |
| GET | `/invitation?token=…` | public (rate-limited) | Preview an invitation (name, masked email, role, expiry, status) |
| POST | `/accept-invitation` | public (rate-limited) | Accept invitation, set password, create account |
| POST | `/forgot-password` | public (rate-limited) | Request a password reset link. Always `202` |
| POST | `/reset-password` | public (rate-limited) | Redeem reset token and set a new password |

### `POST /api/v1/auth/login`

Request (both clients):

```json
{ "email": "admin@lendbridge.local", "password": "ChangeMe@2026!" }
```

- Web response `200` (+ `Set-Cookie` for `lb_access`, `lb_refresh`, `lb_csrf`):

```json
{
  "user": { "id": 1, "fullName": "LendBridge Administrator", "email": "admin@lendbridge.local",
            "role": "ADMIN", "status": "ACTIVE", "kycStatus": "NOT_SUBMITTED",
            "lastLoginAt": "2026-12-22T03:48:03.829787", "createdAt": "2026-12-21T13:50:30.004881" },
  "expiresIn": 900,
  "csrfToken": "Nnhoi7nCvuLHK_m45nBLXw5qZ5C-z2TUaDcsr-Sq8j8"
}
```

- Mobile response `200` (no cookies): `{ "user": {...}, "tokenType": "Bearer", "accessToken": "<jwt>", "refreshToken": "<opaque>", "expiresIn": 900 }`.
- Errors: `400 VALIDATION_ERROR` (bad email format / blank fields), `401 INVALID_CREDENTIALS` ("Invalid email or password." — identical for unknown email and wrong password), `403 ACCOUNT_INACTIVE`, `429 RATE_LIMIT_EXCEEDED`.

### `POST /api/v1/auth/refresh`

- Web: empty body, `lb_refresh` cookie is read. Mobile: `{ "refreshToken": "<token>" }` with `X-Client-Platform: mobile`.
- `200` with the same body/cookie contract as login (new access token, new refresh token; `lb_csrf` cookie is refreshed too).
- Errors: `401 INVALID_REFRESH_TOKEN` (missing, unknown, revoked, client-type mismatch, or reused — reuse also revokes the family), `401 REFRESH_TOKEN_EXPIRED` (expired), `403 ACCOUNT_INACTIVE`.

### `POST /api/v1/auth/logout`

- Web: empty body; revokes the refresh token in `lb_refresh` if present and clears all three cookies. Mobile: `{ "refreshToken": "..." }`.
- Always `204 No Content` (idempotent; safe to call with an already-invalid session).

### `GET /api/v1/auth/invitation?token=…`

`200`:

```json
{ "name": "Smoke Provider", "email": "sm***@lendbridge.local", "role": "FUNDS_PROVIDER",
  "expiresAt": "2026-12-25T03:46:12.823289", "status": "PENDING" }
```

`400 INVITATION_TOKEN_REQUIRED`, `404 INVITATION_NOT_FOUND` (unknown token), `410 INVITATION_NOT_VALID` (expired, revoked or already accepted).

### `POST /api/v1/auth/accept-invitation`

Request: `{ "token": "<raw token from inviteUrl>", "password": "<policy compliant>" }`.
`201` → `UserResponse` of the newly created account. Errors: `400 VALIDATION_ERROR` (password policy violations in `fieldErrors[].message` for `password`), `404 INVITATION_NOT_FOUND`, `410 INVITATION_NOT_VALID`, `409 EMAIL_ALREADY_REGISTERED` (an account with this email appeared after the invitation was issued).

Password policy (all password-setting endpoints): 10–100 characters, at least one uppercase, one lowercase, one digit, one special character, no whitespace.

### `POST /api/v1/auth/forgot-password`

Request: `{ "email": "user@example.com" }`. Always `202` with `{ "message": "If an account exists for this email address, password reset instructions have been sent." }` (no account enumeration; inactive or unknown accounts are silently ignored). When email delivery is disabled (`MAIL_ENABLED=false`), the message body — including the reset URL built from `APP_BASE_URL` — is written to the backend log (`INFO Email delivery disabled…`) so the flow can be completed in local development.

### `POST /api/v1/auth/reset-password`

Request: `{ "token": "<reset token>", "password": "<new password>" }`. `200` with `{ "message": "Your password has been reset. You can now sign in with your new password." }`. Marks the token used, revokes all existing refresh tokens for the account and appends `PASSWORD_RESET_COMPLETED` to the audit trail. Errors: `400 VALIDATION_ERROR` (password policy), `400 INVALID_RESET_TOKEN` (unknown or already used), `400 RESET_TOKEN_EXPIRED` (expired), `403 ACCOUNT_INACTIVE`.

---

## 3. Profile and notifications

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/users/me` | Current user's profile (`UserResponse`) |
| PATCH | `/api/v1/users/me` | Update own `fullName` (required, ≤ 150) and optional `phone` (empty or 7–20 phone chars) |
| GET | `/api/v1/notifications?unreadOnly=false&page=0&size=20` | Own notifications, newest first (`PageResponse<NotificationResponse>`) |
| GET | `/api/v1/notifications/unread-count` | `{ "count": 3 }` |
| PATCH | `/api/v1/notifications/{id}/read` | Mark one own notification read → updated `NotificationResponse` (`404` if not owned) |
| POST | `/api/v1/notifications/read-all` | Mark all own notifications read → `{ "updated": 4 }` |

`UserResponse`: `id, fullName, email, phone?, role, status, kycStatus, lastLoginAt?, createdAt`.
`NotificationResponse`: `id, type, title, message, entityType?, entityId?, read, readAt?, createdAt`.

Notification `type` values: `INVITATION_SENT`, `INVITATION_ACCEPTED`, `WELCOME`, `KYC_SUBMITTED`, `KYC_APPROVED`, `KYC_REJECTED`, `FINANCIAL_RECORD_ACTIVATED`, `UPCOMING_DUE`, `PAYMENT_RECORDED`, `PAYMENT_REVERSED`.

---

## 4. KYC

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/api/v1/kyc/me` | Provider, Recipient | Own KYC case (returns a `NOT_SUBMITTED` placeholder when none exists) |
| POST | `/api/v1/kyc/me` | Provider, Recipient | Submit / resubmit KYC (`multipart/form-data`) |
| GET | `/api/v1/kyc/documents/{documentId}` | Owner or Admin | Download a private KYC document (audited: `KYC_DOCUMENT_ACCESSED`) |
| GET | `/api/v1/admin/kyc?status=&page=&size=&sort=` | Admin | List KYC cases (sortable: `submittedAt`, `createdAt`, `status`; default `submittedAt,desc`) |
| GET | `/api/v1/admin/kyc/pending?page=&size=` | Admin | Pending queue (`PageResponse`, oldest submitted first — `submittedAt,asc`) |
| GET | `/api/v1/admin/kyc/{id}` | Admin | One KYC case with documents and review history |
| PATCH | `/api/v1/admin/kyc/{id}/approve` | Admin | Approve a `PENDING` case |
| PATCH | `/api/v1/admin/kyc/{id}/reject` | Admin | Reject with `{ "reason": "..." }` (required, ≤ 500 chars) |

### `POST /api/v1/kyc/me` (multipart)

Parts:
- `fullName` (required, ≤ 150), `dateOfBirth` (`YYYY-MM-DD`, past, applicant ≥ 18), `phone` (7–20 chars from digits `+ ( ) -` and spaces), `address` (required, ≤ 500), `idDocumentType` (`AADHAAR | PAN | PASSPORT | DRIVING_LICENSE | VOTER_ID`), `idDocumentNumber` (required, ≤ 60).
- `documents` (file parts, repeated): PDF, PNG or JPEG; **max 5 MB per file**; at least 1 on first submission; **max 5 documents in total per KYC case** (existing + newly uploaded on resubmission). Content is checked against the magic bytes of the declared type. A non-empty upload with a mismatched type (e.g. text claiming `application/pdf`) is rejected with `400 VALIDATION_ERROR` on `documents`.

Response `200` → `KycResponse`:

```json
{
  "id": 5, "userId": 9, "userName": "Smoke Provider", "userEmail": "smoke-provider@lendbridge.local",
  "fullName": "Smoke Provider Legal Name", "dateOfBirth": "1990-05-14", "phone": "+91 98765 43210",
  "address": "12 Smoke Street, Pune 411001", "idDocumentType": "PASSPORT", "idDocumentNumber": "P9988776",
  "status": "PENDING", "submittedAt": "2026-12-22T03:46:15.120000",
  "documentCount": 1,
  "documents": [ { "id": 7, "originalFileName": "smoke-passport.pdf", "contentType": "application/pdf",
                   "fileSize": 52, "documentType": "SUPPORTING", "uploadedAt": "2026-12-22T03:46:15.120000" } ],
  "history": [ { "id": 3, "action": "SUBMITTED", "actorUserId": 9, "actorName": "Smoke Provider",
                 "createdAt": "2026-12-22T03:46:15.120000" } ]
}
```

Rules: approved KYC cannot be resubmitted (`422 KYC_ALREADY_APPROVED`); rejected KYC can be corrected and resubmitted (status returns to `PENDING`); reviewing a non-pending case returns `422 KYC_NOT_PENDING`. Resubmission triggers notification/audit (`KYC_SUBMITTED`), approval/rejection notifies the account holder with the reason.

---

## 5. Admin — users and invitations

### Users (`/api/v1/admin/users`)

| Method | Path | Description |
|---|---|---|
| GET | `?role=&status=&q=&page=&size=&sort=` | Search users. `role`: `ADMIN|FUNDS_PROVIDER|FUNDS_RECIPIENT`; `status`: `ACTIVE|INACTIVE`; `q` matches name/email; sortable: `createdAt`, `fullName`, `email`, `lastLoginAt`, `status` (default `createdAt,desc`) |
| GET | `/{id}` | User detail (`UserResponse` incl. `kycStatus`) |
| PATCH | `/{id}/activate` | Activate an inactive user |
| PATCH | `/{id}/deactivate` | Deactivate an active user (revokes sessions; cannot deactivate self → `422 CANNOT_MODIFY_SELF`) |

### Invitations (`/api/v1/admin/invitations`)

| Method | Path | Description |
|---|---|---|
| POST | `/` | Create invitation `{ "name", "email", "role" }` → `201 InvitationResponse` |
| GET | `?status=&q=&page=&size=&sort=` | List invitations (`status`: `PENDING|ACCEPTED|EXPIRED|REVOKED`; `q` matches name/email; sortable: `createdAt`, `expiresAt`, `status`, `email`, `name`; default `createdAt,desc`) |
| PATCH | `/{id}/revoke` | Revoke a pending invitation → `InvitationResponse` (`422 INVITATION_NOT_PENDING` otherwise) |

`POST` response `201`:

```json
{
  "id": 4, "name": "Smoke Provider", "email": "smoke-provider-034611-342@lendbridge.local",
  "role": "FUNDS_PROVIDER", "status": "PENDING", "expiresAt": "2026-12-25T03:46:12.823289",
  "createdAt": "2026-12-22T03:46:12.823552", "invitedByName": "LendBridge Administrator",
  "inviteUrl": "http://localhost:15173/accept-invitation?token=<opaque>"
}
```

- `inviteUrl` is returned **only while `MAIL_ENABLED=false`** (development/test convenience). With mail enabled the link is emailed instead and the field is omitted.
- `409 INVITATION_ALREADY_PENDING` if a pending invitation exists for that email; `409 EMAIL_ALREADY_REGISTERED` if the email already belongs to a user; `400 VALIDATION_ERROR` for bad email/role/name.
- Revoking an expired invitation is rejected with `422 INVITATION_NOT_PENDING` (the daily job marks it `EXPIRED`).

---

## 6. Admin — funds received (provider ledger)

| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/admin/funds-received` | Create a `DRAFT` record → `201` |
| GET | `/api/v1/admin/funds-received?status=&providerUserId=&from=&to=&page=&size=&sort=` | List records. `status`: `DRAFT|ACTIVE|COMPLETED|CANCELLED`; `from`/`to` filter `dateReceived`; sortable: `createdAt`, `dateReceived`, `amountProvided`, `status`, `annualRate`, `firstDueDate` (default `createdAt,desc`) |
| GET | `/api/v1/admin/funds-received/{id}` | Full record with schedule, totals |
| PUT | `/api/v1/admin/funds-received/{id}` | Update a `DRAFT` (same body as create) |
| POST | `/api/v1/admin/funds-received/{id}/post` | Post the draft: generate schedule, status → `ACTIVE`, notify provider |
| POST | `/api/v1/admin/funds-received/{id}/cancel` | Cancel a `DRAFT` → `CANCELLED` |

Request body (create/update):

```json
{
  "providerUserId": 9,
  "amountProvided": 30000.00,
  "dateReceived": "2026-11-22",
  "annualRate": 0,
  "tenureMonths": 3,
  "firstDueDate": "2026-12-27",
  "calculationMethod": "REDUCING_BALANCE",
  "remarks": "Live smoke test record"
}
```

Validation: `providerUserId` must exist, have role `FUNDS_PROVIDER` and be `ACTIVE`; `amountProvided` 0.01–999,999,999,999.99 with ≤ 2 decimals; `dateReceived` not in the future; `annualRate` 0–100 with ≤ 4 decimals; `tenureMonths` 1–600; `firstDueDate` required; `calculationMethod` must be `REDUCING_BALANCE`; `remarks` ≤ 500.

Response `FundsReceivedResponse`:

```json
{
  "id": 12, "reference": "FR-000012",
  "providerUserId": 9, "providerName": "Smoke Provider", "providerEmail": "smoke-provider@lendbridge.local",
  "amountProvided": 30000.00, "dateReceived": "2026-11-22", "annualRate": 0.0000,
  "tenureMonths": 3, "firstDueDate": "2026-12-27", "calculationMethod": "REDUCING_BALANCE",
  "status": "ACTIVE", "remarks": "Live smoke test record", "scheduleVersion": 1,
  "createdByName": "LendBridge Administrator", "createdAt": "2026-12-22T03:46:20.100000",
  "postedAt": "2026-12-22T03:46:20.500000",
  "totalScheduledAmount": 30000.00, "totalPaidAmount": 4000.00, "outstandingAmount": 26000.00,
  "schedule": [
    { "installmentNumber": 1, "dueDate": "2026-12-27", "openingPrincipal": 30000.00,
      "scheduledAmount": 10000.00, "principalComponent": 10000.00, "accruedAmountComponent": 0.00,
      "closingPrincipal": 20000.00, "paidAmount": 4000.00, "remainingAmount": 6000.00,
      "paymentStatus": "PARTIALLY_PAID" }
  ]
}
```

Lifecycle rules:
- Drafts have **no schedule** (`schedule: []`, totals `0.00`).
- Only `DRAFT` records can be updated (`422 RECORD_NOT_EDITABLE`), posted (`422 RECORD_NOT_EDITABLE`) or cancelled (`422 RECORD_NOT_CANCELLABLE`; once posted, `ACTIVE` records are immutable — use payment reversal instead).
- Posting requires the provider to still be an active `FUNDS_PROVIDER` (`422 PROVIDER_INVALID` / `PROVIDER_INACTIVE`); it snapshots `postedAt`, generates the schedule oldest-first, sets `ACTIVE`, writes audit `FUNDS_RECEIVED_POSTED` and notifies the provider.
- Posting generates `tenureMonths` installments; see [BUSINESS_RULES.md §4](BUSINESS_RULES.md#4-financial-calculation-and-schedule-generation).

---

## 7. Admin — funds disbursed (recipient ledger)

Exact mirror of §6 for the recipient ledger:

| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/admin/funds-disbursed` | Create `DRAFT` → `201` |
| GET | `/api/v1/admin/funds-disbursed?status=&recipientUserId=&from=&to=&page=&size=&sort=` | List (`from`/`to` filter `disbursementDate`) |
| GET | `/api/v1/admin/funds-disbursed/{id}` | Detail with schedule |
| PUT | `/api/v1/admin/funds-disbursed/{id}` | Update `DRAFT` only |
| POST | `/api/v1/admin/funds-disbursed/{id}/post` | Post → `ACTIVE` with schedule; notifies recipient |
| POST | `/api/v1/admin/funds-disbursed/{id}/cancel` | Cancel `DRAFT` |

Request body:

```json
{
  "recipientUserId": 10,
  "amountDisbursed": 20000.00,
  "disbursementDate": "2026-12-17",
  "annualRate": 12,
  "tenureMonths": 2,
  "firstDueDate": "2026-12-25",
  "calculationMethod": "REDUCING_BALANCE",
  "remarks": "Live smoke disbursement"
}
```

Response `FundsDisbursedResponse` has the same fields as `FundsReceivedResponse` with `reference: "FD-000012"`, `recipientUserId`, `recipientName`, `recipientEmail`, `amountDisbursed`, `disbursementDate`. Validation ranges are identical; `recipientUserId` must be an `ACTIVE` user with role `FUNDS_RECIPIENT`. Error codes: `RECIPIENT_INVALID`, `RECIPIENT_INACTIVE`, `RECORD_NOT_EDITABLE`, `RECORD_NOT_CANCELLABLE`.

---

## 8. Admin — payments and reversals

### Provider payments (`/api/v1/admin/provider-payments`)

| Method | Path | Description |
|---|---|---|
| POST | `/` | Record a payment returned to a provider → `201 ProviderPaymentResponse` |
| GET | `?status=&providerUserId=&fundsReceivedId=&from=&to=&page=&size=&sort=` | List (`status`: `POSTED|REVERSED`; `from`/`to` filter `paymentDate`; sortable: `paymentDate`, `createdAt`, `amount`, `status`; default `paymentDate,desc`) |
| GET | `/{id}` | Payment detail with allocations |
| POST | `/{id}/reverse` | Reverse with `{ "reason": "..." }` (alias of the unified endpoint) |

Request:

```json
{
  "fundsReceivedId": 12,
  "paymentDate": "2026-12-22",
  "amount": 4000.00,
  "reference": "UTR-SMOKE-2026-001",
  "method": "BANK_TRANSFER",
  "remarks": "Live smoke provider payment"
}
```

Validation: `fundsReceivedId` required (must be an `ACTIVE` record → `422 RECORD_NOT_ACTIVE`; a fully settled record rejects payments with `422 RECORD_COMPLETED`); `paymentDate` not in the future; `amount` 0.01–999,999,999,999.99, ≤ 2 decimals, and ≤ outstanding (`422 PAYMENT_EXCEEDS_OUTSTANDING`); `method` ∈ `BANK_TRANSFER | UPI | CHEQUE | CASH | OTHER`; `reference` ≤ 100; `remarks` ≤ 500. Partial and early payments are allowed; all dates up to today are accepted.

Response `201`:

```json
{
  "id": 21, "systemReference": "PP-000021", "providerUserId": 9, "providerName": "Smoke Provider",
  "fundsReceivedId": 12, "fundsReceivedReference": "FR-000012",
  "paymentDate": "2026-12-22", "amount": 4000.00, "reference": "UTR-SMOKE-2026-001",
  "method": "BANK_TRANSFER", "remarks": "Live smoke provider payment", "status": "POSTED",
  "createdByName": "LendBridge Administrator", "createdAt": "2026-12-22T03:46:24.000000",
  "allocations": [ { "scheduleId": 31, "installmentNumber": 1, "amountAllocated": 4000.00, "reversed": false } ]
}
```

### Recipient payments (`/api/v1/admin/recipient-payments`)

Same contract with `fundsDisbursedId` in the body, `RP-000021` system references, `recipientUserId`/`recipientName`/`fundsDisbursedId`/`fundsDisbursedReference` in responses, and list filters `status`, `recipientUserId`, `fundsDisbursedId`, `from`, `to`. Errors: `RECORD_NOT_ACTIVE`, `RECORD_COMPLETED`, `PAYMENT_EXCEEDS_OUTSTANDING`.

### Reversal

| Method | Path | Body |
|---|---|---|
| POST | `/api/v1/admin/payments/{id}/reverse` | `{ "paymentType": "PROVIDER" | "RECIPIENT", "reason": "..." }` |
| POST | `/api/v1/admin/provider-payments/{id}/reverse` | `{ "reason": "..." }` |
| POST | `/api/v1/admin/recipient-payments/{id}/reverse` | `{ "reason": "..." }` |

- `reason` is required (non-blank, ≤ 500 chars).
- Response `200` → the payment in `REVERSED` state with `reversedByName`, `reversedAt`, `reversalReason`, and `allocations[].reversed: true`.
- Effects: the payment's allocations are marked reversed; each affected installment's `paidAmount` is recomputed from the remaining **non-reversed** allocations of other payments; `remainingAmount` and `paymentStatus` are recalculated; a `COMPLETED` record reopens to `ACTIVE`; audit `PAYMENT_REVERSED` with the reason in metadata; in-app + email notification to the account holder.
- Errors: `404 PROVIDER_PAYMENT_NOT_FOUND` / `RECIPIENT_PAYMENT_NOT_FOUND`; `422 PAYMENT_ALREADY_REVERSED`. Payments are **never edited or deleted**; there is no `PUT`/`DELETE` endpoint for payments.

---

## 9. Dashboards and portals

### 9.1 Admin dashboard — `GET /api/v1/admin/dashboard`

Returns both ledgers **separately** plus cross-ledger operational lists:

| Field | Description |
|---|---|
| `asOf`, `organizationName`, `currencyCode`, `currencySymbol`, `dueSoonDays`, `dueReminderDays` | Business date (UTC) and live display settings |
| `users` | `{ totalUsers, activeUsers, admins, providers, recipients, pendingKyc }` |
| `providerLedger` | `LedgerStats` for funds received (see below) |
| `recipientLedger` | `LedgerStats` for funds disbursed (independent totals; never netted with `providerLedger`) |
| `monthlyFlows` | 12 points `{ month: "2026-01", fundsReceived, fundsDisbursed, providerPayments, recipientPayments }` (oldest → current month) |
| `upcomingDues` | Up to 8 unpaid installments due today or later, ascending by due date, each tagged with `ledger: "PROVIDER"|"RECIPIENT"` |
| `overdueInstallments` | Up to 8 overdue installments across both ledgers (`daysOverdue` populated) |
| `recentPayments` | Up to 8 latest payments across both ledgers (`ledger`, `systemReference`, `recordReference`, amounts, status) |
| `recentActivity` | Up to 8 latest audit entries `{ id, actorEmail, action, entityType, entityId, summary, createdAt }` |

`LedgerStats`: `totalPrincipalPosted`, `activeRecords`, `completedRecords`, `totalPaid`, `totalOutstanding`, `principalOutstanding`, `accruedOutstanding`, `overdueAmount`, `overdueCount`, `dueSoonAmount`, `dueSoonCount` (unpaid installments due within `due_soon_days`), `nextDueDate`, `nextDueAmount`.

### 9.2 Provider portal (`/api/v1/provider/**`, role `FUNDS_PROVIDER`)

| Method | Path | Description |
|---|---|---|
| GET | `/dashboard` | Own provider-ledger dashboard (`PortalDashboardResponse`) |
| GET | `/account` | `{ profile, ledger: "PROVIDER", organizationName, currencyCode, currencySymbol, dueSoonDays, dueReminderDays, supportEmail }` |
| GET | `/funds?status=ACTIVE\|COMPLETED` | Own posted records (`PortalRecord[]`); drafts/cancelled are not visible |
| GET | `/funds/{id}` | One own record with full schedule (`FundsReceivedResponse`); `404` if not owned or not posted |
| GET | `/schedule?status=&from=&to=&page=&size=&sort=` | Own installments (`PageResponse<ScheduleItemResponse>`); status ∈ `UPCOMING|DUE|PARTIALLY_PAID|PAID|OVERDUE`; `from`/`to` filter `dueDate`; sortable: `dueDate`, `installmentNumber`, `scheduledAmount`, `remainingAmount`, `paidAmount` (default `dueDate,asc`) |
| GET | `/payments?status=&fundsReceivedId=&from=&to=&page=&size=&sort=` | Payments returned to the provider (`PageResponse<ProviderPaymentResponse>`); sortable: `paymentDate`, `createdAt`, `amount`, `status` |
| GET | `/statements?from=&to=&format=json\|csv\|pdf` | Own provider account statement |

`PortalDashboardResponse`: `asOf, ledger, currencyCode, currencySymbol, dueSoonDays, dueReminderDays, activeRecords, completedRecords, totalRecords, totalPrincipalPosted, totalPaid, totalOutstanding, principalOutstanding, accruedOutstanding, overdueAmount, overdueCount, dueSoonAmount, dueSoonCount, nextDueDate, nextDueAmount, paidLast30Days, monthlyPaid` (6 points `{month, amount}`)`, upcomingDues` (up to 6), `recentPayments` (up to 5).

`PortalRecord`: `id, reference, ledger, principalAmount, startDate, annualRate, tenureMonths, firstDueDate, calculationMethod, status, remarks?, postedAt?, totalScheduledAmount, totalPaidAmount, outstandingAmount, overdueAmount, nextDueDate?, installments, paidInstallments, remainingInstallments`.

`ScheduleItemResponse`: `ledger, scheduleId, recordId, recordReference, accountUserId, accountName, accountEmail, recordStatus, scheduleVersion, installmentNumber, dueDate, openingPrincipal, scheduledAmount, principalComponent, accruedAmountComponent, closingPrincipal, paidAmount, remainingAmount, paymentStatus, daysOverdue`.

### 9.3 Recipient portal (`/api/v1/recipient/**`, role `FUNDS_RECIPIENT`)

Identical contract to §9.2 with recipient-ledger resources:

| Method | Path | Description |
|---|---|---|
| GET | `/dashboard` | Own recipient-ledger dashboard (`ledger: "RECIPIENT"`) |
| GET | `/account` | `{ profile, ledger: "RECIPIENT", … }` |
| GET | `/disbursements?status=ACTIVE\|COMPLETED` | Own posted funds-disbursed records |
| GET | `/disbursements/{id}` | Own record detail with schedule (`FundsDisbursedResponse`); `404` if not owned |
| GET | `/schedule?status=&from=&to=&page=&size=&sort=` | Own recipient-ledger installments (same filters/sort fields) |
| GET | `/payments?status=&fundsDisbursedId=&from=&to=&page=&size=&sort=` | Payments collected from the recipient (`PageResponse<RecipientPaymentResponse>`) |
| GET | `/statements?from=&to=&format=json\|csv\|pdf` | Own recipient account statement |

A provider calling `/api/v1/recipient/**` receives `403 FORBIDDEN`; a recipient calling `/api/v1/provider/**` receives `403 FORBIDDEN`.

### 9.4 Statements (`/api/v1/provider/statements`, `/api/v1/recipient/statements`)

| Param | Default | Notes |
|---|---|---|
| `from` | first day of current month | `YYYY-MM-DD`; must be ≤ `to` (`400 VALIDATION_ERROR`, field `from`) |
| `to` | today (UTC) | `YYYY-MM-DD` |
| `format` | `json` | `json`, `csv`, `pdf`; anything else → `400 VALIDATION_ERROR` (field `format`) |

`json` response (`StatementResponse`): `ledger` (`PROVIDER`/`RECIPIENT`), `title`, `organizationName`, `currencyCode`, `currencySymbol`, `generatedAt`, `from`, `to`, `account` (`id, fullName, email, phone, kycStatus, memberSince`), `summary` (`openingOutstanding, principalPostedInception, principalPostedInPeriod, paymentsInPeriod, paymentsInPeriodCount, closingOutstanding, overdueAmount, overdueCount, dueSoonAmount, dueSoonCount, nextDueDate, nextDueAmount, activeRecords, completedRecords, statementFooter`), `records` (own posted records with per-record totals), `payments` (payments dated within the period, including reversed ones with `reversedAt`/`reversalReason` and allocations in exports), `openInstallments` (all unpaid installments of the account with derived status and `daysOverdue`).

`csv` and `pdf` return `Content-Disposition: attachment; filename="…"` with `Cache-Control: no-store`; both include the organization name, period, ledger label, totals, footer text ("system-generated record…") and the support email. In CSV the currency symbol `₹` is rendered as `Rs.`.

---

## 10. Admin — schedules, reports, audit, settings

### 10.1 Schedules — `GET /api/v1/admin/schedules`

Cross-ledger read-only listing of installments: `PageResponse<ScheduleItemResponse>`.

| Param | Values |
|---|---|
| `ledger` | `PROVIDER` or `RECIPIENT` (other values → `400 VALIDATION_ERROR`, field `ledger`) |
| `status` | `UPCOMING`, `DUE`, `PARTIALLY_PAID`, `PAID`, `OVERDUE` |
| `from`, `to` | due-date range (`YYYY-MM-DD`, `from ≤ to`) |
| `q` | free-text match on account name/email/reference |
| `page`, `size`, `sort` | sortable: `dueDate`, `scheduledAmount`, `remainingAmount`, `paidAmount`, `installmentNumber`, `accountName`, `ledger`, `recordId`; default `dueDate,asc` |

There is **no `recordId` filter** on this endpoint.

### 10.2 Reports — `/api/v1/admin/reports/*`

All twelve endpoints accept `format=json|csv|pdf` (default `json`) and return the same `ReportResponse` shape for JSON:

```json
{
  "reportType": "overview", "title": "Financial Overview", "subtitle": "…ledgers are never netted…",
  "organizationName": "LendBridge Financial Services", "currencyCode": "INR", "currencySymbol": "INR",
  "generatedAt": "2026-12-22T03:46:30.100000", "from": "2026-11-22", "to": "2026-12-22",
  "filters": { },
  "summary": [ { "label": "Provider ledger – total paid", "value": "INR 4,000.00" } ],
  "columns": [ { "key": "reference", "label": "Reference", "type": "TEXT" } ],
  "rows": [ { "…": "…" } ]
}
```

| Endpoint | Extra query params | Content |
|---|---|---|
| `GET /overview` | `from`, `to` | Side-by-side independent provider/recipient ledger totals for the period |
| `GET /collections` | `from`, `to`, `status` (`POSTED\|REVERSED`) | Payments recorded in both ledgers during the period |
| `GET /outstanding` | `ledger` (`PROVIDER\|RECIPIENT`, optional) | Outstanding balances per posted record (current) |
| `GET /overdue` | `ledger` (optional) | Overdue installments (unpaid, past due) |
| `GET /funds-received` | `from`, `to`, `status` (`DRAFT\|ACTIVE\|COMPLETED\|CANCELLED`) | Funds received register |
| `GET /funds-disbursed` | `from`, `to`, `status` | Funds disbursed register |
| `GET /provider-payments` | `from`, `to`, `status` (`POSTED\|REVERSED`) | Payments returned to providers |
| `GET /recipient-payments` | `from`, `to`, `status` | Payments collected from recipients |
| `GET /due-schedules` | `ledger`, `status` (`UPCOMING\|DUE\|PARTIALLY_PAID\|PAID\|OVERDUE`), `from`, `to` | Schedule installments with derived status |
| `GET /users` | `role`, `status` (`ACTIVE\|INACTIVE`) | Registered users with role, status, KYC state |
| `GET /kyc` | `status` (`PENDING\|APPROVED\|REJECTED`) | KYC submissions with masked identity numbers |
| `GET /audit` | `from`, `to`, `action`, `entityType`, `actor` | Audit extract (most recent 5,000 matching entries) |

Export specifics:
- `format=csv` → `Content-Type: text/csv;charset=UTF-8`, `Content-Disposition: attachment; filename="lendbridge-<report>-<from>-to-<to>.csv"`, `Cache-Control: no-store`.
- `format=pdf` → `Content-Type: application/pdf`, `Content-Disposition: attachment`, valid `%PDF-` bytes generated with OpenPDF, `Cache-Control: no-store`.
- Invalid values: `format=xlsx` → `400 VALIDATION_ERROR` (field `format`); `from > to` → `400 VALIDATION_ERROR` (field `from`); unknown `ledger`/enum values → `400 VALIDATION_ERROR`.

### 10.3 Audit trail — `/api/v1/admin/audit-logs`

| Method | Path | Description |
|---|---|---|
| GET | `/` | Search `PageResponse<AuditLogResponse>` |
| GET | `/{id}` | Single entry (`404 AUDIT_LOG_NOT_FOUND`) |

Query params: `action` (valid `AuditAction` name, case-insensitive; unknown → `400 VALIDATION_ERROR`), `entityType`, `entityId`, `actor` (email contains), `from`, `to` (created date range, `from ≤ to`), `q` (free text over summary/actor/action/entity), `page`, `size`, `sort` (sortable: `createdAt`, `action`, `entityType`, `actorEmail`; default `createdAt,desc`).

`AuditLogResponse`: `id, actorUserId?, actorEmail?, action, entityType?, entityId?, summary, metadata?` (metadata is a JSON object with structured detail such as `{ "reason": "..." }` or settings `before -> after` values)`, ipAddress?, requestId?, createdAt`.

The audit resource is **read-only**: `POST`/`PUT`/`PATCH`/`DELETE` return `405`.

### 10.4 Settings

| Method | Path | Auth | Description |
|---|---|---|---|
| GET | `/api/v1/settings/public` | public | `{ organizationName, currencyCode, currencySymbol, dueSoonDays, dueReminderDays, supportEmail, statementFooter }` |
| GET | `/api/v1/admin/settings` | Admin | All 7 settings as `SettingItem[]` sorted by key: `{ key, value, description?, updatedBy?, updatedAt }` |
| PUT | `/api/v1/admin/settings` | Admin | Update all 7 settings atomically; returns the updated list; writes `SETTINGS_UPDATED` audit with before/after values |

`PUT` body:

```json
{
  "organizationName": "LendBridge Financial Services",
  "currencyCode": "INR",
  "currencySymbol": "INR",
  "dueSoonDays": 30,
  "dueReminderDays": 7,
  "supportEmail": "support@lendbridge.local",
  "statementFooter": "This statement is a system-generated record of financial transactions recorded in LendBridge. Actual movement of funds occurs outside the application."
}
```

Validation: `organizationName` required ≤ 150; `currencyCode` `^[A-Z]{3}$` (stored upper-case); `currencySymbol` required ≤ 8; `dueSoonDays` 1–180; `dueReminderDays` 1–60; `supportEmail` valid email ≤ 150; `statementFooter` required ≤ 500. Changes take effect immediately in dashboards, statements, reports and exports.

---

## 11. Quick cURL walkthrough

```bash
BASE=http://localhost:8080/api/v1        # this workspace: http://localhost:18080/api/v1
ORIGIN=http://localhost:5173             # this workspace: http://localhost:15173
JAR=cookies.txt

# 1) Admin login (web cookies + CSRF)
curl -s -c $JAR -H "Origin: $ORIGIN" -H "X-Client-Platform: web" \
     -H "Content-Type: application/json" \
     -d '{"email":"admin@lendbridge.local","password":"ChangeMe@2026!"}' \
     $BASE/auth/login

# CSRF value for unsafe calls
CSRF=$(awk '$6=="lb_csrf" {print $7}' $JAR)

# 2) Invite a provider
curl -s -b $JAR -c $JAR -H "Origin: $ORIGIN" -H "X-CSRF-Token: $CSRF" -H "Content-Type: application/json" \
     -d '{"name":"Asha Provider","email":"asha@example.com","role":"FUNDS_PROVIDER"}' \
     $BASE/admin/invitations

# 3) Preview + accept the invitation (anonymous)
curl -s "$BASE/auth/invitation?token=$INVITE_TOKEN"
curl -s -H "Content-Type: application/json" \
     -d "{\"token\":\"$INVITE_TOKEN\",\"password\":\"Member@2026!\"}" \
     $BASE/auth/accept-invitation

# 4) Create and post funds received
curl -s -b $JAR -c $JAR -H "Origin: $ORIGIN" -H "X-CSRF-Token: $CSRF" -H "Content-Type: application/json" \
     -d '{"providerUserId":2,"amountProvided":30000.00,"dateReceived":"2026-11-22","annualRate":0,"tenureMonths":3,"firstDueDate":"2026-12-27","calculationMethod":"REDUCING_BALANCE"}' \
     $BASE/admin/funds-received
curl -s -b $JAR -c $JAR -X POST -H "Origin: $ORIGIN" -H "X-CSRF-Token: $CSRF" $BASE/admin/funds-received/1/post

# 5) Record a payment (oldest-first allocation) and reverse it
curl -s -b $JAR -c $JAR -H "Origin: $ORIGIN" -H "X-CSRF-Token: $CSRF" -H "Content-Type: application/json" \
     -d '{"fundsReceivedId":1,"paymentDate":"2026-12-22","amount":4000.00,"method":"BANK_TRANSFER","reference":"UTR-1"}' \
     $BASE/admin/provider-payments
curl -s -b $JAR -c $JAR -H "Origin: $ORIGIN" -H "X-CSRF-Token: $CSRF" -H "Content-Type: application/json" \
     -d '{"paymentType":"PROVIDER","reason":"Entered against the wrong record"}' \
     $BASE/admin/payments/1/reverse

# 6) Reports and exports
curl -s -b $JAR "$BASE/admin/reports/overview?format=csv" -o overview.csv
curl -s -b $JAR "$BASE/admin/reports/outstanding?format=pdf" -o outstanding.pdf

# 7) Mobile login + bearer call (recipient)
curl -s -H "X-Client-Platform: mobile" -H "Content-Type: application/json" \
     -d '{"email":"ravi@example.com","password":"Member@2026!"}' $BASE/auth/login
curl -s -H "Authorization: Bearer $ACCESS_TOKEN" $BASE/recipient/dashboard
```

> **Rate limit note:** credential endpoints (`login`, `forgot-password`, `reset-password`, `accept-invitation`, `invitation` preview) are limited per client IP + path to `AUTH_RATE_LIMIT_PER_MINUTE` requests per minute (default 20; a handful in automated tests). Exceeding it returns `429 RATE_LIMIT_EXCEEDED` with a `Retry-After` header; wait for the window to roll over.

---

## 12. OpenAPI / Swagger

- OpenAPI 3 document: `GET /v3/api-docs` (grouped tags: Auth, Users, Admin - Users, Admin - Invitations, KYC, Admin - KYC, Funds Received, Funds Disbursed, Provider Payments, Recipient Payments, Payments Reversal, Admin - Due Schedules, Dashboards, Statements, Admin - Reports, Notifications, Admin - Audit, Settings).
- Swagger UI: `GET /swagger-ui/index.html` with a `bearerAuth` HTTP bearer security scheme registered for trying Bearer-authenticated calls.
- Both are public (no authentication) and excluded from rate limiting.
