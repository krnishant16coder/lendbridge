# LendBridge — Manual Walkthrough (Admin, Provider, Recipient)

A step-by-step script for exercising the whole web application by hand: invitations, KYC review, both independent ledgers, EMI schedules, payments, reversals, statements, reports, audit logs, settings and notifications.

> **Live URLs used in this workspace:** web `http://localhost:15173`, API `http://localhost:18080/api/v1`, Swagger `http://localhost:18080/swagger-ui/index.html`.
> On default `.env.example` ports use `5173` / `8080` instead.
>
> **Bootstrap admin:** `admin@lendbridge.local` / `ChangeMe@2026!` (local development only).

## Before you start — two fixes to verify

1. **Admin KYC display:** sign in as an administrator and open **My profile** from the avatar menu at the top right (providers/recipients also have **Profile** in the sidebar). The KYC tile should read **“Not applicable for administrators”** — never “Not Submitted”. Administrators are reviewers, not KYC applicants; the `/kyc` route sends admins to `/forbidden`, the avatar menu hides *KYC verification* for admins, and `POST /api/v1/kyc/me` is rejected with `403 KYC_NOT_APPLICABLE`.
2. **Logout confirmation:** at the bottom of the left sidebar click **Logout** (text button). A **“Logout?”** dialog opens; **Stay signed in** keeps the session, **Logout** in the dialog signs out and returns to `/login`. The avatar menu’s **Logout** item opens the same confirmation.

## Roles and the ledger rule

| Role | What they can do |
|---|---|
| **ADMIN** | Invite users, review KYC, create/post/cancel funds records, record/reverse payments, view both ledgers, reports, audit and settings. |
| **FUNDS_PROVIDER** | Read-only view of their own **provider ledger** (funds received, due schedule, payments received, statement) and own KYC/profile/notifications. |
| **FUNDS_RECIPIENT** | Read-only view of their own **recipient ledger** (funds disbursed, due schedule, payments made, statement) and own KYC/profile/notifications. |

The provider and recipient ledgers are **independent**: no provider is linked to a recipient, and balances are never netted.

## Suggested test data

Use **today** as the start/payment date and **today + 7 days** as the first due date. Amounts below are chosen to make the expected numbers easy to check.

| Ledger | Principal | Annual rate | Tenure | First due | Expected schedule |
|---|---:|---:|---:|---|---|
| Provider — Funds received | 30,000.00 | 0% | 3 months | today + 7 days | 3 × 10,000.00 = 30,000.00 |
| Recipient — Funds disbursed | 20,000.00 | 12% | 2 months | today + 7 days | 2 × 10,150.25 = 20,300.50 |

When using the example dates 23 Dec 2026 → first due 30 Dec 2026, the provider installments fall on 30 Dec 2026, 30 Jan 2027 and 28 Feb 2027; the recipient installments fall on 30 Dec 2026 and 30 Jan 2027.

### Sample invitation passwords and KYC details

- Password for walkthrough accounts (must meet policy): `Walkthrough@2026!` — at least 10 characters, upper + lower + digit + special, no spaces.
- KYC sample details: name as on ID `Walkthrough Provider Legal Name` (or recipient), date of birth `1990-05-14`, phone `+91 98765 43210`, ID type `Passport`, ID number `P9988776`, address `12 Walkthrough Street, Pune 411001`.
- KYC document: upload any one small **PDF, PNG or JPEG** (≤ 5 MB; up to 5 documents). Use a dummy file rather than a real identity document. For example the generated helper `walkthrough-dummy-id.pdf` in the session temp folder (`C:\Users\prash\AppData\Local\Temp\opencode\lendbridge-walkthrough\walkthrough-dummy-id.pdf`).

---

## Part 1 — Admin invites a Funds Provider

1. Sign in as `admin@lendbridge.local`.
2. Sidebar → **Invitations** → **New invitation**.
3. Fill **Full name** (e.g. `Walkthrough Provider`), **Email address** (e.g. `walkthrough.provider@lendbridge.local`), **Role** = **Funds Provider** → **Create invitation**.
4. With `MAIL_ENABLED=false`, an **“Invitation ready for …”** card shows the single-use link (`/accept-invitation?token=…`) valid for 72 hours. Click **Copy link**; the same link is available from the table’s **Copy link** action while the invitation is `PENDING`.
5. Optional: test **Revoke** on a spare invitation and confirm the link then fails; use the status filter/search on the list.

> **Pre-created for this workspace:** two fresh `PENDING` invitations already exist for `Walkthrough Provider` (`walkthrough.provider@lendbridge.local`) and `Walkthrough Recipient` (`walkthrough.recipient@lendbridge.local`). Use the links supplied in the chat, or create your own as above.
>
> **Rate limit:** login and invitation endpoints allow 20 requests per minute per IP and path. If a login attempt returns `429 RATE_LIMIT_EXCEEDED`, wait about 60 seconds before retrying rather than clicking repeatedly.

## Part 2 — Provider accepts the invitation and signs in

1. Open the invitation link in a new private/incognito window (so the admin session is not replaced).
2. Check the preview: name, **Funds Provider** badge, masked email and expiry.
3. Create a password (`Walkthrough@2026!`), confirm it, click **Create account** → **Your account is ready**.
4. Click **Sign in to your account** and log in with the provider email and password. You land on `/provider` — the **Provider Dashboard**.

> Invitation links are single-use. Opening an accepted, revoked or expired link shows “Invitation expired or already used”.

## Part 3 — Provider submits KYC, admin reviews it

1. As the provider: sidebar → **KYC Verification** (or **Go to KYC** from the dashboard alert).
2. Fill all required fields (see sample details above) and attach the dummy PDF, then click **Submit for review** (button label *Submit for review*; form title *Submit KYC details*).
3. Expected: banner changes to **“Your KYC is under review”** (`PENDING`); the form is locked; the provider dashboard alert updates to “awaiting manual review”; admins get a `KYC_SUBMITTED` notification.
4. As admin: sidebar → **KYC Review**. The pending submission appears under the **Pending review** tab. Click **Review** to inspect details and documents:
   - **View** previews a document; **Download** saves it (downloads are audited as `KYC_DOCUMENT_ACCESSED`).
   - Click **Approve KYC** (applies immediately, no second confirmation). Alternative: click **Reject…**, enter a mandatory **Rejection reason**, and click **Confirm rejection**; the provider sees the reason and can resubmit.
5. As provider: refresh/open **Notifications** — a `KYC_APPROVED` notification is present and the dashboard warning banner is gone. **KYC Verification** now shows “Your KYC is approved” and is locked. Note that KYC status never blocks record creation, posting or payments — the ledger flows below work whether KYC is approved or still pending (the portal shows a warning only).

## Part 4 — Admin creates and posts Funds Received (provider ledger)

1. As admin: sidebar → **Provider Ledger → Funds Received** → **New funds received**.
2. Fill:
   - **Provider account**: `Walkthrough Provider · walkthrough.provider@lendbridge.local`
   - **Amount provided**: `30000`
   - **Date received**: today
   - **Agreed annual rate (%)**: `0`
   - **Tenure (months)**: `3`
   - **First due date**: today + 7 days
   - **Calculation method**: read-only `Reducing Balance (EMI)`
   - **Remarks**: e.g. `Manual walkthrough provider record`
3. Click **Save draft**. Expected: new reference `FR-……`, status **Draft**, schedule empty, totals not generated. Drafts can be edited with the pencil button.
4. Click **Post** on the row, then confirm with **Post and activate** in the **“Post this record?”** dialog. Expected: status **Active**, schedule generated immediately with 3 installments of **10,000.00** (total repayable 30,000.00, outstanding 30,000.00, 0.00 interest because the rate is 0%).
5. Open **View** on the record: check details, the **Repayment schedule** table, and that the provider portal will show the same server-calculated values. Posting is irreversible; the draft-only **Cancel draft** action disappears.

## Part 5 — Admin records provider payments and corrects one by reversal

1. Go to **Provider Ledger → Provider Payments** → **Record payment** (the modal is titled *Record provider payment*).
2. Select the `FR-……` record for the walkthrough provider; review the summary card (outstanding, rate/tenure, start date).
3. **Payment 1 — partial:** payment date today, amount `4000`, payment method `Bank Transfer`, external reference `UTR-WALK-PROVIDER-001`, remarks optional → **Post payment**.
   - Expected: reference `PP-……`, status **Posted**. The detail shows the full amount allocated oldest-first to installment **#1**. Installment #1 becomes **Partially Paid** (paid 4,000.00, remaining 6,000.00); record outstanding becomes 26,000.00.
4. **Payment 2 — spans two installments:** record amount `16000`.
   - Expected: allocation 6,000.00 to installment #1 (now **Paid**) and 10,000.00 to installment #2 (now **Paid**); record outstanding 10,000.00 (installment #3 still open).
5. **Overpayment rejection:** try to record `10000.01` against the same record.
   - Expected: error banner, HTTP 422 `PAYMENT_EXCEEDS_OUTSTANDING`; no payment is created and no balance changes.
6. **Payment 3 — settle the record:** record `10000`. Expected: installment #3 **Paid**, outstanding 0.00, record status becomes **Completed** (it disappears from the active-record picker for new payments).
7. **Reversal:** open the `PP-……` for the 10,000.00 payment → **Reverse payment** → enter reason `Manual walkthrough correction` → **Confirm reversal**.
   - Expected: payment status **Reversed** (row remains, never deleted); installment #3 reopens; record reopens from **Completed → Active** with outstanding 10,000.00. Reversing the same payment again is rejected (`PAYMENT_ALREADY_REVERSED`).
8. Optional: record a `5000` payment to leave installment #3 **Partially Paid** (remaining 5,000.00, outstanding 5,000.00). Also try filtering the payments list by status, provider and date, and open other payment detail modals.

## Part 6 — Explore the Provider portal (all tabs)

Sign in as the provider again (or switch from admin using Logout → confirmation).

| Tab | What to check |
|---|---|
| **Dashboard** | No KYC warning after approval; **Total outstanding**, **Total paid**, **Overdue**, **Due within** cards; **Payments over time** chart; **Account snapshot**; **Upcoming dues**; **Recent payments**. Confirm the numbers match the admin's posted record and active payments. |
| **Funds Received** | **All records / Active / Completed** tabs; the `FR-……` row with principal, rate/tenure, total repayable, paid, outstanding, next due, installment counts and status. Open the record. |
| **Record detail** | Details, full **Repayment schedule** (statuses, paid/remaining), and **Payments for this record** / **Statement** buttons. |
| **Due Schedule** | Every installment across the provider's records; filter by payment status, due-date range, and clear filters. |
| **Payments Received** | Posted and reversed payments, including the reversed payment for transparency; filter by status/date; **View** opens allocation details (no reversal control for a provider). |
| **Account Statement** | Default current-month period; pick a wider **From date** / **To date** → **Generate statement**; check opening/closing outstanding, payments in period, open installments and posted records; **Download CSV** and **Download PDF**; test an invalid period (from after to) is rejected. |
| **Notifications** | **All notifications / Unread** tabs, unread indicators, mark one read and **Mark all as read**. |
| **KYC Verification** | Approved/locked state with submitted details, documents and review history. |
| **Profile** | Provider sees KYC status **Approved**; edit name/phone and save; email is read-only. |
| **Logout** | Sidebar **Logout** → confirmation → **Stay signed in** keeps you in; repeat and confirm **Logout** to return to `/login`. |

**Isolation check:** the provider must not see the recipient's records, payments or statement, and opening an admin route (e.g. `/admin`) redirects to `/forbidden`.

## Part 7 — Invite, accept and submit KYC for the Funds Recipient

Repeat Parts 1–3 for the recipient:

1. Admin → **Invitations** → **New invitation**, role **Funds Recipient** (or use the pre-created `Walkthrough Recipient` link).
2. Open the link in a private window, set the password (`Walkthrough@2026!`), accept and sign in; land on `/recipient` (**Recipient Dashboard**).
3. Recipient opens **KYC Verification**, submits details + dummy document → `PENDING`.
4. Admin opens **KYC Review → Pending review**, clicks **Review**, then **Approve KYC**. Recipient receives the `KYC_APPROVED` notification and the dashboard warning disappears. (The admin notification for the new submission also appears in the bell menu / Notifications page.)

## Part 8 — Admin creates and posts Funds Disbursed (recipient ledger)

1. Admin → **Recipient Ledger → Funds Disbursed** → **New funds disbursed**.
2. Fill:
   - **Recipient account**: `Walkthrough Recipient · walkthrough.recipient@lendbridge.local`
   - **Amount disbursed**: `20000`
   - **Disbursement date**: today
   - **Agreed annual rate (%)**: `12`
   - **Tenure (months)**: `2`
   - **First due date**: today + 7 days
   - **Remarks**: e.g. `Manual walkthrough recipient record`
3. **Save draft** → reference `FD-……`, status **Draft**, no schedule.
4. Click **Post** on the row, then confirm **Post and activate**. Expected: status **Active**; two EMI installments of **10,150.25** each (total repayable **20,300.50**). The second installment's principal component closes the balance to exactly 0.00. Open **View** to inspect the schedule.

## Part 9 — Admin records recipient payments and reverses one

1. **Recipient Ledger → Recipient Payments** → **Record payment** (modal titled *Record recipient payment*).
2. Select the walkthrough `FD-……` record.
3. **Payment 1 — partial:** payment date today, amount `5000`, payment method `UPI`, external reference `UPI-WALK-RECIPIENT-001` → **Post payment**.
   - Expected: `RP-……` posted, allocated to installment #1; #1 becomes **Partially Paid** (paid 5,000.00, remaining 5,150.25); record outstanding 15,300.50.
4. **Overpayment rejection:** try `15300.51` → rejected with `PAYMENT_EXCEEDS_OUTSTANDING`.
5. **Payment 2 — settle both installments:** record `15300.50`.
   - Expected: allocation 5,150.25 to #1 (now **Paid**) and 10,150.25 to #2 (now **Paid**); record **Completed**, outstanding 0.00.
6. **Reversal:** open the `RP-……` for 15,300.50 → **Reverse payment** → reason `Manual walkthrough recipient correction` → **Confirm reversal**.
   - Expected: payment **Reversed**; only the allocations from this payment are undone — installment #1 returns to **Partially Paid** (5,000.00 paid, 5,150.25 remaining) and installment #2 reopens as **Upcoming** (10,150.25 remaining); record reopens **Active** with outstanding **15,300.50**. Attempting a second reversal returns `PAYMENT_ALREADY_REVERSED`.

## Part 10 — Explore the Recipient portal (all tabs)

Sign in as the recipient and walk the same sections, specific to the recipient ledger:

| Tab | What to check |
|---|---|
| **Dashboard** | KYC warning gone; outstanding, paid, overdue and due-soon cards; payment chart; upcoming dues; recent payments — all from the recipient ledger only. |
| **Funds Disbursed** | **All records / Active / Completed** tabs; `FD-……` row; open detail for terms and the 2-installment EMI schedule. |
| **Due Schedule** | Installment statuses after the reversal: #1 **Partially Paid** (remaining 5,150.25), #2 **Upcoming** (remaining 10,150.25); try the filters. |
| **My Payments** | Posted and reversed recipient payments, filter by status/date, **View** allocation detail (read-only). |
| **Account Statement** | Choose period, **Generate statement**, download CSV and PDF; confirm the ledger/title says Recipient and contains only the recipient's data. |
| **Notifications** | Welcome, KYC approved, record activated and payment/reversal notifications as applicable; mark read. |
| **KYC Verification** | Approved/locked state with review history. |
| **Profile** | Recipient KYC status **Approved**; update contact details. |
| **Logout** | Same **Logout** confirmation flow. |

**Isolation check:** provider and recipient each see only their own ledger; neither portal exposes admin routes or the other ledger's data.

## Part 11 — Admin tabs deep dive

Walk the remaining admin sidebar items:

| Tab | Things to try / expected |
|---|---|
| **Dashboard** | **Operations dashboard** with separate **Provider ledger** and **Recipient ledger** cards (never netted), **Monthly flows** chart (separate gross flows per ledger), **Upcoming dues**, **Overdue installments**, **Recent payments** across both ledgers, and **Recent activity** from the audit trail. |
| **Users** | Search, filter by role/status. KYC column shows **Not applicable** for ADMIN and a status badge for provider/recipient accounts. Activate/deactivate is available with confirmation — avoid deactivating the walkthrough account while testing it, or reactivate immediately. |
| **Invitations** | Status filter, search, copy link for `PENDING` invites, revoke a pending invite with confirmation. Accepted invites show accepted time and no copy action. |
| **KYC Review** | **Pending review** and **All submissions** tabs; status filter (All statuses / Pending review / Approved / Rejected); open a submission with **Review** (pending) or **View** (decided) to inspect details/documents, approve or reject with a reason. |
| **Funds Received / Provider Payments** | Already exercised; also try filters (status, account, date range) and **View** on a draft/completed/cancelled record. |
| **Funds Disbursed / Recipient Payments** | Already exercised; filters and payment detail/reversal. |
| **Due Schedules** | Both ledgers in one table with **Ledger** and **Account** columns, plus **Payment status**, **Due date from/to** and search filters (record, account name or email). |
| **Reports** | Catalogue of 12 reports: selected report loads a preview and **Refresh**, **Download CSV**, **Download PDF** (server-generated attachments). Try **Financial overview** (period), **Collections** (period), **Outstanding balances** (ledger filter), **Users**, **KYC submissions** (IDs masked), **Audit extract**. Invalid filters (e.g. from after to) show field errors. |
| **Audit Logs** | Filter by action (e.g. `PAYMENT_REVERSED`, `KYC_SUBMITTED`, `FUNDS_RECEIVED_POSTED`, `SETTINGS_UPDATED`), entity type, actor email or summary; **View** opens metadata. Reversal entries include the reason you typed. |
| **Settings** | Organisation name, support email, statement footer, currency code/symbol, due-soon window and due-reminder window. Editing and saving is audited with before/after values; the notice explains currency display rules and that stored amounts are never recalculated. If you change a value for testing, restore it afterwards. |
| **Notifications** (header bell) | Shared inbox for the admin: invitation/KYC/payment notifications; unread badge on the header bell (provider/recipient portals also show a count next to the Notifications sidebar item); mark read/all read. |
| **Profile** (avatar menu) | Contact details editable; **KYC — Not applicable for administrators**; no KYC prompt anywhere for admin accounts. |

## Part 12 — Quick expected-results checklist

- [ ] Admin **Profile** shows `Not applicable for administrators`, not `Not Submitted`, and `/kyc` as admin lands on `/forbidden`.
- [ ] Sidebar **Logout** shows a confirmation dialog; cancel keeps session, confirm ends it and returns to `/login`.
- [ ] Provider and recipient invitations can be created, copied, opened, accepted with a policy-compliant password, and signed in.
- [ ] KYC submission → admin review → approval/rejection → notification/resubmission works for both account holders.
- [ ] Provider record `FR-……`: draft (no schedule) → posted (3 × 10,000.00) → partial/multi-installment payments → overpayment rejected → completed → reversal reopens it.
- [ ] Recipient record `FD-……`: draft (no schedule) → posted (2 × 10,150.25 = 20,300.50) → partial payment → overpayment rejected → completed → reversal reopens it with outstanding 15,300.50.
- [ ] Each portal sees only its own ledger; statements preview and download as CSV and PDF.
- [ ] Admin reports preview and export; audit trail records actions and reversal reasons; settings and notifications function.
