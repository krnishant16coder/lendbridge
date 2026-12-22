# LendBridge — Business Rules

> This document is the authoritative description of the business rules implemented by the backend. Every rule listed here is enforced server-side; the React client only displays the results. Where a rule maps to a test, the test class is named so the behaviour can be verified. Companion documents: [ARCHITECTURE.md](ARCHITECTURE.md), [DATABASE_DESIGN.md](DATABASE_DESIGN.md), [API_DOCUMENTATION.md](API_DOCUMENTATION.md), [TESTING.md](TESTING.md).

---

## 1. Roles, accounts and onboarding

### 1.1 Roles

There are exactly three roles and no others: **`ADMIN`**, **`FUNDS_PROVIDER`**, **`FUNDS_RECIPIENT`**. Each user has one role.

- `ADMIN` manages users, invitations, KYC review, both ledgers' records and payments, reports, audit and settings.
- `FUNDS_PROVIDER` has a **provider account**: funds the organization has received from them (provider ledger). They see only their own records, schedule, payments and statement, and can submit their own KYC.
- `FUNDS_RECIPIENT` has a **recipient account**: funds the organization has disbursed to them (recipient ledger). They see only their own records, schedule, payments and statement, and can submit their own KYC.

### 1.2 Invitation-only registration

- **No public sign-up exists.** An account is created either by accepting an admin invitation or by the one-time bootstrap administrator on first start.
- An `ADMIN` creates an invitation with `{ name, email, role }`.
  - `name` required ≤ 150 chars; `email` valid, ≤ 255 chars, normalised to lower case; `role` must be a valid role.
  - If an account with that email already exists → `409 EMAIL_ALREADY_REGISTERED`.
  - If a `PENDING` invitation already exists for that email → `409 INVITATION_ALREADY_PENDING`. (Invitations that are `ACCEPTED`, `REVOKED` or `EXPIRED` do not block a new invitation.)
  - The invitation is valid for 72 hours by default (`INVITATION_EXPIRY_HOURS`) and is stored as `PENDING` with only the SHA-256 hash of its token. When email delivery is enabled the invitation link is emailed to the invitee; while email delivery is disabled (`MAIL_ENABLED=false`, development/test) the `inviteUrl` is returned in the API response to the creating admin instead.
  - Audit: `INVITATION_CREATED`. All other active admins receive an `INVITATION_SENT` notification.
- Preview (`GET /api/v1/auth/invitation?token=…`) returns name, **masked email**, role, expiry and status.
  - Missing token → `400 INVITATION_TOKEN_REQUIRED`.
  - Unknown token → `404 INVITATION_NOT_FOUND`.
  - Token exists but status is not `PENDING` or it has expired → `410 INVITATION_NOT_VALID`. An expired token is lazily marked `EXPIRED`.
- Accept (`POST /api/v1/auth/accept-invitation` with `{ token, password }`):
  - Token is validated with the same rules as preview (404 unknown, 410 expired/revoked/accepted).
  - The password must satisfy the password policy (see §1.4) → otherwise `400 VALIDATION_ERROR` with field `password`.
  - If a user with the invitation's email was created in the meantime → `409 EMAIL_ALREADY_REGISTERED`.
  - Creates an `ACTIVE` user with the invitation's name, email and role; marks the invitation `ACCEPTED` (`accepted_at`, `accepted_by_user_id`); returns `201` with the new `UserResponse`; writes audit `INVITATION_ACCEPTED`, sends a `WELCOME` notification to the new user and an `INVITATION_ACCEPTED` notification to the inviting admin.
- Revoke (`PATCH /api/v1/admin/invitations/{id}/revoke`): only `PENDING` invitations can be revoked → `422 INVITATION_NOT_PENDING` otherwise (including already expired). Revoking sets `REVOKED` (`revoked_at`, `revoked_by`), writes audit `INVITATION_REVOKED`.
- Expiry: the daily maintenance job marks `PENDING` invitations past `expires_at` as `EXPIRED`. Preview/accept also treat them as invalid immediately.

### 1.3 Users

- A user is identified by email (unique, case-insensitive, stored lower case) and has `fullName`, optional `phone`, `status` (`ACTIVE`/`INACTIVE`), role and KYC status.
- Self-service profile update (`PATCH /api/v1/users/me`): `fullName` required ≤ 150; `phone` optional, empty or 7–20 characters from digits, `+`, `-`, spaces and parentheses. Email and role are not self-editable. Audit: `USER_PROFILE_UPDATED`.
- Admin user directory (`GET /api/v1/admin/users`): filter by `role`, `status`, free-text `q` (name/email); returns `UserResponse` including derived `kycStatus`.
- Deactivate (`PATCH /api/v1/admin/users/{id}/deactivate`):
  - Admin cannot change their own status (activate or deactivate) → `422 CANNOT_MODIFY_SELF`.
  - If the target is already in the requested state the call is an idempotent no-op returning the current `UserResponse`.
  - The **last active administrator** cannot be deactivated → `422 LAST_ADMIN` ("At least one active administrator must remain.").
  - Sets `status = INACTIVE`, revokes all refresh tokens for the user, writes audit `USER_DEACTIVATED`. The user can no longer log in (`403 ACCOUNT_INACTIVE`), existing access tokens stop authenticating on the next request, and drafts can no longer be posted against them.
- Activate: if the user is inactive, sets `status = ACTIVE` and writes audit `USER_ACTIVATED`; otherwise no-op returning the current `UserResponse`.
- Users are never deleted.

### 1.4 Password policy

Applies to invitation acceptance, password reset and bootstrap admin creation:

1. Length 10–100 characters.
2. At least one uppercase letter (`A–Z`).
3. At least one lowercase letter (`a–z`).
4. At least one digit (`0–9`).
5. At least one special character (any character that is not a letter or digit).
6. No whitespace characters.

All violations are reported together as field errors for `password`.

### 1.5 Password reset

- `POST /api/v1/auth/forgot-password` `{ email }` **always** returns `202` with a neutral message. If the email belongs to an `ACTIVE` user, any previous unused reset tokens for that user are invalidated, a new 30-minute token (`PASSWORD_RESET_EXPIRY_MINUTES`) is stored hashed, audit `PASSWORD_RESET_REQUESTED` is written, and the reset link (`{APP_BASE_URL}/reset-password?token=…`) is emailed. Unknown or inactive accounts are silently ignored.
- `POST /api/v1/auth/reset-password` `{ token, password }`:
  - Unknown token → `400 INVALID_RESET_TOKEN`; already used → `400 INVALID_RESET_TOKEN`; expired → `400 RESET_TOKEN_EXPIRED`; inactive account → `403 ACCOUNT_INACTIVE`.
  - Password must satisfy policy (`400 VALIDATION_ERROR`).
  - Sets the new BCrypt hash, marks the token used, revokes **all** refresh tokens of the user, writes audit `PASSWORD_RESET_COMPLETED`, sends a confirmation email.

---

## 2. Ledger independence (hard rule)

LendBridge keeps two books that are **never linked, never merged and never netted**:

| | Provider ledger | Recipient ledger |
|---|---|---|
| Meaning | Funds **received** by the organization from a provider; repayments go back out to the provider | Funds **disbursed** by the organization to a recipient; collections come back in from the recipient |
| Counterparty | `FUNDS_PROVIDER` user (`provider_user_id`) | `FUNDS_RECIPIENT` user (`recipient_user_id`) |
| Record | `funds_received` (`FR-####`) | `funds_disbursed` (`FD-####`) |
| Schedule | `provider_due_schedules` | `recipient_due_schedules` |
| Payment | `provider_payments` (`PP-####`) | `recipient_payments` (`RP-####`) |
| Allocation | `provider_payment_allocations` | `recipient_payment_allocations` |

Rules:

1. A provider user can never be the counterparty of a funds-disbursed record, and a recipient user can never be the counterparty of a funds-received record. Draft creation rejects a user with the wrong role (`PROVIDER_INVALID` / `RECIPIENT_INVALID` → `422`).
2. No table, foreign key or business object links a provider-ledger row to a recipient-ledger row. Payments are always applied to installments of the **same** ledger.
3. Dashboards, reports and schedules present the two ledgers **side by side with separate totals**. There is no combined net balance, no "total receivable minus payable", no cross-ledger offset anywhere.
4. A provider only ever sees provider-ledger data (`/api/v1/provider/**`); a recipient only recipient-ledger data (`/api/v1/recipient/**`). Cross-portal access is `403`.
5. A single payment record can settle only one record in its own ledger; allocations are validated to belong to the same ledger's schedule table.

---

## 3. Reference numbers

Display references are **derived from numeric ids at read time**; they are never stored and never used as keys:

| Entity | Format | Example |
|---|---|---|
| Funds received | `FR-%06d` | `FR-000012` |
| Funds disbursed | `FD-%06d` | `FD-000003` |
| Provider payment | `PP-%06d` | `PP-000021` |
| Recipient payment | `RP-%06d` | `RP-000002` |

All API requests use numeric ids; references appear in responses, notifications, reports, statements and exports for readability.

---

## 4. Financial calculation and schedule generation

### 4.1 Inputs and validation

| Field | Rule |
|---|---|
| Principal (`amountProvided` / `amountDisbursed`) | `> 0`, `0.01` – `999,999,999,999.99`, at most 2 decimal places |
| Annual rate (`annualRate`) | `0` – `100` percent per annum, at most 4 decimal places; `0` allowed |
| Tenure (`tenureMonths`) | integer `1` – `600` |
| First due date (`firstDueDate`) | required date; due date of installment 1 |
| Start date (`dateReceived` / `disbursementDate`) | required date; **not in the future** (UTC today) |
| Calculation method | required; only `REDUCING_BALANCE` is supported (`CALCULATION_METHOD_UNSUPPORTED` / validation error otherwise) |
| Remarks | optional ≤ 500 |

### 4.2 Reducing-balance EMI formula

All arithmetic uses `BigDecimal` with `MathContext.DECIMAL128` (34 significant digits) for intermediate values and `HALF_UP` rounding to 2 decimals for money:

```
monthly rate  r = annualRatePercent / 12 / 100
EMI           = P · r · (1 + r)^n / ((1 + r)^n − 1)       (rounded HALF_UP to 2 dp)
```

Zero-rate case (`annualRate = 0`): `EMI = round(P / n, 2)` and every interest component is `0.00`.

### 4.3 Installment construction

For each installment `i = 1 … n` with `opening` principal:

- `interest_i = round(opening × r, 2)` (`0.00` for zero rate).
- For `i < n`: `principal_i = EMI − interest_i`. If this is ≤ 0 the schedule cannot be generated (`EMI is too small to cover accrued interest`); if it exceeds `opening` it is capped at `opening`.
- For `i = n` (final installment): `principal_n = opening` — the final installment absorbs **all** rounding differences.
- `scheduled_i = principal_i + interest_i`.
- `closing_i = opening − principal_i`; the final `closing_n` is exactly `0.00`.

Consequences (verified by `FinancialCalculatorTest`, 10 tests):

- `Σ principal_i = P` exactly.
- `Σ scheduled_i = P + Σ interest_i`.
- `closing_n = 0.00`.
- Installments `1 … n−1` all have `scheduled_i = EMI`; the final installment may differ by a few paise.

### 4.4 Worked example — ₹1,00,000 at 12 % p.a. for 12 months

`r = 0.01`, `(1.01)^12 = 1.126825030…`, `EMI = 8884.88`.

| # | Opening | Interest | Principal | Scheduled | Closing |
|---:|---:|---:|---:|---:|---:|
| 1 | 100,000.00 | 1,000.00 | 7,884.88 | 8,884.88 | 92,115.12 |
| 2 | 92,115.12 | 921.15 | 7,963.73 | 8,884.88 | 84,151.39 |
| 3 | 84,151.39 | 841.51 | 8,043.37 | 8,884.88 | 76,108.02 |
| … | … | … | … | 8,884.88 | … |
| 11 | 17,506.69 | 175.07 | 8,709.81 | 8,884.88 | 8,796.88 |
| 12 | 8,796.88 | 87.97 | 8,796.88 | **8,884.85** | 0.00 |

Total scheduled = `11 × 8884.88 + 8884.85 = 106,618.53`; total principal = `100,000.00`; final closing principal = `0.00`. The final installment is 3 paise lower than the regular EMI because of HALF_UP rounding in earlier periods.

### 4.5 Zero-rate example — ₹10,000 for 3 months

`EMI = round(10000 / 3, 2) = 3333.33`. Installments 1 and 2 are `3333.33` principal + `0.00` interest; installment 3 is `3333.34` principal + `0.00` interest (final adjustment). `Σ scheduled = 10,000.00`.

### 4.6 Single-installment tenure (`n = 1`)

The single installment has `principal = P`, `interest = round(P × r, 2)`, `scheduled = P + interest`, `closing = 0.00`.

### 4.7 Due-date rules (`ScheduleDates`, 7 tests)

- Installment 1 due date = `firstDueDate`.
- Installment `i` due date = same day-of-month `i − 1` months later, **clamped** to the last day of a shorter month (e.g. 31 Jan → 28/29 Feb → 31 Mar → 30 Apr).
- **Month-end consistency:** if `firstDueDate` is the last day of its month, every installment falls on the **last day** of its month (e.g. 28 Feb 2026 → 31 Mar → 30 Apr → 31 May; 29 Feb 2024 → 31 Mar → 30 Apr).
- Leap years are handled by `YearMonth.lengthOfMonth()`.

### 4.8 When schedules are generated

- Creating a draft does **not** generate installments; a draft has an empty `schedule` and zero totals.
- Posting (`POST …/post`) generates and persists `tenureMonths` rows in one transaction with `schedule_version = 1`, then sets the record `ACTIVE`.

---

## 5. Financial record lifecycle

Both `funds_received` and `funds_disbursed` follow the same state machine:

```
            post                  all installments paid
  DRAFT ─────────────► ACTIVE ──────────────────────────► COMPLETED
    │                    ▲                                     │
    │ cancel             └──── payment reversed ───────────────┘
    ▼
 CANCELLED
```

| State | Allowed operations |
|---|---|
| `DRAFT` | Update (`PUT`), Post (`POST …/post`), Cancel (`POST …/cancel`). No payments allowed. Not visible in portals or schedules. |
| `ACTIVE` | Record payments and reverse payments. **Immutable terms and schedule** — `PUT` → `422 RECORD_NOT_EDITABLE`; a second `post` → `422 RECORD_NOT_EDITABLE`; `cancel` → `422 RECORD_NOT_CANCELLABLE`. |
| `COMPLETED` | Terminal except reversal. New payments → `422 RECORD_COMPLETED`; `PUT`/`post` → `422 RECORD_NOT_EDITABLE`; `cancel` → `422 RECORD_NOT_CANCELLABLE`. A reversal that leaves any installment unpaid reopens the record to `ACTIVE`. |
| `CANCELLED` | Terminal. No payments (`422 RECORD_NOT_ACTIVE`), not editable/cancellable, hidden from portals. |

### 5.1 Create draft

- Counterparty user must exist with the matching role (`FUNDS_PROVIDER` for funds received, `FUNDS_RECIPIENT` for funds disbursed) and be `ACTIVE` → otherwise `422` (`PROVIDER_INVALID` / `PROVIDER_INACTIVE` / `RECIPIENT_INVALID` / `RECIPIENT_INACTIVE`).
- Field validation per §4.1. `createdBy` = current admin; status = `DRAFT`.
- Audit: `FUNDS_RECEIVED_CREATED` / `FUNDS_DISBURSED_CREATED`. No notification yet.

### 5.2 Update draft

- Only `DRAFT` (`422 RECORD_NOT_EDITABLE`). Same validation as create. The edit is recorded in the audit trail as `FUNDS_RECEIVED_CREATED` / `FUNDS_DISBURSED_CREATED` with summary "Updated draft …"; the posted terms are whatever the draft holds at posting time.

### 5.3 Post draft (`DRAFT → ACTIVE`)

- Only `DRAFT` (`422 RECORD_NOT_EDITABLE` if already `ACTIVE`/`COMPLETED`/`CANCELLED`).
- Counterparty is re-validated at posting time and must still be `ACTIVE` with the matching role (`PROVIDER_INVALID` / `PROVIDER_INACTIVE` / `RECIPIENT_INVALID` / `RECIPIENT_INACTIVE`).
- Generates the schedule per §4, sets `postedBy`, `postedAt`, status `ACTIVE`.
- Audit: `FUNDS_RECEIVED_POSTED` / `FUNDS_DISBURSED_POSTED`.
- Notification to the counterparty: `FINANCIAL_RECORD_ACTIVATED` (in-app + email if enabled).
- KYC approval is **not** a prerequisite for posting.

### 5.4 Cancel draft (`DRAFT → CANCELLED`)

- Only `DRAFT` (`422 RECORD_NOT_CANCELLABLE` otherwise). Sets `cancelledBy`, `cancelledAt`, status `CANCELLED`. Audit: `FUNDS_RECEIVED_CANCELLED` / `FUNDS_DISBURSED_CANCELLED`.

### 5.5 Totals

Record totals are always computed from the generated installments and never stored separately:

- `totalScheduledAmount = Σ scheduled_amount`
- `totalPaidAmount = Σ paid_amount`
- `outstandingAmount = totalScheduledAmount − totalPaidAmount = Σ remaining_amount`

For drafts and cancelled records these totals are `0.00` and `schedule` is empty.

---

## 6. Installment status rules (`SchedulePaymentStatus`, 6 tests)

Status is derived from the installment's scheduled amount, paid amount, due date and **today's UTC date** (`Times.today()`), evaluated in this priority order:

| Priority | Condition | Status |
|---:|---|---|
| 1 | `scheduled − paid ≤ 0` (fully settled, even if paid late) | `PAID` |
| 2 | `dueDate < today` (and not fully paid) | `OVERDUE` |
| 3 | `paid > 0` (and not yet overdue) | `PARTIALLY_PAID` |
| 4 | `dueDate == today` | `DUE` |
| 5 | otherwise (`dueDate > today`, nothing paid) | `UPCOMING` |

Notes:

- An installment that is both partially paid and past due is `OVERDUE` (priority 2 beats 3), while `paidAmount`/`remainingAmount` continue to show the partial payment.
- An installment paid in full before or on its due date is `PAID`; there is no separate "paid early" state.
- Status is recalculated for every touched installment inside each payment/reversal transaction, and refreshed for all installments of both ledgers by the daily maintenance job so that time passing turns `UPCOMING → DUE → OVERDUE` even without money movement.
- `daysOverdue` (where exposed in DTOs) is `max(0, today − dueDate)` for unpaid rows.

---

## 7. Payments (`AllocationEngine`, 8 tests)

### 7.1 Recording a payment

Request fields: parent record id (`fundsReceivedId` / `fundsDisbursedId`), `paymentDate`, `amount`, `method`, optional `reference` (≤ 100), optional `remarks` (≤ 500).

Validation and rules:

1. Parent record must exist (`404 …_NOT_FOUND`). It must be `ACTIVE`:
   - `COMPLETED` → `422 RECORD_COMPLETED`.
   - Any other status → `422 RECORD_NOT_ACTIVE`.
2. `paymentDate` required, **not in the future** (UTC today).
3. `amount` required, `0.01 – 999,999,999,999.99`, at most 2 decimal places.
4. `method` required, one of `BANK_TRANSFER`, `UPI`, `CHEQUE`, `CASH`, `OTHER`.
5. The payment is posted under a **pessimistic write lock** on the parent record (`SELECT … FOR UPDATE`) so concurrent payments cannot over-allocate.
6. The installment rows are loaded oldest-first by `installment_number` (equivalently due date, since dates increase with installment number). `AllocationEngine.allocate(amount, targets)` fills each unpaid installment's `remaining_amount` in order until the payment amount is exhausted:
   - **Partial payment** — the payment is smaller than the oldest unpaid installment → the whole amount is allocated to that installment; it becomes `PARTIALLY_PAID` (or stays `OVERDUE` if past due).
   - **Multi-installment payment** — the amount spans several installments; each is filled up to its remaining amount and the remainder flows to the next.
   - **Early payment** — paying before due date is allowed, including prepaying future installments; no rebate or interest recalculation is applied (the schedule is fixed at posting).
   - **Overpayment** — if an amount remains after all installments are filled, the whole transaction is rolled back and `422 PAYMENT_EXCEEDS_OUTSTANDING` is returned with the current outstanding in the message. Nothing is partially applied.
7. Each touched installment gets `paid_amount += allocation`, `remaining_amount = scheduled − paid`, and a recomputed `payment_status`.
8. A payment may produce one allocation row per touched installment (`payment_id`, `schedule_id`, `installment_number`, `amount_allocated`, `reversed = 0`).
9. If after allocation **every** installment of the record is fully paid, the record transitions `ACTIVE → COMPLETED` in the same transaction.
10. Audit: `PROVIDER_PAYMENT_RECORDED` / `RECIPIENT_PAYMENT_RECORDED` (summary includes reference and amount, metadata includes the allocation breakdown).
11. Notification to the counterparty account holder: `PAYMENT_RECORDED` (in-app + email if enabled).
12. Response `201` contains the payment with its `systemReference` (`PP-` / `RP-`), status `POSTED` and allocation list.

### 7.2 Payment immutability

There is **no update and no delete** endpoint for payments. A posted payment (`POSTED`) can only be reversed. Requests to `PUT`/`PATCH`/`DELETE /api/v1/admin/provider-payments/{id}` or `/recipient-payments/{id}` are not mapped and return `405 METHOD_NOT_ALLOWED`.

### 7.3 Reversing a payment

Request: `reason` required, non-blank, ≤ 500 chars. Three routes are equivalent:

- `POST /api/v1/admin/payments/{id}/reverse` with `{ "paymentType": "PROVIDER" | "RECIPIENT", "reason": "…" }` (unified).
- `POST /api/v1/admin/provider-payments/{id}/reverse` with `{ "reason": "…" }`.
- `POST /api/v1/admin/recipient-payments/{id}/reverse` with `{ "reason": "…" }`.

Rules:

1. Payment must exist in the selected ledger (`404 PROVIDER_PAYMENT_NOT_FOUND` / `RECIPIENT_PAYMENT_NOT_FOUND`).
2. Payment must currently be `POSTED`; a second reversal → `422 PAYMENT_ALREADY_REVERSED`.
3. Executed in one transaction under the parent record's pessimistic lock:
   - Payment status → `REVERSED`, `reversed_by` = admin, `reversed_at` = now, `reversal_reason` = reason.
   - Each allocation row of that payment → `reversed = 1`, `reversed_at = now`.
   - Each affected installment is **recomputed from the remaining non-reversed allocations of all other payments** for that installment: `paid_amount = Σ amount_allocated WHERE reversed = 0`, `remaining_amount = scheduled_amount − paid_amount`, `payment_status` re-derived (§6). Reversing one payment never erases another payment's allocation on the same installment.
   - If the parent record was `COMPLETED` and any installment now has `remaining_amount > 0`, it reopens to `ACTIVE`.
   - Audit: `PAYMENT_REVERSED` with the reason and payment/reference/amount in metadata.
   - Notification to the counterparty: `PAYMENT_REVERSED`.
4. Response `200` is the payment in `REVERSED` state including `reversedByName`, `reversedAt`, `reversalReason` and allocations flagged `reversed: true`.
5. Reversal does not delete anything; the payment and its allocation rows remain in history and appear as `REVERSED` in lists, reports and statements (and are excluded from paid totals).

### 7.4 Worked allocation example

A zero-rate ₹30,000 / 3-month record has installments of ₹10,000 each.

| Event | Inst 1 (paid / remaining / status) | Inst 2 | Inst 3 | Record |
|---|---|---|---|---|
| Posted | 0 / 10,000 / UPCOMING (or DUE/OVERDUE) | 0 / 10,000 / UPCOMING | 0 / 10,000 / UPCOMING | ACTIVE |
| Payment 4,000 | 4,000 / 6,000 / PARTIALLY_PAID | 0 / 10,000 / UPCOMING | 0 / 10,000 / UPCOMING | ACTIVE |
| Payment 26,000.01 | rejected `422 PAYMENT_EXCEEDS_OUTSTANDING` (outstanding 26,000.00) | | | unchanged |
| Payment 18,000 | 10,000 / 0 / PAID | 10,000 / 0 / PAID | 2,000 / 8,000 / PARTIALLY_PAID | ACTIVE |
| Payment 8,000 | PAID | PAID | 10,000 / 0 / PAID | COMPLETED |
| Reverse the 8,000 payment | PAID | PAID | 2,000 / 8,000 / PARTIALLY_PAID (due-date rules apply) | ACTIVE (reopened) |
| Reverse the 4,000 payment | 6,000 / 4,000 / PARTIALLY_PAID (covered by the remaining 6,000 of the 18,000 payment) | PAID | 2,000 / 8,000 | ACTIVE |

---

## 8. KYC

- Available only to `FUNDS_PROVIDER` and `FUNDS_RECIPIENT`. An `ADMIN` submitting KYC receives `403 KYC_NOT_APPLICABLE`.
- One KYC case per user. `GET /api/v1/kyc/me` returns the case or a `NOT_SUBMITTED` placeholder.
- Submission (`POST /api/v1/kyc/me`, multipart):
  - `fullName` required ≤ 150; `dateOfBirth` required, in the past, and the applicant must be **at least 18 years old** as of UTC today (`field error dateOfBirth`); `phone` required, 7–20 characters from digits `+ ( ) -` and spaces; `address` required ≤ 500; `idDocumentType` required ∈ `{AADHAAR, PAN, PASSPORT, DRIVING_LICENSE, VOTER_ID}`; `idDocumentNumber` required ≤ 60.
  - Documents: at least **1** file on first submission; each file PDF/PNG/JPEG up to **5 MB**; **at most 5 documents in total** for the case including previously uploaded ones; file content must match the declared type via magic bytes. Violations → `400 VALIDATION_ERROR` on `documents`.
  - Status becomes `PENDING` (from none, `REJECTED`, or resubmission of a `PENDING` case); `submitted_at` updated; a `SUBMITTED` review-history row is appended on every submission.
  - An `APPROVED` case cannot be resubmitted → `422 KYC_ALREADY_APPROVED`.
  - Audit `KYC_SUBMITTED`; a `KYC_SUBMITTED` notification is sent to the admins (excluding the submitting user), who also see the case in the pending queue. The applicant is not notified about their own submission.
- Admin review:
  - Approve (`PATCH /api/v1/admin/kyc/{id}/approve`) or reject (`PATCH /api/v1/admin/kyc/{id}/reject` with required `reason` ≤ 500): only allowed while `PENDING` → otherwise `422 KYC_NOT_PENDING`.
  - Records `reviewedBy`, `reviewedAt`, rejection reason (cleared on approval/resubmission as appropriate), appends `APPROVED`/`REJECTED` to `kyc_reviews`.
  - Audit `KYC_APPROVED` / `KYC_REJECTED`; notification to the account holder `KYC_APPROVED` / `KYC_REJECTED` (with the reason).
- Statuses: `NOT_SUBMITTED`, `PENDING`, `APPROVED`, `REJECTED`. KYC status is surfaced on the user profile, admin user list and portals, but **does not block** record creation, posting, payment recording or portal access.

---

## 9. Notifications

- In-app notification rows belong to one user (`user_id`) and carry `type`, `title`, `message`, optional `entityType`/`entityId` and read state (`read_at`).
- Types: `INVITATION_SENT`, `INVITATION_ACCEPTED`, `WELCOME`, `KYC_SUBMITTED`, `KYC_APPROVED`, `KYC_REJECTED`, `FINANCIAL_RECORD_ACTIVATED`, `UPCOMING_DUE`, `PAYMENT_RECORDED`, `PAYMENT_REVERSED`.
- Events raised in-app:
  - `INVITATION_SENT` to active admins other than the inviter when an invitation is created;
  - `INVITATION_ACCEPTED` to the inviting admin and `WELCOME` to the new account when an invitation is accepted;
  - `KYC_SUBMITTED` to admins other than the submitter on submission/resubmission; `KYC_APPROVED` / `KYC_REJECTED` (including the rejection reason) to the applicant on review;
  - `FINANCIAL_RECORD_ACTIVATED` to the counterparty when a draft is posted;
  - `PAYMENT_RECORDED` / `PAYMENT_REVERSED` to the counterparty when a payment is recorded or reversed;
  - `UPCOMING_DUE` to the counterparty from the due-reminder job.
- Deduplication: a notification may carry a `dedupe_key`, unique per user. Due reminders use `due:{PROVIDER|RECIPIENT}:{scheduleId}:{installmentNumber}` so each installment produces at most one reminder per user for its lifetime.
- API (`/api/v1/notifications`): list own notifications (paged, optional `unreadOnly`), unread count, mark one read (only own → `404` otherwise), mark all read. Notifications are never deleted via API.
- Email: when `MAIL_ENABLED=true`, each notification event also sends a plain-text email via SMTP. When `false` (default in dev/test), email is suppressed, logged at INFO, and never fails the business transaction. Invitation creation returns `inviteUrl` in the API response only while mail delivery is disabled.

---

## 10. Scheduled jobs

Controlled by `SCHEDULING_ENABLED` (default `true`; `false` in tests, where the job methods are invoked directly). All dates use UTC.

| Job | Default cron | Rules |
|---|---|---|
| Daily maintenance (`dailyMaintenance`) | `0 5 0 * * *` (00:05 UTC) | 1) Every `PENDING` invitation with `expires_at < now` → `EXPIRED`. 2) Recompute and persist `payment_status` of every installment in both ledgers using today's UTC date per §6. |
| Due reminders (`dueReminders`) | `0 0 8 * * *` (08:00 UTC) | For each ledger, find installments of `ACTIVE` records with `remaining_amount > 0` and `due_date` between today and `today + due_reminder_days` inclusive (default 7, from the `due_reminder_days` setting). Create one `UPCOMING_DUE` in-app notification (+ email) per account holder per installment with dedupe key `due:{ledger}:{scheduleId}:{installmentNumber}`; the title is "Installment due today" when the due date is today, otherwise "Upcoming installment due". Due reminders are only created for these near-due installments; installments that become overdue later are picked up by dashboards/reports via derived status, not by an additional reminder for the same installment. |

`AuthRateLimiter.evictStaleEntries()` runs on a fixed 5-minute delay independently of the scheduling switch to keep its in-memory windows bounded.

---

## 11. Settings

Seven live settings, editable by admins and applied immediately on the next request/export (no restart):

| Key | API field | Default | Validation |
|---|---|---|---|
| `organization.name` | `organizationName` | `LendBridge Financial Services` | required, ≤ 150 |
| `currency.code` | `currencyCode` | `INR` | `^[A-Z]{3}$` (stored upper case) |
| `currency.symbol` | `currencySymbol` | `INR` | required, ≤ 8; `INR` is rendered with the Rupee symbol `₹` in display/PDF text and `Rs.` in CSV |
| `due_soon_days` | `dueSoonDays` | `30` | integer 1–180 — window for "due soon" buckets on dashboards |
| `due_reminder_days` | `dueReminderDays` | `7` | integer 1–60 — window for the due-reminder job |
| `support.email` | `supportEmail` | `support@lendbridge.local` | valid email, ≤ 150 |
| `statement.footer` | `statementFooter` | "This statement is a system-generated record of financial transactions recorded in LendBridge. Actual movement of funds occurs outside the application." | required, ≤ 500 |

- `PUT /api/v1/admin/settings` updates all seven atomically, writes audit `SETTINGS_UPDATED` with a before/after comparison in metadata, and returns the updated list.
- `GET /api/v1/settings/public` exposes the non-sensitive display values to anonymous visitors (used by login/public pages).
- Settings are read through `SettingsService` with fallback to the defaults above if a row is missing.

---

## 12. Dashboards, schedules, reports and statements

### 12.1 Definitions

- **Total principal posted** — sum of `amount_provided` / `amount_disbursed` over `ACTIVE` + `COMPLETED` records (per ledger, or per account).
- **Total paid** — sum of `amount` over `POSTED` payments (reversed payments excluded).
- **Outstanding** — Σ `remaining_amount` over unpaid installments; split where shown into principal outstanding (Σ remaining principal component) and accrued outstanding (Σ remaining interest component).
- **Overdue amount / count** — unpaid installments with `due_date < today`; amount = Σ `remaining_amount`.
- **Due soon amount / count** — unpaid installments with `today ≤ due_date ≤ today + due_soon_days`.
- **Next due** — earliest unpaid installment with `due_date ≥ today`.

### 12.2 Admin dashboard

Shows both ledgers as **separate** `LedgerStats` objects (never summed together), user counts, 12 monthly flow points (`fundsReceived`, `fundsDisbursed`, `providerPayments`, `recipientPayments` per month — four independent series), up to 8 upcoming dues, 8 overdue installments, 8 recent payments and 8 recent audit entries across both ledgers; each cross-ledger row carries a `ledger` tag.

### 12.3 Portal dashboards

Scoped to the caller's own account in the caller's ledger: totals, overdue/due-soon, next due, last-30-days paid, 6-month paid trend, upcoming dues (6) and recent payments (5). Portal lists (`funds`, `disbursements`) show only `ACTIVE` and `COMPLETED` records; a detail request for a record not owned by the caller (or still a draft) returns `404`.

### 12.4 Admin schedules

`GET /api/v1/admin/schedules` lists installments from **both** ledgers with a `ledger` tag, filters `ledger`, `status`, `from`, `to`, `q`, and paginates/sorts. It never aggregates the two ledgers into one figure.

### 12.5 Reports (admin, 12)

| Report | Scope / filters | Notes |
|---|---|---|
| `overview` | `from`, `to` | Independent provider/recipient ledger summaries side by side (never netted). |
| `collections` | `from`, `to`, `status` | Payments from both ledgers with `ledger` column. |
| `outstanding` | `ledger` (optional) | Outstanding per posted record; optional ledger filter. |
| `overdue` | `ledger` (optional) | Overdue installments. |
| `funds-received` | `from`, `to`, `status` | Provider ledger register filtered by `dateReceived`. |
| `funds-disbursed` | `from`, `to`, `status` | Recipient ledger register by `disbursementDate`. |
| `provider-payments` | `from`, `to`, `status` | Payments by `paymentDate`. |
| `recipient-payments` | `from`, `to`, `status` | Payments by `paymentDate`. |
| `due-schedules` | `ledger`, `status`, `from`, `to` | Installment listing. |
| `users` | `role`, `status` | User directory with KYC status. |
| `kyc` | `status` | KYC submissions; identity numbers **masked**. |
| `audit` | `from`, `to`, `action`, `entityType`, `actor` | Most recent 5,000 matching audit entries. |

- Date filters apply to the record's natural business date (received/disbursed/payment/audit-created date); `from > to` → `400 VALIDATION_ERROR` on `from`.
- Formats: `json` (default; structured `ReportResponse` with `summary`, `columns`, `rows`), `csv` (RFC-4180 quoting/escaping, UTF-8, attachment), `pdf` (OpenPDF, attachment). Unknown format → `400 VALIDATION_ERROR` on `format`.
- Reports are read-only snapshots; generating one writes no audit entry.

### 12.6 Statements (provider/recipient)

- Only the authenticated provider (provider statement) or recipient (recipient statement) can call them; admins receive `403`.
- Period: `from` defaults to the first day of the current month, `to` defaults to today (UTC); `from > to` → `400 VALIDATION_ERROR`.
- The statement covers only the caller's own ledger and account:
  - **Opening outstanding** = Σ `totalScheduledAmount` of the caller's own posted records whose start date (`dateReceived` / `disbursementDate`) is on or before `from − 1 day`, minus Σ `POSTED` payments dated on or before `from − 1 day` (floored at zero).
  - **Principal posted in period** = Σ principal of records started within `[from, to]`; `principalPostedInception` is the Σ principal of all own posted records.
  - **Payments in period** = payments with `payment_date` in `[from, to]`; `POSTED` payments are summed into `paymentsInPeriod`/`paymentsInPeriodCount`, while `REVERSED` payments are listed with status `REVERSED` (and their reversal details in exports) but excluded from totals.
  - **Closing outstanding** = Σ `totalScheduledAmount` of records started on or before `to`, minus Σ `POSTED` payments dated on or before `to` (floored at zero).
  - Also included: `records`, `openInstallments` (all unpaid installments of the account with derived status and `daysOverdue`), current overdue/due-soon totals and counts, next due, active/completed counts, `statementFooter`, organization name, currency, support email.
- A statement can be requested for any period (`from`/`to` may be in the future or the past); values are computed from the records and posted payments that existed at request time.
- Format `json | csv | pdf`; exports are attachments with `Cache-Control: no-store`.
- The statement footer explicitly states the document is a **system-generated record** and that actual movement of funds occurs outside the application.

### 12.7 Audit trail

- Every action listed in [SECURITY.md §7](SECURITY.md#7-audit-logging) is recorded append-only with actor, action, entity, summary, metadata, IP and request id.
- Read-only API (`GET /api/v1/admin/audit-logs`, `GET /api/v1/admin/audit-logs/{id}`); writes return `405`.
- The `audit` report is a bulk extract (most recent 5,000 entries matching filters).

---

## 13. Time, dates and currency

- All timestamps are stored and returned in **UTC** without offset (`LocalDateTime`, ISO-8601). Business "today" is `Times.today()` (UTC) and is used for not-in-the-future validations, overdue/due/upcoming status, KYC age check, and reminder windows. Clients in other time zones see UTC-based day boundaries.
- Money is stored as `DECIMAL(19,2)` / `BigDecimal`; all rounding is `HALF_UP` to 2 decimal places. The frontend never computes or re-rounds monetary values — it displays server-provided numbers with locale grouping.
- Display currency symbol comes from the `currency.symbol` setting (`INR` maps to `₹` in HTML/PDF-style text and `Rs.` in CSV exports).

---

## 14. Rule-to-code-and-test map

| Rule | Implementation | Verification |
|---|---|---|
| EMI formula, rounding, final-installment adjustment, zero rate | `finance/FinancialCalculator` | `FinancialCalculatorTest` (10) |
| Month-end due-date consistency and clamping | `finance/ScheduleDates` | `ScheduleDatesTest` (7) |
| Oldest-first allocation, partial/multi/early/over-allocate rejection | `finance/AllocationEngine` | `AllocationEngineTest` (8) |
| Installment status derivation | `finance/SchedulePaymentStatus` | `SchedulePaymentStatusTest` (6) |
| Password policy | `auth/PasswordPolicy` | `PasswordPolicyTest` (6) |
| Ledger separation, draft/post/cancel lifecycle, overpayment rejection | `fundsreceived`, `fundsdisbursed`, `providerpayment`, `recipientpayment` | `FundsLedgerIntegrationTest`, `PaymentsIntegrationTest`, live smoke |
| Reversal restoring balances and reopening completed records | payment services | `PaymentsIntegrationTest`, live smoke |
| Auth, cookies, CSRF, mobile tokens, refresh rotation/reuse, invitations, reset, deactivation | `auth`, `security`, `user`, `invitation` | `AuthAndSecurityIntegrationTest` (9) |
| KYC validation, file type checks, review, document download audit | `kyc` | `KycIntegrationTest`, live smoke |
| Notifications, audit read-only, settings, scheduled jobs, reports, statements | `notification`, `audit`, `settings`, `job`, `report`, `dashboard`, `schedule` | `NotificationsAuditSettingsJobsIntegrationTest` (5), `DashboardReportsStatementsIntegrationTest` (3), `ReportExporterTest` (10), live smoke |
