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
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Payment posting against the two independent ledgers: oldest-first allocation, partial &amp; early payments,
 * overpayment rejection, settlement to COMPLETED, reversal with a reason (restoring balances and reopening the
 * record), and portal/payment filters by record.
 */
class PaymentsIntegrationTest extends IntegrationTestSupport {

    // ------------------------------------------------------------------ provider ledger payments

    @Test
    void providerPaymentAllocationSettlementReversalAndFilters() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Paying Provider", "pay-provider");
        Account otherProvider = createAccount(admin, "FUNDS_PROVIDER", "Bystander Provider", "bystander-provider");
        LocalDate today = Times.today();
        LocalDate dateReceived = today.minusDays(30);
        LocalDate firstDueDate = today.plusDays(5);
        long recordId = createPostedFundsReceived(admin, provider.id(), "30000.00", "0", 3, dateReceived, firstDueDate);

        // ---- Payment 1: partial payment allocated to the oldest installment.
        MockHttpServletResponse p1Response = admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "4000.00", today.minusDays(1), "BANK_TRANSFER"));
        assertThat(p1Response.getStatus()).as(bodyOf(p1Response)).isEqualTo(201);
        JsonNode p1 = json(p1Response);
        long payment1Id = p1.path("id").asLong();
        assertThat(p1.path("systemReference").asText()).matches("PP-\\d{6}");
        assertThat(p1.path("status").asText()).isEqualTo("POSTED");
        assertThat(p1.path("providerUserId").asLong()).isEqualTo(provider.id());
        assertThat(p1.path("providerName").asText()).isEqualTo("Paying Provider");
        assertThat(p1.path("fundsReceivedId").asLong()).isEqualTo(recordId);
        assertThat(p1.path("fundsReceivedReference").asText()).matches("FR-\\d{6}");
        assertThat(p1.path("paymentDate").asText()).isEqualTo(today.minusDays(1).toString());
        assertMoney(p1.path("amount"), "4000.00");
        assertThat(p1.path("method").asText()).isEqualTo("BANK_TRANSFER");
        assertThat(p1.path("createdByName").asText()).isEqualTo("Test Administrator");
        assertThat(p1.path("reversedAt").isMissingNode() || p1.path("reversedAt").isNull()).isTrue();
        assertThat(p1.path("reversalReason").isMissingNode() || p1.path("reversalReason").isNull()).isTrue();
        assertThat(p1.path("allocations")).hasSize(1);
        assertThat(p1.path("allocations").get(0).path("installmentNumber").asInt()).isEqualTo(1);
        assertMoney(p1.path("allocations").get(0).path("amountAllocated"), "4000.00");
        assertThat(p1.path("allocations").get(0).path("reversed").asBoolean()).isFalse();

        JsonNode afterP1 = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertThat(afterP1.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(afterP1.path("totalPaidAmount"), "4000.00");
        assertMoney(afterP1.path("outstandingAmount"), "26000.00");
        assertMoney(afterP1.path("schedule").get(0).path("paidAmount"), "4000.00");
        assertMoney(afterP1.path("schedule").get(0).path("remainingAmount"), "6000.00");
        assertThat(afterP1.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertMoney(afterP1.path("schedule").get(1).path("remainingAmount"), "10000.00");
        assertThat(afterP1.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("UPCOMING");

        // ---- Payment 2: one payment spanning three installments (oldest first).
        long payment2Id = recordProviderPayment(admin, recordId, "18000.00", today);
        JsonNode p2 = json(admin.get("/api/v1/admin/provider-payments/" + payment2Id));
        assertThat(p2.path("allocations")).hasSize(3);
        assertThat(p2.path("allocations").get(0).path("installmentNumber").asInt()).isEqualTo(1);
        assertMoney(p2.path("allocations").get(0).path("amountAllocated"), "6000.00");
        assertThat(p2.path("allocations").get(1).path("installmentNumber").asInt()).isEqualTo(2);
        assertMoney(p2.path("allocations").get(1).path("amountAllocated"), "10000.00");
        assertThat(p2.path("allocations").get(2).path("installmentNumber").asInt()).isEqualTo(3);
        assertMoney(p2.path("allocations").get(2).path("amountAllocated"), "2000.00");

        JsonNode afterP2 = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertThat(afterP2.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(afterP2.path("totalPaidAmount"), "22000.00");
        assertMoney(afterP2.path("outstandingAmount"), "8000.00");
        assertThat(afterP2.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("PAID");
        assertMoney(afterP2.path("schedule").get(0).path("remainingAmount"), "0");
        assertThat(afterP2.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(afterP2.path("schedule").get(2).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertMoney(afterP2.path("schedule").get(2).path("paidAmount"), "2000.00");
        assertMoney(afterP2.path("schedule").get(2).path("remainingAmount"), "8000.00");

        // ---- Overpayment is rejected and leaves the record untouched.
        JsonNode overpay = expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "8000.01", today, "UPI")), 422, "PAYMENT_EXCEEDS_OUTSTANDING");
        assertThat(overpay.path("message").asText()).contains("8000.00");
        expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "9000.00", today, "UPI")), 422, "PAYMENT_EXCEEDS_OUTSTANDING");
        JsonNode stillAfterOverpay = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertMoney(stillAfterOverpay.path("totalPaidAmount"), "22000.00");
        assertMoney(stillAfterOverpay.path("outstandingAmount"), "8000.00");

        // ---- Payment input validation.
        JsonNode futureDate = expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "100.00", today.plusDays(1), "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(futureDate)).contains("paymentDate");
        JsonNode beforeRecord = expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "100.00", dateReceived.minusDays(1), "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(beforeRecord)).contains("paymentDate");
        JsonNode zeroAmount = expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "0.00", today, "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(zeroAmount)).contains("amount");
        JsonNode threeDecimals = expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "100.123", today, "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(threeDecimals)).contains("amount");
        Map<String, Object> badMethod = providerPaymentPayload(recordId, "100.00", today, "CRYPTO");
        expectError(admin.post("/api/v1/admin/provider-payments", badMethod), 400, "MALFORMED_REQUEST");
        Map<String, Object> missingRecord = providerPaymentPayload(recordId, "100.00", today, "UPI");
        missingRecord.remove("fundsReceivedId");
        JsonNode missing = expectError(admin.post("/api/v1/admin/provider-payments", missingRecord), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(missing)).contains("fundsReceivedId");
        expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(99999999L, "100.00", today, "UPI")), 404, "FUNDS_RECEIVED_NOT_FOUND");

        // ---- Payment 3: an early final payment settles the record.
        MockHttpServletResponse p3Response = admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "8000.00", today, "CHEQUE"));
        assertThat(p3Response.getStatus()).as(bodyOf(p3Response)).isEqualTo(201);
        long payment3Id = json(p3Response).path("id").asLong();
        assertThat(json(p3Response).path("allocations")).hasSize(1);
        assertThat(json(p3Response).path("allocations").get(0).path("installmentNumber").asInt()).isEqualTo(3);

        JsonNode settled = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertThat(settled.path("status").asText()).isEqualTo("COMPLETED");
        assertMoney(settled.path("totalPaidAmount"), "30000.00");
        assertMoney(settled.path("outstandingAmount"), "0");
        for (JsonNode line : settled.path("schedule")) {
            assertThat(line.path("paymentStatus").asText()).isEqualTo("PAID");
            assertMoney(line.path("remainingAmount"), "0");
        }
        expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(recordId, "1.00", today, "UPI")), 422, "RECORD_COMPLETED");

        // Provider dashboard reflects settlement in the provider ledger only.
        JsonNode dashboard = json(provider.client().get("/api/v1/provider/dashboard"));
        assertThat(dashboard.path("activeRecords").asLong()).isZero();
        assertThat(dashboard.path("completedRecords").asLong()).isEqualTo(1);
        assertMoney(dashboard.path("totalPaid"), "30000.00");
        assertMoney(dashboard.path("totalOutstanding"), "0");
        assertThat(json(otherProvider.client().get("/api/v1/provider/dashboard")).path("totalPaid").decimalValue())
                .isEqualByComparingTo("0");

        // ---- Reversal validation + per-controller reversal of the final payment.
        expectError(admin.post("/api/v1/admin/provider-payments/" + payment3Id + "/reverse", Map.of("reason", "   ")),
                400, "VALIDATION_ERROR");
        expectError(admin.post("/api/v1/admin/provider-payments/" + payment3Id + "/reverse", Map.of()),
                400, "VALIDATION_ERROR");
        MockHttpServletResponse reversed3 = admin.post("/api/v1/admin/provider-payments/" + payment3Id + "/reverse",
                Map.of("reason", "Cheque bounced"));
        assertThat(reversed3.getStatus()).as(bodyOf(reversed3)).isEqualTo(200);
        JsonNode reversed3Body = json(reversed3);
        assertThat(reversed3Body.path("status").asText()).isEqualTo("REVERSED");
        assertThat(reversed3Body.path("reversalReason").asText()).isEqualTo("Cheque bounced");
        assertThat(reversed3Body.path("reversedAt").asText()).isNotBlank();
        assertThat(reversed3Body.path("reversedByName").asText()).isEqualTo("Test Administrator");
        assertThat(reversed3Body.path("allocations").get(0).path("reversed").asBoolean()).isTrue();

        JsonNode reopened = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertThat(reopened.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(reopened.path("totalPaidAmount"), "22000.00");
        assertMoney(reopened.path("outstandingAmount"), "8000.00");
        JsonNode line3 = reopened.path("schedule").get(2);
        // Payment 2's allocation of 2000 to the third installment remains in force; only payment 3 is reversed.
        assertMoney(line3.path("paidAmount"), "2000.00");
        assertMoney(line3.path("remainingAmount"), "8000.00");
        assertThat(line3.path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        // The payment record itself is preserved (never deleted or edited) with its status changed.
        JsonNode stored3 = json(admin.get("/api/v1/admin/provider-payments/" + payment3Id));
        assertThat(stored3.path("status").asText()).isEqualTo("REVERSED");
        assertMoney(stored3.path("amount"), "8000.00");
        // Double reversal is rejected.
        expectError(admin.post("/api/v1/admin/provider-payments/" + payment3Id + "/reverse", Map.of("reason", "Again")),
                422, "PAYMENT_ALREADY_REVERSED");
        expectError(admin.post("/api/v1/admin/provider-payments/99999999/reverse", Map.of("reason", "Missing")),
                404, "PROVIDER_PAYMENT_NOT_FOUND");

        // ---- Unified reversal endpoint for the multi-installment payment.
        JsonNode reversed2 = json(admin.post("/api/v1/admin/payments/" + payment2Id + "/reverse",
                Map.of("paymentType", "PROVIDER", "reason", "Duplicate posting")));
        assertThat(reversed2.path("status").asText()).isEqualTo("REVERSED");
        assertThat(reversed2.path("reversalReason").asText()).isEqualTo("Duplicate posting");
        for (JsonNode allocation : reversed2.path("allocations")) {
            assertThat(allocation.path("reversed").asBoolean()).isTrue();
        }
        JsonNode afterReversal2 = json(admin.get("/api/v1/admin/funds-received/" + recordId));
        assertThat(afterReversal2.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(afterReversal2.path("totalPaidAmount"), "4000.00");
        assertMoney(afterReversal2.path("outstandingAmount"), "26000.00");
        assertMoney(afterReversal2.path("schedule").get(0).path("paidAmount"), "4000.00");
        assertMoney(afterReversal2.path("schedule").get(0).path("remainingAmount"), "6000.00");
        assertThat(afterReversal2.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertMoney(afterReversal2.path("schedule").get(1).path("paidAmount"), "0");
        assertMoney(afterReversal2.path("schedule").get(1).path("remainingAmount"), "10000.00");
        assertThat(afterReversal2.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("UPCOMING");
        assertMoney(afterReversal2.path("schedule").get(2).path("paidAmount"), "0");
        assertMoney(afterReversal2.path("schedule").get(2).path("remainingAmount"), "10000.00");
        assertThat(afterReversal2.path("schedule").get(2).path("paymentStatus").asText()).isEqualTo("UPCOMING");

        // Unified endpoint validation.
        Map<String, Object> missingReason = new LinkedHashMap<>();
        missingReason.put("paymentType", "PROVIDER");
        JsonNode missingReasonError = expectError(admin.post("/api/v1/admin/payments/" + payment1Id + "/reverse", missingReason),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(missingReasonError)).contains("reason");
        expectError(admin.post("/api/v1/admin/payments/" + payment1Id + "/reverse",
                Map.of("paymentType", "BOTH", "reason", "nope")), 400, "MALFORMED_REQUEST");
        expectError(admin.post("/api/v1/admin/payments/99999999/reverse",
                Map.of("paymentType", "RECIPIENT", "reason", "Missing")), 404, "RECIPIENT_PAYMENT_NOT_FOUND");

        // ---- Listing & portal filters by record.
        long secondRecordId = createPostedFundsReceived(admin, provider.id(), "10000.00", "0", 1, dateReceived, firstDueDate);
        long secondPaymentId = recordProviderPayment(admin, secondRecordId, "1000.00", today);

        JsonNode allForRecord = json(admin.get("/api/v1/admin/provider-payments?fundsReceivedId=" + recordId + "&size=100"));
        assertThat(allForRecord.path("totalElements").asLong()).isEqualTo(3);
        JsonNode reversedForRecord = json(admin.get("/api/v1/admin/provider-payments?fundsReceivedId=" + recordId + "&status=REVERSED"));
        assertThat(reversedForRecord.path("totalElements").asLong()).isEqualTo(2);
        JsonNode postedForRecord = json(admin.get("/api/v1/admin/provider-payments?fundsReceivedId=" + recordId + "&status=POSTED"));
        assertThat(postedForRecord.path("totalElements").asLong()).isEqualTo(1);
        assertThat(postedForRecord.path("content").get(0).path("id").asLong()).isEqualTo(payment1Id);

        JsonNode portalFiltered = json(provider.client().get("/api/v1/provider/payments?fundsReceivedId=" + recordId + "&size=100"));
        assertThat(portalFiltered.path("totalElements").asLong()).isEqualTo(3);
        JsonNode portalSecond = json(provider.client().get("/api/v1/provider/payments?fundsReceivedId=" + secondRecordId + "&size=100"));
        assertThat(portalSecond.path("totalElements").asLong()).isEqualTo(1);
        assertThat(portalSecond.path("content").get(0).path("id").asLong()).isEqualTo(secondPaymentId);
        JsonNode portalAll = json(provider.client().get("/api/v1/provider/payments?size=100"));
        assertThat(portalAll.path("totalElements").asLong()).isEqualTo(4);
        // Another provider cannot see these payments even when guessing the record id.
        JsonNode otherPortal = json(otherProvider.client().get("/api/v1/provider/payments?fundsReceivedId=" + recordId));
        assertThat(otherPortal.path("totalElements").asLong()).isZero();
        expectError(otherProvider.client().get("/api/v1/provider/funds/" + recordId), 404, "FUNDS_RECEIVED_NOT_FOUND");
        expectError(otherProvider.client().get("/api/v1/provider/funds/" + secondRecordId), 404, "FUNDS_RECEIVED_NOT_FOUND");

        // ---- Audit trail and notifications.
        JsonNode recordedAudit = json(admin.get("/api/v1/admin/audit-logs?action=PROVIDER_PAYMENT_RECORDED&entityType=PROVIDER_PAYMENT&size=100"));
        assertThat(recordedAudit.path("totalElements").asLong()).isGreaterThanOrEqualTo(4);
        JsonNode reversedAudit = json(admin.get("/api/v1/admin/audit-logs?action=PAYMENT_REVERSED&entityId=" + payment3Id));
        assertThat(reversedAudit.path("totalElements").asLong()).isEqualTo(1);
        assertThat(reversedAudit.path("content").get(0).path("metadata").path("reason").asText()).isEqualTo("Cheque bounced");

        JsonNode notifications = json(provider.client().get("/api/v1/notifications?size=100")).path("content");
        assertThat(countType(notifications, "PAYMENT_RECORDED")).isEqualTo(4);
        assertThat(countType(notifications, "PAYMENT_REVERSED")).isEqualTo(2);
        // Notifications about the provider's payments never go to an unrelated provider.
        JsonNode otherNotifications = json(otherProvider.client().get("/api/v1/notifications?size=100")).path("content");
        assertThat(countType(otherNotifications, "PAYMENT_RECORDED")).isZero();

        // ---- Payments against records that are not active.
        long draftId = createDraftFundsReceived(admin, provider.id(), "5000.00", "0", 2, dateReceived, firstDueDate);
        expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(draftId, "100.00", today, "UPI")), 422, "RECORD_NOT_ACTIVE");
        assertThat(admin.post("/api/v1/admin/funds-received/" + draftId + "/cancel", null).getStatus()).isEqualTo(200);
        expectError(admin.post("/api/v1/admin/provider-payments",
                providerPaymentPayload(draftId, "100.00", today, "UPI")), 422, "RECORD_NOT_ACTIVE");
    }

    // ------------------------------------------------------------------ recipient ledger payments

    @Test
    void recipientPaymentAllocationReversalAndPortalFilters() {
        ApiClient admin = loginAdmin();
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Paying Recipient", "pay-recipient");
        Account otherRecipient = createAccount(admin, "FUNDS_RECIPIENT", "Bystander Recipient", "bystander-recipient");
        LocalDate today = Times.today();
        LocalDate disbursementDate = today.minusDays(10);
        LocalDate firstDueDate = today.minusDays(2);
        long recordId = createPostedFundsDisbursed(admin, recipient.id(), "20000.00", "0", 2, disbursementDate, firstDueDate);

        // Installment 1 is already past due.
        JsonNode initial = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(initial.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(initial.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("UPCOMING");

        // Partial payment against an overdue installment stays OVERDUE.
        MockHttpServletResponse p1Response = admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "2500.00", today, "UPI"));
        assertThat(p1Response.getStatus()).as(bodyOf(p1Response)).isEqualTo(201);
        JsonNode p1 = json(p1Response);
        long payment1Id = p1.path("id").asLong();
        assertThat(p1.path("systemReference").asText()).matches("RP-\\d{6}");
        assertThat(p1.path("status").asText()).isEqualTo("POSTED");
        assertThat(p1.path("recipientUserId").asLong()).isEqualTo(recipient.id());
        assertThat(p1.path("recipientName").asText()).isEqualTo("Paying Recipient");
        assertThat(p1.path("fundsDisbursedId").asLong()).isEqualTo(recordId);
        assertThat(p1.path("fundsDisbursedReference").asText()).matches("FD-\\d{6}");
        assertThat(p1.path("method").asText()).isEqualTo("UPI");
        assertThat(p1.path("allocations")).hasSize(1);
        assertMoney(p1.path("allocations").get(0).path("amountAllocated"), "2500.00");

        JsonNode afterP1 = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(afterP1.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(afterP1.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertMoney(afterP1.path("schedule").get(0).path("remainingAmount"), "7500.00");
        assertMoney(afterP1.path("totalPaidAmount"), "2500.00");
        assertMoney(afterP1.path("outstandingAmount"), "17500.00");

        // Second payment spans both installments; installment 1 becomes PAID, installment 2 PARTIALLY_PAID.
        long payment2Id = recordRecipientPayment(admin, recordId, "12500.00", today);
        JsonNode p2 = json(admin.get("/api/v1/admin/recipient-payments/" + payment2Id));
        assertThat(p2.path("allocations")).hasSize(2);
        assertMoney(p2.path("allocations").get(0).path("amountAllocated"), "7500.00");
        assertThat(p2.path("allocations").get(0).path("installmentNumber").asInt()).isEqualTo(1);
        assertMoney(p2.path("allocations").get(1).path("amountAllocated"), "5000.00");
        assertThat(p2.path("allocations").get(1).path("installmentNumber").asInt()).isEqualTo(2);

        JsonNode afterP2 = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(afterP2.path("schedule").get(0).path("paymentStatus").asText()).isEqualTo("PAID");
        assertThat(afterP2.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertMoney(afterP2.path("schedule").get(1).path("remainingAmount"), "5000.00");
        assertMoney(afterP2.path("outstandingAmount"), "5000.00");

        // Overpayment.
        JsonNode overpay = expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "5000.01", today, "UPI")), 422, "PAYMENT_EXCEEDS_OUTSTANDING");
        assertThat(overpay.path("errorCode").asText()).isEqualTo("PAYMENT_EXCEEDS_OUTSTANDING");

        // Validation.
        JsonNode futureDate = expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "100.00", today.plusDays(1), "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(futureDate)).contains("paymentDate");
        JsonNode beforeRecord = expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "100.00", disbursementDate.minusDays(1), "UPI")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(beforeRecord)).contains("paymentDate");
        JsonNode zero = expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "0", today, "CASH")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(zero)).contains("amount");
        Map<String, Object> badMethod = recipientPaymentPayload(recordId, "100.00", today, "BARTER");
        expectError(admin.post("/api/v1/admin/recipient-payments", badMethod), 400, "MALFORMED_REQUEST");
        expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(99999999L, "100.00", today, "CASH")), 404, "FUNDS_DISBURSED_NOT_FOUND");

        // Final payment settles the record.
        long payment3Id = recordRecipientPayment(admin, recordId, "5000.00", today);
        JsonNode settled = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(settled.path("status").asText()).isEqualTo("COMPLETED");
        assertMoney(settled.path("totalPaidAmount"), "20000.00");
        assertMoney(settled.path("outstandingAmount"), "0");
        expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(recordId, "1.00", today, "CASH")), 422, "RECORD_COMPLETED");

        // Reversal via the unified endpoint reopens the record and restores the installment.
        MockHttpServletResponse reversed3 = admin.post("/api/v1/admin/payments/" + payment3Id + "/reverse",
                Map.of("paymentType", "RECIPIENT", "reason", "Insufficient funds"));
        assertThat(reversed3.getStatus()).as(bodyOf(reversed3)).isEqualTo(200);
        assertThat(json(reversed3).path("status").asText()).isEqualTo("REVERSED");
        assertThat(json(reversed3).path("reversalReason").asText()).isEqualTo("Insufficient funds");
        JsonNode reopened = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(reopened.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(reopened.path("totalPaidAmount"), "15000.00");
        assertMoney(reopened.path("outstandingAmount"), "5000.00");
        assertThat(reopened.path("schedule").get(1).path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
        assertMoney(reopened.path("schedule").get(1).path("paidAmount"), "5000.00");
        expectError(admin.post("/api/v1/admin/recipient-payments/" + payment3Id + "/reverse", Map.of("reason", "Again")),
                422, "PAYMENT_ALREADY_REVERSED");
        expectError(admin.post("/api/v1/admin/recipient-payments/99999999/reverse", Map.of("reason", "Missing")),
                404, "RECIPIENT_PAYMENT_NOT_FOUND");

        // Per-controller reversal of the first payment rolls back only its allocation (2,500.00).
        MockHttpServletResponse reversed1 = admin.post("/api/v1/admin/recipient-payments/" + payment1Id + "/reverse",
                Map.of("reason", "Wrong record posted"));
        assertThat(reversed1.getStatus()).isEqualTo(200);
        JsonNode reversed1Body = json(reversed1);
        assertThat(reversed1Body.path("status").asText()).isEqualTo("REVERSED");
        assertThat(reversed1Body.path("reversedByName").asText()).isEqualTo("Test Administrator");
        assertThat(reversed1Body.path("allocations").get(0).path("reversed").asBoolean()).isTrue();
        JsonNode afterReversals = json(admin.get("/api/v1/admin/funds-disbursed/" + recordId));
        assertThat(afterReversals.path("status").asText()).isEqualTo("ACTIVE");
        assertMoney(afterReversals.path("totalPaidAmount"), "12500.00");
        assertMoney(afterReversals.path("outstandingAmount"), "7500.00");
        JsonNode line1 = afterReversals.path("schedule").get(0);
        assertMoney(line1.path("paidAmount"), "7500.00");
        assertMoney(line1.path("remainingAmount"), "2500.00");
        assertThat(line1.path("paymentStatus").asText()).isEqualTo("OVERDUE");
        JsonNode line2 = afterReversals.path("schedule").get(1);
        assertMoney(line2.path("paidAmount"), "5000.00");
        assertMoney(line2.path("remainingAmount"), "5000.00");
        assertThat(line2.path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");

        // Records not active reject payments.
        long draftId = createDraftFundsDisbursed(admin, recipient.id(), "4000.00", "0", 2, disbursementDate, today.plusDays(3));
        expectError(admin.post("/api/v1/admin/recipient-payments",
                recipientPaymentPayload(draftId, "100.00", today, "CASH")), 422, "RECORD_NOT_ACTIVE");

        // Listing and portal filters.
        long secondRecordId = createPostedFundsDisbursed(admin, recipient.id(), "6000.00", "0", 1, disbursementDate, today.minusDays(1));
        long secondPaymentId = recordRecipientPayment(admin, secondRecordId, "500.00", today);

        JsonNode adminAll = json(admin.get("/api/v1/admin/recipient-payments?fundsDisbursedId=" + recordId + "&size=100"));
        assertThat(adminAll.path("totalElements").asLong()).isEqualTo(3);
        JsonNode adminReversed = json(admin.get("/api/v1/admin/recipient-payments?fundsDisbursedId=" + recordId + "&status=REVERSED"));
        assertThat(adminReversed.path("totalElements").asLong()).isEqualTo(2);
        assertThat(json(admin.get("/api/v1/admin/recipient-payments?fundsDisbursedId=" + recordId + "&status=POSTED"))
                .path("totalElements").asLong()).isEqualTo(1);

        JsonNode portalFiltered = json(recipient.client().get("/api/v1/recipient/payments?fundsDisbursedId=" + recordId + "&size=100"));
        assertThat(portalFiltered.path("totalElements").asLong()).isEqualTo(3);
        JsonNode portalSecond = json(recipient.client().get("/api/v1/recipient/payments?fundsDisbursedId=" + secondRecordId));
        assertThat(portalSecond.path("totalElements").asLong()).isEqualTo(1);
        assertThat(portalSecond.path("content").get(0).path("id").asLong()).isEqualTo(secondPaymentId);
        assertThat(json(recipient.client().get("/api/v1/recipient/payments?size=100")).path("totalElements").asLong()).isEqualTo(4);
        // Unrelated recipient sees nothing, even with the record id.
        assertThat(json(otherRecipient.client().get("/api/v1/recipient/payments?fundsDisbursedId=" + recordId))
                .path("totalElements").asLong()).isZero();
        expectError(otherRecipient.client().get("/api/v1/recipient/disbursements/" + recordId), 404, "FUNDS_DISBURSED_NOT_FOUND");
        // The recipient's payments never appear in the provider portal.
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Unrelated Provider", "unrelated-provider");
        assertThat(json(provider.client().get("/api/v1/provider/payments?size=100")).path("totalElements").asLong()).isZero();

        // Notifications & audit.
        JsonNode notifications = json(recipient.client().get("/api/v1/notifications?size=100")).path("content");
        assertThat(countType(notifications, "PAYMENT_RECORDED")).isEqualTo(4);
        assertThat(countType(notifications, "PAYMENT_REVERSED")).isEqualTo(2);
        JsonNode audit = json(admin.get("/api/v1/admin/audit-logs?action=PAYMENT_REVERSED&entityType=RECIPIENT_PAYMENT&entityId=" + payment3Id));
        assertThat(audit.path("totalElements").asLong()).isEqualTo(1);
        assertThat(audit.path("content").get(0).path("metadata").path("reason").asText()).isEqualTo("Insufficient funds");
    }

    // ------------------------------------------------------------------ helpers

    private static Map<String, Object> providerPaymentPayload(long fundsReceivedId, String amount, LocalDate paymentDate, String method) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fundsReceivedId", fundsReceivedId);
        payload.put("paymentDate", paymentDate.toString());
        payload.put("amount", new BigDecimal(amount));
        payload.put("reference", "UTR-" + method + "-TEST");
        payload.put("method", method);
        payload.put("remarks", "Integration test payment");
        return payload;
    }

    private static Map<String, Object> recipientPaymentPayload(long fundsDisbursedId, String amount, LocalDate paymentDate, String method) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fundsDisbursedId", fundsDisbursedId);
        payload.put("paymentDate", paymentDate.toString());
        payload.put("amount", new BigDecimal(amount));
        payload.put("reference", "UTR-" + method + "-TEST");
        payload.put("method", method);
        payload.put("remarks", "Integration test payment");
        return payload;
    }

    private static int countType(JsonNode notifications, String type) {
        int count = 0;
        for (JsonNode n : notifications) {
            if (type.equals(n.path("type").asText())) {
                count++;
            }
        }
        return count;
    }

    private static void assertMoney(JsonNode node, String expected) {
        assertThat(node.isNumber()).as("expected numeric money value %s but was %s", expected, node).isTrue();
        assertThat(node.decimalValue()).isEqualByComparingTo(expected);
    }
}
