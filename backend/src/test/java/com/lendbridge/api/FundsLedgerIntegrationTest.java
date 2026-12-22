package com.lendbridge.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.lendbridge.common.Times;
import com.lendbridge.support.Account;
import com.lendbridge.support.ApiClient;
import com.lendbridge.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Funds received (provider ledger) and funds disbursed (recipient ledger) lifecycle:
 * draft creation &amp; validation, editing drafts, posting with schedule generation, immutability of posted
 * records, cancellation and portal visibility.
 */
class FundsLedgerIntegrationTest extends IntegrationTestSupport {

    // ------------------------------------------------------------------ funds received

    @Test
    void fundsReceivedDraftUpdatePostAndImmutability() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Ledger Provider", "ledger-provider");
        LocalDate today = Times.today();
        LocalDate dateReceived = today.minusDays(10);
        LocalDate firstDueDate = today.plusDays(15);

        JsonNode dashboardBefore = json(provider.client().get("/api/v1/provider/dashboard"));
        assertThat(dashboardBefore.path("totalRecords").asLong()).isZero();
        assertMoney(dashboardBefore.path("totalPrincipalPosted"), "0");

        MockHttpServletResponse created = admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "120000.00", "12", 12, dateReceived, firstDueDate));
        assertThat(created.getStatus()).as(bodyOf(created)).isEqualTo(201);
        JsonNode draft = json(created);
        long id = draft.path("id").asLong();
        assertThat(draft.path("reference").asText()).matches("FR-\\d{6}");
        assertThat(draft.path("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.path("providerUserId").asLong()).isEqualTo(provider.id());
        assertThat(draft.path("providerName").asText()).isEqualTo("Ledger Provider");
        assertThat(draft.path("providerEmail").asText()).isEqualTo(provider.email());
        assertMoney(draft.path("amountProvided"), "120000.00");
        assertThat(draft.path("annualRate").decimalValue()).isEqualByComparingTo("12");
        assertThat(draft.path("tenureMonths").asInt()).isEqualTo(12);
        assertThat(draft.path("dateReceived").asText()).isEqualTo(dateReceived.toString());
        assertThat(draft.path("firstDueDate").asText()).isEqualTo(firstDueDate.toString());
        assertThat(draft.path("calculationMethod").asText()).isEqualTo("REDUCING_BALANCE");
        assertThat(draft.path("scheduleVersion").asInt()).isEqualTo(1);
        assertThat(draft.path("schedule")).isEmpty();
        assertThat(draft.path("totalScheduledAmount").isMissingNode() || draft.path("totalScheduledAmount").isNull()).isTrue();
        assertThat(draft.path("postedAt").isMissingNode() || draft.path("postedAt").isNull()).isTrue();
        assertThat(draft.path("createdByName").asText()).isEqualTo("Test Administrator");

        // A draft has no financial effect and is not visible in the provider portal.
        assertThat(json(provider.client().get("/api/v1/provider/dashboard")).path("totalRecords").asLong()).isZero();
        assertThat(json(provider.client().get("/api/v1/provider/funds"))).isEmpty();
        expectError(provider.client().get("/api/v1/provider/funds/" + id), 404, "FUNDS_RECEIVED_NOT_FOUND");

        // Draft terms can be edited freely.
        Map<String, Object> updatedPayload = fundsReceivedPayload(provider.id(), "100000.00", "10", 6, dateReceived, firstDueDate);
        updatedPayload.put("remarks", "Updated draft");
        MockHttpServletResponse updated = admin.put("/api/v1/admin/funds-received/" + id, updatedPayload);
        assertThat(updated.getStatus()).as(bodyOf(updated)).isEqualTo(200);
        JsonNode updatedBody = json(updated);
        assertMoney(updatedBody.path("amountProvided"), "100000.00");
        assertThat(updatedBody.path("annualRate").decimalValue()).isEqualByComparingTo("10");
        assertThat(updatedBody.path("tenureMonths").asInt()).isEqualTo(6);
        assertThat(updatedBody.path("remarks").asText()).isEqualTo("Updated draft");
        assertThat(updatedBody.path("status").asText()).isEqualTo("DRAFT");
        assertThat(updatedBody.path("reference").asText()).isEqualTo(draft.path("reference").asText());
        assertThat(json(admin.get("/api/v1/admin/funds-received/" + id)).path("amountProvided").decimalValue())
                .isEqualByComparingTo("100000.00");

        // Posting activates the record and generates the reducing-balance schedule.
        JsonNode posted = postFundsReceived(admin, id);
        assertThat(posted.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(posted.path("postedAt").asText()).isNotBlank();
        assertThat(posted.path("schedule")).hasSize(6);

        List<JsonNode> installments = new ArrayList<>();
        posted.path("schedule").forEach(installments::add);
        List<LocalDate> expectedDates = expectedDueDates(firstDueDate, 6);
        BigDecimal principalSum = BigDecimal.ZERO;
        BigDecimal scheduledSum = BigDecimal.ZERO;
        for (int i = 0; i < installments.size(); i++) {
            JsonNode line = installments.get(i);
            assertThat(line.path("installmentNumber").asInt()).isEqualTo(i + 1);
            assertThat(line.path("dueDate").asText()).isEqualTo(expectedDates.get(i).toString());
            assertThat(line.path("paymentStatus").asText()).isEqualTo("UPCOMING");
            assertMoney(line.path("paidAmount"), "0");
            assertMoney(line.path("remainingAmount"), line.path("scheduledAmount").decimalValue().toPlainString());
            principalSum = principalSum.add(line.path("principalComponent").decimalValue());
            scheduledSum = scheduledSum.add(line.path("scheduledAmount").decimalValue());
            if (i > 0) {
                assertThat(line.path("openingPrincipal").decimalValue())
                        .isEqualByComparingTo(installments.get(i - 1).path("closingPrincipal").decimalValue());
            }
        }
        assertMoney(installments.get(0).path("openingPrincipal"), "100000.00");
        assertMoney(installments.get(5).path("closingPrincipal"), "0");
        assertThat(principalSum).isEqualByComparingTo("100000.00");
        // 10% annual on 100,000 -> first month accrued interest is 833.33.
        assertMoney(installments.get(0).path("accruedAmountComponent"), "833.33");
        assertMoney(posted.path("totalScheduledAmount"), scheduledSum.toPlainString());
        assertMoney(posted.path("totalPaidAmount"), "0");
        assertMoney(posted.path("outstandingAmount"), scheduledSum.toPlainString());

        // Provider portal now sees the record, its schedule and the posted principal.
        JsonNode dashboardAfter = json(provider.client().get("/api/v1/provider/dashboard"));
        assertThat(dashboardAfter.path("ledger").asText()).isEqualTo("PROVIDER");
        assertThat(dashboardAfter.path("totalRecords").asLong()).isEqualTo(1);
        assertThat(dashboardAfter.path("activeRecords").asLong()).isEqualTo(1);
        assertMoney(dashboardAfter.path("totalPrincipalPosted"), "100000.00");
        assertMoney(dashboardAfter.path("totalOutstanding"), scheduledSum.toPlainString());

        MockHttpServletResponse portalDetail = provider.client().get("/api/v1/provider/funds/" + id);
        assertThat(portalDetail.getStatus()).isEqualTo(200);
        assertThat(json(portalDetail).path("schedule")).hasSize(6);
        JsonNode portalList = json(provider.client().get("/api/v1/provider/funds"));
        assertThat(portalList).hasSize(1);
        assertThat(portalList.get(0).path("reference").asText()).isEqualTo(draft.path("reference").asText());
        assertThat(portalList.get(0).path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(portalList.get(0).path("principalAmount"), "100000.00");
        assertMoney(portalList.get(0).path("outstandingAmount"), scheduledSum.toPlainString());
        assertThat(portalList.get(0).path("installments").asInt()).isEqualTo(6);
        assertThat(portalList.get(0).path("paidInstallments").asInt()).isZero();
        assertThat(portalList.get(0).path("remainingInstallments").asInt()).isEqualTo(6);

        // Posted financial terms are immutable: no edits, no re-posting, no cancellation.
        expectError(admin.put("/api/v1/admin/funds-received/" + id, updatedPayload), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-received/" + id + "/post", null), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-received/" + id + "/cancel", null), 422, "RECORD_NOT_CANCELLABLE");
        // The record is unchanged after the rejected mutations.
        assertThat(json(admin.get("/api/v1/admin/funds-received/" + id)).path("status").asText()).isEqualTo("ACTIVE");

        // Posting is audited and the provider is notified.
        JsonNode postedAudit = json(admin.get("/api/v1/admin/audit-logs?action=FUNDS_RECEIVED_POSTED&entityId=" + id));
        assertThat(postedAudit.path("totalElements").asLong()).isEqualTo(1);
        JsonNode notifications = json(provider.client().get("/api/v1/notifications?size=50")).path("content");
        JsonNode activation = null;
        for (JsonNode n : notifications) {
            if ("FINANCIAL_RECORD_ACTIVATED".equals(n.path("type").asText()) && n.path("entityId").asLong() == id) {
                activation = n;
            }
        }
        assertThat(activation).as("FINANCIAL_RECORD_ACTIVATED notification").isNotNull();
        assertThat(activation.path("message").asText()).contains(draft.path("reference").asText());
    }

    @Test
    void fundsReceivedValidationAndDraftCancellation() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Validation Provider", "val-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Validation Recipient", "val-recipient");
        LocalDate today = Times.today();
        LocalDate dateReceived = today.minusDays(5);
        LocalDate firstDueDate = today.plusDays(5);

        // Wrong role selected as provider (recipient).
        JsonNode wrongRole = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(recipient.id(), "1000.00", "0", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(wrongRole)).contains("providerUserId");

        // Unknown provider.
        JsonNode unknown = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(99999999L, "1000.00", "0", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(unknown)).contains("providerUserId");

        // First due date must be strictly after the date received.
        JsonNode sameDate = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "0", 3, dateReceived, dateReceived)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(sameDate)).contains("firstDueDate");
        JsonNode beforeDate = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "0", 3, dateReceived, dateReceived.minusDays(1))), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(beforeDate)).contains("firstDueDate");

        // Other field-level validations.
        JsonNode futureDate = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "0", 3, today.plusDays(1), firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(futureDate)).contains("dateReceived");
        JsonNode zeroAmount = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "0.00", "0", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(zeroAmount)).contains("amountProvided");
        JsonNode threeDecimals = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "100.123", "0", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(threeDecimals)).contains("amountProvided");
        JsonNode negativeRate = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "-1", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(negativeRate)).contains("annualRate");
        JsonNode fiveDecimalRate = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "10.12345", 3, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(fiveDecimalRate)).contains("annualRate");
        JsonNode zeroTenure = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(provider.id(), "1000.00", "0", 0, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(zeroTenure)).contains("tenureMonths");

        Map<String, Object> missingProvider = fundsReceivedPayload(provider.id(), "1000.00", "0", 3, dateReceived, firstDueDate);
        missingProvider.remove("providerUserId");
        JsonNode missing = expectError(admin.post("/api/v1/admin/funds-received", missingProvider), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(missing)).contains("providerUserId");

        // Unsupported calculation method enum value is a malformed request.
        Map<String, Object> flat = fundsReceivedPayload(provider.id(), "1000.00", "0", 3, dateReceived, firstDueDate);
        flat.put("calculationMethod", "FLAT_RATE");
        expectError(admin.post("/api/v1/admin/funds-received", flat), 400, "MALFORMED_REQUEST");

        // A valid draft that is cancelled never affects balances and can no longer be modified.
        long cancelledId = createDraftFundsReceived(admin, provider.id(), "5000.00", "0", 3, dateReceived, firstDueDate);
        MockHttpServletResponse cancelled = admin.post("/api/v1/admin/funds-received/" + cancelledId + "/cancel", null);
        assertThat(cancelled.getStatus()).isEqualTo(200);
        assertThat(json(cancelled).path("status").asText()).isEqualTo("CANCELLED");
        assertThat(json(cancelled).path("cancelledAt").asText()).isNotBlank();
        assertThat(json(cancelled).path("schedule")).isEmpty();

        expectError(admin.put("/api/v1/admin/funds-received/" + cancelledId,
                fundsReceivedPayload(provider.id(), "6000.00", "0", 3, dateReceived, firstDueDate)), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-received/" + cancelledId + "/post", null), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-received/" + cancelledId + "/cancel", null), 422, "RECORD_NOT_CANCELLABLE");
        assertThat(json(provider.client().get("/api/v1/provider/dashboard")).path("totalRecords").asLong()).isZero();
        assertThat(json(provider.client().get("/api/v1/provider/funds"))).isEmpty();
        assertThat(json(admin.get("/api/v1/admin/funds-received/" + cancelledId)).path("status").asText()).isEqualTo("CANCELLED");

        // Unknown records.
        expectError(admin.get("/api/v1/admin/funds-received/99999999"), 404, "FUNDS_RECEIVED_NOT_FOUND");
        expectError(admin.put("/api/v1/admin/funds-received/99999999",
                fundsReceivedPayload(provider.id(), "1000.00", "0", 3, dateReceived, firstDueDate)), 404, "FUNDS_RECEIVED_NOT_FOUND");
        expectError(admin.post("/api/v1/admin/funds-received/99999999/post", null), 404, "FUNDS_RECEIVED_NOT_FOUND");
        expectError(admin.post("/api/v1/admin/funds-received/99999999/cancel", null), 404, "FUNDS_RECEIVED_NOT_FOUND");

        // Records cannot be posted (or created) for a deactivated provider.
        Account inactiveProvider = createAccount(admin, "FUNDS_PROVIDER", "Inactive Provider", "inactive-provider");
        long draftForInactive = createDraftFundsReceived(admin, inactiveProvider.id(), "8000.00", "0", 2, dateReceived, firstDueDate);
        MockHttpServletResponse deactivated = admin.patch("/api/v1/admin/users/" + inactiveProvider.id() + "/deactivate", null);
        assertThat(deactivated.getStatus()).isEqualTo(200);
        expectError(admin.post("/api/v1/admin/funds-received/" + draftForInactive + "/post", null), 422, "PROVIDER_INACTIVE");
        JsonNode newForInactive = expectError(admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(inactiveProvider.id(), "1000.00", "0", 2, dateReceived, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(newForInactive)).contains("providerUserId");
        // Editing the draft to switch to an active provider allows posting.
        MockHttpServletResponse reassigned = admin.put("/api/v1/admin/funds-received/" + draftForInactive,
                fundsReceivedPayload(provider.id(), "8000.00", "0", 2, dateReceived, firstDueDate));
        assertThat(reassigned.getStatus()).isEqualTo(200);
        assertThat(json(reassigned).path("providerUserId").asLong()).isEqualTo(provider.id());
        // Clean up: cancel the reassigned draft so the provider's portal stays predictable for other tests.
        assertThat(admin.post("/api/v1/admin/funds-received/" + draftForInactive + "/cancel", null).getStatus()).isEqualTo(200);
    }

    @Test
    void zeroRateMonthEndAndInterestBearingSchedules() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Schedule Provider", "schedule-provider");
        LocalDate today = Times.today();

        // Zero-rate loan with a month-end first due date: every installment is the month-end (28/29/30/31),
        // and the final installment absorbs the rounding difference (100.10 / 4 = 25.025 -> 25.03, last 25.01).
        LocalDate monthEnd = YearMonth.from(today.plusMonths(1)).atEndOfMonth();
        long zeroRateId = createPostedFundsReceived(admin, provider.id(), "100.10", "0", 4, today.minusDays(1), monthEnd);
        JsonNode zeroRate = json(admin.get("/api/v1/admin/funds-received/" + zeroRateId));
        JsonNode zeroSchedule = zeroRate.path("schedule");
        assertThat(zeroSchedule).hasSize(4);
        String[] expectedZeroAmounts = {"25.03", "25.03", "25.03", "25.01"};
        for (int i = 0; i < 4; i++) {
            JsonNode line = zeroSchedule.get(i);
            YearMonth expectedMonth = YearMonth.from(monthEnd).plusMonths(i);
            assertThat(line.path("dueDate").asText()).isEqualTo(expectedMonth.atEndOfMonth().toString());
            assertThat(LocalDate.parse(line.path("dueDate").asText()).getDayOfMonth())
                    .isEqualTo(expectedMonth.lengthOfMonth());
            assertMoney(line.path("scheduledAmount"), expectedZeroAmounts[i]);
            assertMoney(line.path("principalComponent"), expectedZeroAmounts[i]);
            assertMoney(line.path("accruedAmountComponent"), "0");
        }
        assertMoney(zeroSchedule.get(3).path("closingPrincipal"), "0");
        assertMoney(zeroRate.path("totalScheduledAmount"), "100.10");

        // Interest-bearing loan: 12% p.a. reducing balance over 12 months.
        LocalDate firstDueDate = today.plusDays(10);
        long interestId = createPostedFundsReceived(admin, provider.id(), "100000.00", "12", 12, today.minusDays(3), firstDueDate);
        JsonNode interest = json(admin.get("/api/v1/admin/funds-received/" + interestId));
        JsonNode schedule = interest.path("schedule");
        assertThat(schedule).hasSize(12);
        List<LocalDate> expectedDates = expectedDueDates(firstDueDate, 12);
        BigDecimal emi = schedule.get(0).path("scheduledAmount").decimalValue();
        BigDecimal principalSum = BigDecimal.ZERO;
        BigDecimal accruedSum = BigDecimal.ZERO;
        for (int i = 0; i < 12; i++) {
            JsonNode line = schedule.get(i);
            assertThat(line.path("dueDate").asText()).isEqualTo(expectedDates.get(i).toString());
            principalSum = principalSum.add(line.path("principalComponent").decimalValue());
            accruedSum = accruedSum.add(line.path("accruedAmountComponent").decimalValue());
            // Principal + accrued equals the scheduled amount on every line.
            assertThat(line.path("principalComponent").decimalValue().add(line.path("accruedAmountComponent").decimalValue()))
                    .isEqualByComparingTo(line.path("scheduledAmount").decimalValue());
            if (i < 11) {
                // Standard installments 1..n-1 all carry the same rounded EMI.
                assertThat(line.path("scheduledAmount").decimalValue()).isEqualByComparingTo(emi);
            }
        }
        assertMoney(schedule.get(0).path("accruedAmountComponent"), "1000.00");
        assertMoney(schedule.get(11).path("closingPrincipal"), "0");
        assertThat(principalSum).isEqualByComparingTo("100000.00");
        // Total scheduled exceeds the principal by the total accrued interest.
        assertThat(interest.path("totalScheduledAmount").decimalValue().subtract(principalSum)).isEqualByComparingTo(accruedSum);
        // EMI for 100,000 at 12% over 12 months is 8,884.88 (HALF_UP).
        assertThat(emi).isEqualByComparingTo("8884.88");

        // Zero-rate loan whose first due date is today: DUE today, UPCOMING afterwards; and a past-dated loan is OVERDUE.
        long dueTodayId = createPostedFundsReceived(admin, provider.id(), "20000.00", "0", 2, today.minusDays(5), today);
        JsonNode dueToday = json(admin.get("/api/v1/admin/funds-received/" + dueTodayId));
        assertThat(dueToday.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("DUE");
        assertThat(dueToday.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("UPCOMING");

        long overdueId = createPostedFundsReceived(admin, provider.id(), "30000.00", "0", 3, today.minusDays(70), today.minusDays(40));
        JsonNode overdue = json(admin.get("/api/v1/admin/funds-received/" + overdueId));
        assertThat(overdue.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(overdue.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(overdue.path("schedule").get(2).path("paymentStatus").asText()).isEqualTo("UPCOMING");

        // The stored schedule statuses are reflected in the admin schedule listing with derived days overdue.
        JsonNode overdueRows = json(admin.get("/api/v1/admin/schedules?ledger=PROVIDER&status=OVERDUE&size=100&sort=dueDate,asc"));
        JsonNode firstOverdue = null;
        for (JsonNode row : overdueRows.path("content")) {
            if (row.path("recordId").asLong() == overdueId && row.path("installmentNumber").asInt() == 1) {
                firstOverdue = row;
            }
        }
        assertThat(firstOverdue).as("overdue schedule row").isNotNull();
        assertThat(firstOverdue.path("daysOverdue").asLong()).isEqualTo(40);
        assertMoney(firstOverdue.path("remainingAmount"), "10000.00");
        // Invalid ledger filter on the schedule listing.
        JsonNode badLedger = expectError(admin.get("/api/v1/admin/schedules?ledger=BOTH"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badLedger)).contains("ledger");

        // Provider portal status filter validation and admin list filters.
        JsonNode badPortalStatus = expectError(provider.client().get("/api/v1/provider/funds?status=DRAFT"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badPortalStatus)).contains("status");
        JsonNode activeList = json(admin.get("/api/v1/admin/funds-received?status=ACTIVE&providerUserId=" + provider.id() + "&size=100"));
        assertThat(activeList.path("totalElements").asLong()).isEqualTo(4);
        JsonNode draftList = json(admin.get("/api/v1/admin/funds-received?status=DRAFT&providerUserId=" + provider.id()));
        assertThat(draftList.path("totalElements").asLong()).isZero();
        JsonNode completedPortal = json(provider.client().get("/api/v1/provider/funds?status=COMPLETED"));
        assertThat(completedPortal).isEmpty();
        JsonNode activePortal = json(provider.client().get("/api/v1/provider/funds?status=ACTIVE"));
        assertThat(activePortal).hasSize(4);
    }

    // ------------------------------------------------------------------ funds disbursed

    @Test
    void fundsDisbursedLifecycleValidationAndPortalIsolation() {
        ApiClient admin = loginAdmin();
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Ledger Recipient", "ledger-recipient");
        Account otherRecipient = createAccount(admin, "FUNDS_RECIPIENT", "Other Recipient", "other-recipient");
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Ledger Provider Two", "ledger-provider-two");
        LocalDate today = Times.today();
        LocalDate disbursementDate = today.minusDays(20);
        LocalDate firstDueDate = today.plusDays(10);

        // Wrong role selected as recipient (provider).
        JsonNode wrongRole = expectError(admin.post("/api/v1/admin/funds-disbursed",
                fundsDisbursedPayload(provider.id(), "60000.00", "6", 6, disbursementDate, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(wrongRole)).contains("recipientUserId");

        // First due date must be after the disbursement date.
        JsonNode badDate = expectError(admin.post("/api/v1/admin/funds-disbursed",
                fundsDisbursedPayload(recipient.id(), "60000.00", "6", 6, disbursementDate, disbursementDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badDate)).contains("firstDueDate");
        JsonNode zeroAmount = expectError(admin.post("/api/v1/admin/funds-disbursed",
                fundsDisbursedPayload(recipient.id(), "0", "6", 6, disbursementDate, firstDueDate)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(zeroAmount)).contains("amountDisbursed");
        Map<String, Object> missingRecipient = fundsDisbursedPayload(recipient.id(), "60000.00", "6", 6, disbursementDate, firstDueDate);
        missingRecipient.remove("recipientUserId");
        JsonNode missing = expectError(admin.post("/api/v1/admin/funds-disbursed", missingRecipient), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(missing)).contains("recipientUserId");

        // Create -> update -> post.
        MockHttpServletResponse created = admin.post("/api/v1/admin/funds-disbursed",
                fundsDisbursedPayload(recipient.id(), "60000.00", "6", 6, disbursementDate, firstDueDate));
        assertThat(created.getStatus()).as(bodyOf(created)).isEqualTo(201);
        JsonNode draft = json(created);
        long id = draft.path("id").asLong();
        assertThat(draft.path("reference").asText()).matches("FD-\\d{6}");
        assertThat(draft.path("status").asText()).isEqualTo("DRAFT");
        assertThat(draft.path("recipientName").asText()).isEqualTo("Ledger Recipient");
        assertThat(draft.path("recipientEmail").asText()).isEqualTo(recipient.email());
        assertThat(draft.path("schedule")).isEmpty();
        // A draft disbursement is invisible to the recipient portal.
        expectError(recipient.client().get("/api/v1/recipient/disbursements/" + id), 404, "FUNDS_DISBURSED_NOT_FOUND");
        assertThat(json(recipient.client().get("/api/v1/recipient/disbursements"))).isEmpty();

        MockHttpServletResponse updated = admin.put("/api/v1/admin/funds-disbursed/" + id,
                fundsDisbursedPayload(recipient.id(), "50000.00", "0", 5, disbursementDate, firstDueDate));
        assertThat(updated.getStatus()).isEqualTo(200);
        assertMoney(json(updated).path("amountDisbursed"), "50000.00");

        JsonNode posted = postFundsDisbursed(admin, id);
        assertThat(posted.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(posted.path("schedule")).hasSize(5);
        for (JsonNode line : posted.path("schedule")) {
            assertMoney(line.path("scheduledAmount"), "10000.00");
            assertMoney(line.path("accruedAmountComponent"), "0");
            assertMoney(line.path("remainingAmount"), "10000.00");
        }
        assertMoney(posted.path("totalScheduledAmount"), "50000.00");
        assertMoney(posted.path("outstandingAmount"), "50000.00");

        // Posted records are immutable.
        expectError(admin.put("/api/v1/admin/funds-disbursed/" + id,
                fundsDisbursedPayload(recipient.id(), "40000.00", "0", 4, disbursementDate, firstDueDate)), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-disbursed/" + id + "/post", null), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-disbursed/" + id + "/cancel", null), 422, "RECORD_NOT_CANCELLABLE");

        // The recipient sees the posted disbursement; other recipients and providers cannot.
        MockHttpServletResponse detail = recipient.client().get("/api/v1/recipient/disbursements/" + id);
        assertThat(detail.getStatus()).isEqualTo(200);
        assertThat(json(detail).path("schedule")).hasSize(5);
        JsonNode list = json(recipient.client().get("/api/v1/recipient/disbursements"));
        assertThat(list).hasSize(1);
        assertThat(list.get(0).path("reference").asText()).isEqualTo(draft.path("reference").asText());
        assertThat(list.get(0).path("ledger").asText()).isEqualTo("RECIPIENT");
        assertMoney(list.get(0).path("principalAmount"), "50000.00");
        assertMoney(list.get(0).path("outstandingAmount"), "50000.00");
        assertThat(list.get(0).path("status").asText()).isEqualTo("ACTIVE");
        expectError(otherRecipient.client().get("/api/v1/recipient/disbursements/" + id), 404, "FUNDS_DISBURSED_NOT_FOUND");
        expectError(provider.client().get("/api/v1/recipient/disbursements/" + id), 403, "FORBIDDEN");

        // Recipient dashboard totals.
        JsonNode dashboard = json(recipient.client().get("/api/v1/recipient/dashboard"));
        assertThat(dashboard.path("ledger").asText()).isEqualTo("RECIPIENT");
        assertThat(dashboard.path("totalRecords").asLong()).isEqualTo(1);
        assertMoney(dashboard.path("totalPrincipalPosted"), "50000.00");
        assertMoney(dashboard.path("totalOutstanding"), "50000.00");
        assertMoney(dashboard.path("totalPaid"), "0");

        // The provider portal never shows recipient-ledger records (independent ledgers).
        assertThat(json(provider.client().get("/api/v1/provider/funds"))).isEmpty();
        assertThat(json(provider.client().get("/api/v1/provider/dashboard")).path("totalRecords").asLong()).isZero();

        // Draft cancellation.
        long cancelledId = createDraftFundsDisbursed(admin, recipient.id(), "7000.00", "0", 2, disbursementDate, firstDueDate);
        MockHttpServletResponse cancelled = admin.post("/api/v1/admin/funds-disbursed/" + cancelledId + "/cancel", null);
        assertThat(cancelled.getStatus()).isEqualTo(200);
        assertThat(json(cancelled).path("status").asText()).isEqualTo("CANCELLED");
        expectError(admin.post("/api/v1/admin/funds-disbursed/" + cancelledId + "/post", null), 422, "RECORD_NOT_EDITABLE");
        expectError(admin.post("/api/v1/admin/funds-disbursed/" + cancelledId + "/cancel", null), 422, "RECORD_NOT_CANCELLABLE");
        expectError(admin.get("/api/v1/admin/funds-disbursed/99999999"), 404, "FUNDS_DISBURSED_NOT_FOUND");

        // Inactive recipient cannot receive new postings.
        Account inactiveRecipient = createAccount(admin, "FUNDS_RECIPIENT", "Inactive Recipient", "inactive-recipient");
        long draftForInactive = createDraftFundsDisbursed(admin, inactiveRecipient.id(), "9000.00", "0", 2, disbursementDate, firstDueDate);
        assertThat(admin.patch("/api/v1/admin/users/" + inactiveRecipient.id() + "/deactivate", null).getStatus()).isEqualTo(200);
        expectError(admin.post("/api/v1/admin/funds-disbursed/" + draftForInactive + "/post", null), 422, "RECIPIENT_INACTIVE");

        // Admin listing with filters.
        JsonNode activeList = json(admin.get("/api/v1/admin/funds-disbursed?recipientUserId=" + recipient.id() + "&status=ACTIVE&size=100"));
        assertThat(activeList.path("totalElements").asLong()).isEqualTo(1);
        JsonNode cancelledList = json(admin.get("/api/v1/admin/funds-disbursed?recipientUserId=" + recipient.id() + "&status=CANCELLED"));
        assertThat(cancelledList.path("totalElements").asLong()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private static List<LocalDate> expectedDueDates(LocalDate firstDueDate, int count) {
        List<LocalDate> dates = new ArrayList<>();
        YearMonth base = YearMonth.from(firstDueDate);
        boolean monthEnd = firstDueDate.getDayOfMonth() == base.lengthOfMonth();
        for (int i = 0; i < count; i++) {
            YearMonth month = base.plusMonths(i);
            int day = monthEnd ? month.lengthOfMonth() : Math.min(firstDueDate.getDayOfMonth(), month.lengthOfMonth());
            dates.add(month.atDay(day));
        }
        return dates;
    }

    private static void assertMoney(JsonNode node, String expected) {
        assertThat(node.isNumber()).as("expected numeric money value %s but was %s", expected, node).isTrue();
        assertThat(node.decimalValue()).isEqualByComparingTo(expected);
    }
}
