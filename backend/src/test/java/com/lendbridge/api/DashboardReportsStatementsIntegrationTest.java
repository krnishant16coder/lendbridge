package com.lendbridge.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.lendbridge.common.Times;
import com.lendbridge.support.Account;
import com.lendbridge.support.ApiClient;
import com.lendbridge.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dashboards, admin reports and account statements. Verifies that the provider ledger and the recipient
 * ledger are always reported independently (never netted), that portal views only contain the account's own
 * ledger, that every report renders in JSON/CSV/PDF, and that statement as-of balances are correct.
 */
class DashboardReportsStatementsIntegrationTest extends IntegrationTestSupport {

    private static final String DEFAULT_ORG = "LendBridge Financial Services";

    // ------------------------------------------------------------------ dashboards

    @Test
    void portalDashboardsAndAdminDashboardReflectIndependentLedgers() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Dashboard Provider", "dash-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Dashboard Recipient", "dash-recipient");
        LocalDate today = Times.today();

        LocalDate providerStart = today.minusDays(40);
        LocalDate providerFirstDue = today.minusDays(10);
        JsonNode providerRecord = postFundsReceived(admin, createDraftFundsReceived(admin, provider.id(),
                "30000.00", "0", 3, providerStart, providerFirstDue));
        String providerRef = providerRecord.path("reference").asText();

        LocalDate recipientStart = today.minusDays(15);
        LocalDate recipientFirstDue = today.minusDays(3);
        JsonNode recipientRecord = postFundsDisbursed(admin, createDraftFundsDisbursed(admin, recipient.id(),
                "20000.00", "0", 2, recipientStart, recipientFirstDue));
        String recipientRef = recipientRecord.path("reference").asText();

        // Provider ledger: 4,000 posted, then 10,000 posted and reversed. Net posted = 4,000.
        long pp1 = recordProviderPayment(admin, providerRecord.path("id").asLong(), "4000.00", today.minusDays(20));
        long pp2 = recordProviderPayment(admin, providerRecord.path("id").asLong(), "10000.00", today.minusDays(5));
        MockHttpServletResponse reversePp2 = admin.post("/api/v1/admin/provider-payments/" + pp2 + "/reverse",
                Map.of("reason", "Duplicate debit"));
        assertThat(reversePp2.getStatus()).as(bodyOf(reversePp2)).isEqualTo(200);

        // Recipient ledger: 2,000 posted against an overdue installment.
        long rp1 = recordRecipientPayment(admin, recipientRecord.path("id").asLong(), "2000.00", today.minusDays(1));

        List<LocalDate> providerDates = expectedDueDates(providerFirstDue, 3);
        BigDecimal[] providerRemaining = {new BigDecimal("6000.00"), new BigDecimal("10000.00"), new BigDecimal("10000.00")};
        BigDecimal providerDueSoon = BigDecimal.ZERO;
        long providerDueSoonCount = 0;
        for (int i = 1; i < 3; i++) {
            if (!providerDates.get(i).isBefore(today) && !providerDates.get(i).isAfter(today.plusDays(30))) {
                providerDueSoon = providerDueSoon.add(providerRemaining[i]);
                providerDueSoonCount++;
            }
        }

        List<LocalDate> recipientDates = expectedDueDates(recipientFirstDue, 2);
        BigDecimal[] recipientRemaining = {new BigDecimal("8000.00"), new BigDecimal("10000.00")};
        BigDecimal recipientDueSoon = BigDecimal.ZERO;
        long recipientDueSoonCount = 0;
        for (int i = 1; i < 2; i++) {
            if (!recipientDates.get(i).isBefore(today) && !recipientDates.get(i).isAfter(today.plusDays(30))) {
                recipientDueSoon = recipientDueSoon.add(recipientRemaining[i]);
                recipientDueSoonCount++;
            }
        }
        // Sanity: the chosen dates produce one due-soon installment in each ledger.
        assertThat(providerDueSoonCount).isEqualTo(1);
        assertThat(recipientDueSoonCount).isEqualTo(1);

        // ---------------- Provider portal dashboard
        MockHttpServletResponse providerDashResponse = provider.client().get("/api/v1/provider/dashboard");
        assertThat(providerDashResponse.getStatus()).isEqualTo(200);
        JsonNode pd = json(providerDashResponse);
        assertThat(pd.path("asOf").asText()).isEqualTo(today.toString());
        assertThat(pd.path("ledger").asText()).isEqualTo("PROVIDER");
        assertThat(pd.path("currencyCode").asText()).isEqualTo("INR");
        assertThat(pd.path("currencySymbol").asText()).isEqualTo("INR");
        assertThat(pd.path("dueSoonDays").asInt()).isEqualTo(30);
        assertThat(pd.path("dueReminderDays").asInt()).isEqualTo(7);
        assertThat(pd.path("activeRecords").asLong()).isEqualTo(1);
        assertThat(pd.path("completedRecords").asLong()).isZero();
        assertThat(pd.path("totalRecords").asLong()).isEqualTo(1);
        assertMoney(pd.path("totalPrincipalPosted"), "30000.00");
        assertMoney(pd.path("totalPaid"), "4000.00");
        assertMoney(pd.path("totalOutstanding"), "26000.00");
        assertMoney(pd.path("principalOutstanding"), "26000.00");
        assertMoney(pd.path("accruedOutstanding"), "0");
        assertMoney(pd.path("overdueAmount"), "6000.00");
        assertThat(pd.path("overdueCount").asLong()).isEqualTo(1);
        assertMoney(pd.path("dueSoonAmount"), providerDueSoon.toPlainString());
        assertThat(pd.path("dueSoonCount").asLong()).isEqualTo(1);
        assertThat(pd.path("nextDueDate").asText()).isEqualTo(providerFirstDue.toString());
        assertMoney(pd.path("nextDueAmount"), "6000.00");
        assertMoney(pd.path("paidLast30Days"), "4000.00");
        JsonNode monthlyPaid = pd.path("monthlyPaid");
        assertThat(monthlyPaid).hasSize(6);
        assertThat(monthlyPaid.get(5).path("month").asText()).isEqualTo(YearMonth.from(today).toString());
        BigDecimal currentMonthPaid = BigDecimal.ZERO;
        for (JsonNode point : monthlyPaid) {
            if (point.path("month").asText().equals(YearMonth.from(today.minusDays(20)).toString())) {
                currentMonthPaid = currentMonthPaid.add(point.path("amount").decimalValue());
            }
        }
        // The 4,000 posted payment (20 days ago) falls inside the 6-month window.
        assertThat(currentMonthPaid).isGreaterThanOrEqualTo(new BigDecimal("4000.00"));

        JsonNode providerUpcoming = pd.path("upcomingDues");
        assertThat(providerUpcoming.size()).isBetween(1, 6);
        for (JsonNode due : providerUpcoming) {
            assertThat(due.path("ledger").asText()).isEqualTo("PROVIDER");
            assertThat(due.path("accountUserId").asLong()).isEqualTo(provider.id());
        }
        JsonNode firstDue = providerUpcoming.get(0);
        assertThat(firstDue.path("recordId").asLong()).isEqualTo(providerRecord.path("id").asLong());
        assertThat(firstDue.path("recordReference").asText()).isEqualTo(providerRef);
        assertThat(firstDue.path("installmentNumber").asInt()).isEqualTo(1);
        assertThat(firstDue.path("dueDate").asText()).isEqualTo(providerFirstDue.toString());
        assertMoney(firstDue.path("scheduledAmount"), "10000.00");
        assertMoney(firstDue.path("paidAmount"), "4000.00");
        assertMoney(firstDue.path("remainingAmount"), "6000.00");
        assertThat(firstDue.path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(firstDue.path("daysOverdue").asLong()).isEqualTo(10);

        JsonNode providerRecent = pd.path("recentPayments");
        assertThat(providerRecent.size()).isEqualTo(2);
        // Newest payment date first: the reversed 10,000 payment (5 days ago) precedes the posted 4,000 (20 days ago).
        JsonNode newest = providerRecent.get(0);
        assertThat(newest.path("ledger").asText()).isEqualTo("PROVIDER");
        assertThat(newest.path("paymentId").asLong()).isEqualTo(pp2);
        assertThat(newest.path("systemReference").asText()).matches("PP-\\d{6}");
        assertThat(newest.path("recordId").asLong()).isEqualTo(providerRecord.path("id").asLong());
        assertThat(newest.path("recordReference").asText()).isEqualTo(providerRef);
        assertMoney(newest.path("amount"), "10000.00");
        assertThat(newest.path("method").asText()).isEqualTo("BANK_TRANSFER");
        assertThat(newest.path("status").asText()).isEqualTo("REVERSED");
        assertThat(newest.path("paymentDate").asText()).isEqualTo(today.minusDays(5).toString());
        JsonNode older = providerRecent.get(1);
        assertThat(older.path("paymentId").asLong()).isEqualTo(pp1);
        assertMoney(older.path("amount"), "4000.00");
        assertThat(older.path("status").asText()).isEqualTo("POSTED");

        // ---------------- Recipient portal dashboard
        JsonNode rd = json(recipient.client().get("/api/v1/recipient/dashboard"));
        assertThat(rd.path("ledger").asText()).isEqualTo("RECIPIENT");
        assertThat(rd.path("totalRecords").asLong()).isEqualTo(1);
        assertThat(rd.path("activeRecords").asLong()).isEqualTo(1);
        assertMoney(rd.path("totalPrincipalPosted"), "20000.00");
        assertMoney(rd.path("totalPaid"), "2000.00");
        assertMoney(rd.path("totalOutstanding"), "18000.00");
        assertMoney(rd.path("overdueAmount"), "8000.00");
        assertThat(rd.path("overdueCount").asLong()).isEqualTo(1);
        assertMoney(rd.path("dueSoonAmount"), recipientDueSoon.toPlainString());
        assertThat(rd.path("dueSoonCount").asLong()).isEqualTo(1);
        assertThat(rd.path("nextDueDate").asText()).isEqualTo(recipientFirstDue.toString());
        assertMoney(rd.path("nextDueAmount"), "8000.00");
        assertMoney(rd.path("paidLast30Days"), "2000.00");
        assertThat(rd.path("monthlyPaid")).hasSize(6);
        for (JsonNode due : rd.path("upcomingDues")) {
            assertThat(due.path("ledger").asText()).isEqualTo("RECIPIENT");
            assertThat(due.path("accountUserId").asLong()).isEqualTo(recipient.id());
        }
        assertThat(rd.path("upcomingDues").get(0).path("recordReference").asText()).isEqualTo(recipientRef);
        assertThat(rd.path("upcomingDues").get(0).path("daysOverdue").asLong()).isEqualTo(3);
        JsonNode recipientRecent = rd.path("recentPayments");
        assertThat(recipientRecent).hasSize(1);
        assertThat(recipientRecent.get(0).path("ledger").asText()).isEqualTo("RECIPIENT");
        assertThat(recipientRecent.get(0).path("paymentId").asLong()).isEqualTo(rp1);
        assertThat(recipientRecent.get(0).path("systemReference").asText()).matches("RP-\\d{6}");
        assertMoney(recipientRecent.get(0).path("amount"), "2000.00");
        assertThat(recipientRecent.get(0).path("status").asText()).isEqualTo("POSTED");

        // The provider dashboard never shows recipient-ledger data and vice versa.
        assertThat(pd.toString()).doesNotContain(recipientRef).doesNotContain("RECIPIENT");
        assertThat(rd.toString()).doesNotContain(providerRef).doesNotContain("PROVIDER");

        // ---------------- Account context endpoints
        JsonNode providerAccount = json(provider.client().get("/api/v1/provider/account"));
        assertThat(providerAccount.path("ledger").asText()).isEqualTo("PROVIDER");
        assertThat(providerAccount.path("profile").path("email").asText()).isEqualTo(provider.email());
        assertThat(providerAccount.path("profile").path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        assertThat(providerAccount.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
        assertThat(providerAccount.path("currencyCode").asText()).isEqualTo("INR");
        assertThat(providerAccount.path("dueSoonDays").asInt()).isEqualTo(30);
        assertThat(providerAccount.path("dueReminderDays").asInt()).isEqualTo(7);
        assertThat(providerAccount.path("supportEmail").asText()).isEqualTo("support@lendbridge.local");
        JsonNode recipientAccount = json(recipient.client().get("/api/v1/recipient/account"));
        assertThat(recipientAccount.path("ledger").asText()).isEqualTo("RECIPIENT");
        assertThat(recipientAccount.path("profile").path("role").asText()).isEqualTo("FUNDS_RECIPIENT");
        // Role isolation on account endpoints.
        expectError(provider.client().get("/api/v1/recipient/account"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/provider/account"), 403, "FORBIDDEN");
        expectError(admin.get("/api/v1/provider/dashboard"), 403, "FORBIDDEN");

        // ---------------- Admin dashboard
        MockHttpServletResponse adminDashResponse = admin.get("/api/v1/admin/dashboard");
        assertThat(adminDashResponse.getStatus()).isEqualTo(200);
        JsonNode ad = json(adminDashResponse);
        assertThat(ad.path("asOf").asText()).isEqualTo(today.toString());
        assertThat(ad.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
        assertThat(ad.path("currencyCode").asText()).isEqualTo("INR");
        assertThat(ad.path("currencySymbol").asText()).isEqualTo("INR");
        assertThat(ad.path("dueSoonDays").asInt()).isEqualTo(30);
        assertThat(ad.path("dueReminderDays").asInt()).isEqualTo(7);
        JsonNode users = ad.path("users");
        assertThat(users.path("totalUsers").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(users.path("admins").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(users.path("providers").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(users.path("recipients").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(users.path("activeUsers").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(users.path("pendingKyc").asLong()).isGreaterThanOrEqualTo(0);

        JsonNode providerLedger = ad.path("providerLedger");
        JsonNode recipientLedger = ad.path("recipientLedger");
        assertThat(providerLedger.path("totalOutstanding").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("26000.00"));
        assertThat(recipientLedger.path("totalOutstanding").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("18000.00"));
        assertThat(providerLedger.path("totalPaid").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("4000.00"));
        assertThat(recipientLedger.path("totalPaid").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("2000.00"));
        assertThat(providerLedger.path("activeRecords").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(recipientLedger.path("activeRecords").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(providerLedger.path("overdueAmount").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("6000.00"));
        assertThat(recipientLedger.path("overdueAmount").decimalValue()).isGreaterThanOrEqualTo(new BigDecimal("8000.00"));
        // The two ledgers are independent totals, never netted against one another.
        JsonNode outstandingReport = json(admin.get("/api/v1/admin/reports/outstanding"));
        assertThat(providerLedger.path("totalOutstanding").decimalValue())
                .isEqualByComparingTo(summaryMoney(outstandingReport, "Outstanding to providers"));
        assertThat(recipientLedger.path("totalOutstanding").decimalValue())
                .isEqualByComparingTo(summaryMoney(outstandingReport, "Outstanding from recipients"));
        assertThat(providerLedger.path("overdueAmount").decimalValue())
                .isEqualByComparingTo(summaryMoney(outstandingReport, "Overdue to providers"));
        assertThat(recipientLedger.path("overdueAmount").decimalValue())
                .isEqualByComparingTo(summaryMoney(outstandingReport, "Overdue from recipients"));
        assertThat(providerLedger.path("totalOutstanding").decimalValue())
                .isNotEqualByComparingTo(providerLedger.path("totalOutstanding").decimalValue()
                        .subtract(recipientLedger.path("totalOutstanding").decimalValue()));

        JsonNode monthlyFlows = ad.path("monthlyFlows");
        assertThat(monthlyFlows).hasSize(12);
        assertThat(monthlyFlows.get(11).path("month").asText()).isEqualTo(YearMonth.from(today).toString());
        for (JsonNode point : monthlyFlows) {
            assertThat(point.has("fundsReceived")).isTrue();
            assertThat(point.has("fundsDisbursed")).isTrue();
            assertThat(point.has("providerPayments")).isTrue();
            assertThat(point.has("recipientPayments")).isTrue();
        }
        // Admin lists are capped at 8 rows each; the shared test database already contains data from other
        // test classes, so only structural invariants and ledger tagging are asserted here.
        JsonNode adminUpcoming = ad.path("upcomingDues");
        assertThat(adminUpcoming.size()).isBetween(1, 8);
        for (JsonNode row : adminUpcoming) {
            assertThat(row.path("ledger").asText()).isIn("PROVIDER", "RECIPIENT");
            assertThat(row.path("recordReference").asText()).isNotBlank();
            assertThat(row.path("dueDate").asText()).isNotBlank();
            assertThat(row.path("remainingAmount").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        }
        JsonNode adminOverdue = ad.path("overdueInstallments");
        assertThat(adminOverdue.size()).isBetween(1, 8);
        for (JsonNode row : adminOverdue) {
            String rowLedger = row.path("ledger").asText();
            assertThat(rowLedger).isIn("PROVIDER", "RECIPIENT");
            String expectedPrefix = rowLedger.equals("PROVIDER") ? "FR-" : "FD-";
            assertThat(row.path("recordReference").asText()).startsWith(expectedPrefix);
            assertThat(LocalDate.parse(row.path("dueDate").asText())).isBefore(today);
            assertThat(row.path("daysOverdue").asLong()).isPositive();
        }
        JsonNode adminRecent = ad.path("recentPayments");
        assertThat(adminRecent.size()).isBetween(1, 8);
        for (JsonNode row : adminRecent) {
            String rowLedger = row.path("ledger").asText();
            assertThat(rowLedger).isIn("PROVIDER", "RECIPIENT");
            String expectedPaymentPrefix = rowLedger.equals("PROVIDER") ? "PP-" : "RP-";
            assertThat(row.path("systemReference").asText()).startsWith(expectedPaymentPrefix);
            assertThat(row.path("amount").decimalValue()).isGreaterThan(BigDecimal.ZERO);
        }
        assertThat(ad.path("recentActivity").size()).isBetween(1, 8);
        JsonNode latestActivity = ad.path("recentActivity").get(0);
        assertThat(latestActivity.path("action").asText()).isNotBlank();
        assertThat(latestActivity.path("actorEmail").asText()).isNotBlank();
        assertThat(latestActivity.path("createdAt").asText()).isNotBlank();
        // Admin-only endpoints.
        expectError(provider.client().get("/api/v1/admin/dashboard"), 403, "FORBIDDEN");
        expectError(anon().get("/api/v1/admin/dashboard"), 401, "UNAUTHENTICATED");
    }

    // ------------------------------------------------------------------ admin reports

    @Test
    void adminReportsEndpointsFiltersFormatsAndValidation() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Report Provider", "report-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Report Recipient", "report-recipient");
        LocalDate today = Times.today();
        LocalDate periodFrom = today.minusDays(60);

        // Provider ledger: posted 12,000 record, a posted 3,000 payment and a reversed 1,000 payment.
        JsonNode providerRecord = postFundsReceived(admin, createDraftFundsReceived(admin, provider.id(),
                "12000.00", "0", 2, today.minusDays(5), today.plusDays(5)));
        long providerRecordId = providerRecord.path("id").asLong();
        String providerRecordRef = providerRecord.path("reference").asText();
        Map<String, Object> providerPayment = new LinkedHashMap<>();
        providerPayment.put("fundsReceivedId", providerRecordId);
        providerPayment.put("paymentDate", today.toString());
        providerPayment.put("amount", new BigDecimal("3000.00"));
        providerPayment.put("reference", "UTR-REPORT-POSTED");
        providerPayment.put("method", "BANK_TRANSFER");
        providerPayment.put("remarks", "Posted payment for report");
        MockHttpServletResponse createdPp = admin.post("/api/v1/admin/provider-payments", providerPayment);
        assertThat(createdPp.getStatus()).as(bodyOf(createdPp)).isEqualTo(201);
        long postedPpId = json(createdPp).path("id").asLong();
        Map<String, Object> reversal = new LinkedHashMap<>(providerPayment);
        reversal.put("amount", new BigDecimal("1000.00"));
        reversal.put("reference", "UTR-REPORT-REVERSED");
        MockHttpServletResponse createdReversedPp = admin.post("/api/v1/admin/provider-payments", reversal);
        assertThat(createdReversedPp.getStatus()).as(bodyOf(createdReversedPp)).isEqualTo(201);
        long reversedPpId = json(createdReversedPp).path("id").asLong();
        assertThat(admin.post("/api/v1/admin/provider-payments/" + reversedPpId + "/reverse",
                Map.of("reason", "Report test reversal")).getStatus()).isEqualTo(200);

        // Recipient ledger: posted 9,000 record, first installment overdue by two days, 1,500 posted payment.
        JsonNode recipientRecord = postFundsDisbursed(admin, createDraftFundsDisbursed(admin, recipient.id(),
                "9000.00", "0", 2, today.minusDays(4), today.minusDays(2)));
        long recipientRecordId = recipientRecord.path("id").asLong();
        String recipientRecordRef = recipientRecord.path("reference").asText();
        long postedRpId = recordRecipientPayment(admin, recipientRecordId, "1500.00", today);

        // KYC for the provider, approved so the KYC report has a masked identity number to verify.
        Map<String, String> kycFields = new LinkedHashMap<>();
        kycFields.put("fullName", "Report Provider Legal Name");
        kycFields.put("dateOfBirth", "1988-04-12");
        kycFields.put("phone", "+91 98765 43210");
        kycFields.put("address", "1 Report Street, Bengaluru 560001");
        kycFields.put("idDocumentType", "PASSPORT");
        kycFields.put("idDocumentNumber", "P1234567");
        byte[] pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
        MockHttpServletResponse submitted = provider.client().postMultipart("/api/v1/kyc/me", kycFields,
                List.of(new org.springframework.mock.web.MockMultipartFile("documents", "report-id.pdf", "application/pdf", pdfBytes)));
        assertThat(submitted.getStatus()).as(bodyOf(submitted)).isEqualTo(200);
        long kycId = json(submitted).path("id").asLong();
        assertThat(admin.patch("/api/v1/admin/kyc/" + kycId + "/approve", null).getStatus()).isEqualTo(200);

        // ---------------- all twelve report endpoints return JSON by default
        Map<String, String> reportTypes = new LinkedHashMap<>();
        reportTypes.put("overview", "overview");
        reportTypes.put("collections", "collections");
        reportTypes.put("outstanding", "outstanding");
        reportTypes.put("overdue", "overdue");
        reportTypes.put("funds-received", "funds-received");
        reportTypes.put("funds-disbursed", "funds-disbursed");
        reportTypes.put("provider-payments", "provider-payments");
        reportTypes.put("recipient-payments", "recipient-payments");
        reportTypes.put("due-schedules", "due-schedules");
        reportTypes.put("users", "users");
        reportTypes.put("kyc", "kyc");
        reportTypes.put("audit", "audit");
        for (Map.Entry<String, String> entry : reportTypes.entrySet()) {
            MockHttpServletResponse response = admin.get("/api/v1/admin/reports/" + entry.getKey()
                    + "?from=" + periodFrom + "&to=" + today);
            assertThat(response.getStatus()).as("report %s; body=%s", entry.getKey(), bodyOf(response)).isEqualTo(200);
            assertThat(response.getContentType()).startsWith("application/json");
            assertThat(response.getHeader("Cache-Control")).contains("no-store");
            JsonNode report = json(response);
            assertThat(report.path("reportType").asText()).isEqualTo(entry.getValue());
            assertThat(report.path("title").asText()).isNotBlank();
            assertThat(report.path("subtitle").asText()).isNotBlank();
            assertThat(report.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
            assertThat(report.path("currencyCode").asText()).isEqualTo("INR");
            assertThat(report.path("generatedAt").asText()).isNotBlank();
            assertThat(report.path("summary")).isNotEmpty();
            assertThat(report.path("columns")).isNotEmpty();
            assertThat(report.path("rows").isArray()).isTrue();
        }

        // ---------------- overview
        JsonNode overview = json(admin.get("/api/v1/admin/reports/overview?from=" + periodFrom + "&to=" + today));
        assertThat(overview.path("from").asText()).isEqualTo(periodFrom.toString());
        assertThat(overview.path("to").asText()).isEqualTo(today.toString());
        boolean providerSection = false, recipientSection = false;
        for (JsonNode row : overview.path("rows")) {
            if ("Funds Providers".equals(row.path("section").asText())) providerSection = true;
            if ("Funds Recipients".equals(row.path("section").asText())) recipientSection = true;
        }
        assertThat(providerSection).isTrue();
        assertThat(recipientSection).isTrue();
        assertThat(overview.path("subtitle").asText()).contains("never netted");
        // Summary values are formatted display strings with the configured currency symbol.
        assertThat(summaryText(overview, "Funds received (principal) in period")).startsWith("INR ");
        assertThat(summaryMoney(overview, "Outstanding to providers (current)")).isGreaterThanOrEqualTo(new BigDecimal("9000.00"));

        // ---------------- collections (POSTED by default, REVERSED with status filter, ALL with status=null is not exposed)
        JsonNode collections = json(admin.get("/api/v1/admin/reports/collections?from=" + periodFrom + "&to=" + today));
        JsonNode colPostedProvider = findRow(collections.path("rows"), "ledger", "PROVIDER", "recordReference", providerRecordRef, "externalReference", "UTR-REPORT-POSTED");
        assertThat(colPostedProvider).as("posted provider payment row").isNotNull();
        assertMoney(colPostedProvider.path("amount"), "3000.00");
        assertThat(colPostedProvider.path("status").asText()).isEqualTo("POSTED");
        assertThat(colPostedProvider.path("paymentReference").asText()).matches("PP-\\d{6}");
        assertThat(findRow(collections.path("rows"), "ledger", "PROVIDER", "externalReference", "UTR-REPORT-REVERSED"))
                .as("reversed payment must be excluded from default POSTED collections").isNull();
        JsonNode colPostedRecipient = findRow(collections.path("rows"), "ledger", "RECIPIENT", "recordReference", recipientRecordRef);
        assertThat(colPostedRecipient).isNotNull();
        assertMoney(colPostedRecipient.path("amount"), "1500.00");
        assertThat(colPostedRecipient.path("paymentReference").asText()).matches("RP-\\d{6}");
        JsonNode collectionsReversed = json(admin.get("/api/v1/admin/reports/collections?from=" + periodFrom + "&to=" + today + "&status=REVERSED"));
        assertThat(collectionsReversed.path("filters").path("status").asText()).isEqualTo("REVERSED");
        JsonNode colReversedRow = findRow(collectionsReversed.path("rows"), "ledger", "PROVIDER", "externalReference", "UTR-REPORT-REVERSED");
        assertThat(colReversedRow).isNotNull();
        assertMoney(colReversedRow.path("amount"), "1000.00");
        assertThat(colReversedRow.path("status").asText()).isEqualTo("REVERSED");
        assertThat(findRow(collectionsReversed.path("rows"), "externalReference", "UTR-REPORT-POSTED")).isNull();

        // ---------------- outstanding
        JsonNode outstandingProvider = json(admin.get("/api/v1/admin/reports/outstanding?ledger=PROVIDER"));
        assertThat(outstandingProvider.path("filters").path("ledger").asText()).isEqualTo("PROVIDER");
        for (JsonNode row : outstandingProvider.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("PROVIDER");
        }
        JsonNode outProviderRow = findRow(outstandingProvider.path("rows"), "recordReference", providerRecordRef);
        assertThat(outProviderRow).isNotNull();
        assertMoney(outProviderRow.path("principal"), "12000.00");
        assertMoney(outProviderRow.path("totalPaid"), "3000.00");
        assertMoney(outProviderRow.path("outstanding"), "9000.00");
        assertMoney(outProviderRow.path("overdue"), "0");
        assertThat(outProviderRow.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(outProviderRow.path("accountEmail").asText()).isEqualTo(provider.email());
        assertThat(outProviderRow.path("accountName").asText()).isEqualTo("Report Provider");
        assertThat(findRow(outstandingProvider.path("rows"), "recordReference", recipientRecordRef)).isNull();

        JsonNode outstandingRecipient = json(admin.get("/api/v1/admin/reports/outstanding?ledger=RECIPIENT"));
        for (JsonNode row : outstandingRecipient.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("RECIPIENT");
        }
        JsonNode outRecipientRow = findRow(outstandingRecipient.path("rows"), "recordReference", recipientRecordRef);
        assertThat(outRecipientRow).isNotNull();
        assertMoney(outRecipientRow.path("outstanding"), "7500.00");
        assertMoney(outRecipientRow.path("overdue"), "3000.00");
        assertThat(outRecipientRow.path("nextDueDate").asText()).isEqualTo(today.minusDays(2).toString());
        assertThat(findRow(outstandingRecipient.path("rows"), "recordReference", providerRecordRef)).isNull();
        JsonNode outstandingAll = json(admin.get("/api/v1/admin/reports/outstanding"));
        assertThat(findRow(outstandingAll.path("rows"), "recordReference", providerRecordRef)).isNotNull();
        assertThat(findRow(outstandingAll.path("rows"), "recordReference", recipientRecordRef)).isNotNull();

        // ---------------- overdue
        JsonNode overdueRecipient = json(admin.get("/api/v1/admin/reports/overdue?ledger=RECIPIENT"));
        for (JsonNode row : overdueRecipient.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("RECIPIENT");
            assertThat(row.path("remainingAmount").decimalValue()).isGreaterThan(BigDecimal.ZERO);
            assertThat(row.path("daysOverdue").asLong()).isGreaterThan(0);
        }
        JsonNode overdueRow = findRow(overdueRecipient.path("rows"), "recordReference", recipientRecordRef);
        assertThat(overdueRow).isNotNull();
        assertThat(overdueRow.path("installmentNumber").asInt()).isEqualTo(1);
        assertMoney(overdueRow.path("remainingAmount"), "3000.00");
        assertThat(overdueRow.path("daysOverdue").asLong()).isEqualTo(2);
        JsonNode overdueProvider = json(admin.get("/api/v1/admin/reports/overdue?ledger=PROVIDER"));
        for (JsonNode row : overdueProvider.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("PROVIDER");
        }
        assertThat(findRow(overdueProvider.path("rows"), "recordReference", recipientRecordRef)).isNull();

        // ---------------- funds received / disbursed registers
        JsonNode fundsReceived = json(admin.get("/api/v1/admin/reports/funds-received?from=" + periodFrom + "&to=" + today));
        JsonNode frRow = findRow(fundsReceived.path("rows"), "reference", providerRecordRef);
        assertThat(frRow).isNotNull();
        assertMoney(frRow.path("amountProvided"), "12000.00");
        assertThat(frRow.path("providerEmail").asText()).isEqualTo(provider.email());
        assertThat(frRow.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(findRow(fundsReceived.path("rows"), "reference", recipientRecordRef)).isNull();
        JsonNode fundsDisbursed = json(admin.get("/api/v1/admin/reports/funds-disbursed?from=" + periodFrom + "&to=" + today));
        JsonNode fdRow = findRow(fundsDisbursed.path("rows"), "reference", recipientRecordRef);
        assertThat(fdRow).isNotNull();
        assertMoney(fdRow.path("amountDisbursed"), "9000.00");
        assertThat(fdRow.path("recipientEmail").asText()).isEqualTo(recipient.email());
        assertThat(findRow(fundsDisbursed.path("rows"), "reference", providerRecordRef)).isNull();

        // ---------------- payment registers
        JsonNode providerPayments = json(admin.get("/api/v1/admin/reports/provider-payments?from=" + periodFrom + "&to=" + today));
        JsonNode ppPostedRow = findRow(providerPayments.path("rows"), "externalReference", "UTR-REPORT-POSTED");
        assertThat(ppPostedRow).isNotNull();
        assertThat(ppPostedRow.path("status").asText()).isEqualTo("POSTED");
        assertThat(ppPostedRow.path("reference").asText()).matches("PP-\\d{6}");
        JsonNode ppReversedRow = findRow(providerPayments.path("rows"), "externalReference", "UTR-REPORT-REVERSED");
        assertThat(ppReversedRow).isNotNull();
        assertThat(ppReversedRow.path("status").asText()).isEqualTo("REVERSED");
        assertThat(ppReversedRow.path("reversalReason").asText()).isEqualTo("Report test reversal");
        assertThat(ppReversedRow.path("reversedBy").asText()).isEqualTo("Test Administrator");
        JsonNode providerPaymentsPosted = json(admin.get("/api/v1/admin/reports/provider-payments?from=" + periodFrom
                + "&to=" + today + "&status=POSTED"));
        assertThat(findRow(providerPaymentsPosted.path("rows"), "externalReference", "UTR-REPORT-REVERSED")).isNull();
        JsonNode recipientPayments = json(admin.get("/api/v1/admin/reports/recipient-payments?from=" + periodFrom + "&to=" + today));
        JsonNode rpRow = findRow(recipientPayments.path("rows"), "reference", String.format("RP-%06d", postedRpId));
        assertThat(rpRow).isNotNull();
        assertThat(rpRow.path("recordReference").asText()).isEqualTo(recipientRecordRef);
        assertMoney(rpRow.path("amount"), "1500.00");
        assertThat(rpRow.path("status").asText()).isEqualTo("POSTED");

        // ---------------- due schedules
        JsonNode dueProviderUpcoming = json(admin.get("/api/v1/admin/reports/due-schedules?ledger=PROVIDER&status=UPCOMING"));
        for (JsonNode row : dueProviderUpcoming.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("PROVIDER");
            assertThat(row.path("paymentStatus").asText()).isEqualTo("UPCOMING");
        }
        JsonNode dueRecipientOverdue = json(admin.get("/api/v1/admin/reports/due-schedules?ledger=RECIPIENT&status=OVERDUE"));
        JsonNode dueRow = findRow(dueRecipientOverdue.path("rows"), "recordReference", recipientRecordRef);
        assertThat(dueRow).isNotNull();
        assertThat(dueRow.path("installmentNumber").asInt()).isEqualTo(1);
        assertThat(dueRow.path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(dueRow.path("daysOverdue").asLong()).isEqualTo(2);
        assertMoney(dueRow.path("remainingAmount"), "3000.00");
        for (JsonNode row : dueRecipientOverdue.path("rows")) {
            assertThat(row.path("ledger").asText()).isEqualTo("RECIPIENT");
        }

        // ---------------- users and KYC reports
        // The users report returns all providers (it has no free-text filter); our provider must be listed.
        JsonNode usersReport = json(admin.get("/api/v1/admin/reports/users?role=FUNDS_PROVIDER"));
        for (JsonNode row : usersReport.path("rows")) {
            assertThat(row.path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        }
        JsonNode userRow = findRow(usersReport.path("rows"), "email", provider.email());
        assertThat(userRow).isNotNull();
        assertThat(userRow.path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        assertThat(userRow.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(userRow.path("kycStatus").asText()).isEqualTo("APPROVED");
        assertThat(usersReport.toString()).doesNotContain("passwordHash").doesNotContain("password");

        JsonNode kycReport = json(admin.get("/api/v1/admin/reports/kyc?status=APPROVED"));
        JsonNode kycRow = findRow(kycReport.path("rows"), "userEmail", provider.email());
        assertThat(kycRow).isNotNull();
        assertThat(kycRow.path("idDocumentNumber").asText()).isEqualTo("XXXX4567");
        assertThat(kycRow.path("idDocumentNumber").asText()).doesNotContain("P1234567");
        assertThat(kycRow.path("status").asText()).isEqualTo("APPROVED");
        assertThat(kycReport.toString()).doesNotContain("P1234567");

        // ---------------- audit report
        JsonNode auditReport = json(admin.get("/api/v1/admin/reports/audit?action=PROVIDER_PAYMENT_RECORDED&from=" + periodFrom + "&to=" + today));
        assertThat(auditReport.path("rows").size()).isGreaterThanOrEqualTo(2);
        for (JsonNode row : auditReport.path("rows")) {
            assertThat(row.path("action").asText()).isEqualTo("PROVIDER_PAYMENT_RECORDED");
        }

        // ---------------- CSV exports
        MockHttpServletResponse csvResponse = admin.get("/api/v1/admin/reports/overview?from=" + periodFrom + "&to=" + today + "&format=csv");
        assertThat(csvResponse.getStatus()).isEqualTo(200);
        assertThat(csvResponse.getContentType()).startsWith("text/csv");
        assertThat(csvResponse.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        assertThat(csvResponse.getHeader("Cache-Control")).contains("no-store");
        byte[] csvBytes = csvResponse.getContentAsByteArray();
        assertThat(csvBytes[0]).isEqualTo((byte) 0xEF);
        assertThat(csvBytes[1]).isEqualTo((byte) 0xBB);
        assertThat(csvBytes[2]).isEqualTo((byte) 0xBF);
        String csv = new String(csvBytes, StandardCharsets.UTF_8);
        String[] csvLines = csv.substring(1).split("\r\n");
        assertThat(csvLines[0]).isEqualTo("Section,Metric,Amount,Count");
        assertThat(csv).contains("Funds Providers,Funds received (principal) in period");
        assertThat(csv).contains("Funds Recipients,Funds disbursed (principal) in period");

        MockHttpServletResponse csvProvider = admin.get("/api/v1/admin/reports/outstanding?ledger=PROVIDER&format=csv");
        assertThat(csvProvider.getStatus()).isEqualTo(200);
        String providerCsv = new String(csvProvider.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(providerCsv).contains("Ledger,Record Ref,Account");
        assertThat(providerCsv).contains("PROVIDER," + providerRecordRef);
        assertThat(providerCsv).doesNotContain("RECIPIENT," + recipientRecordRef);
        // Case-insensitive format token.
        assertThat(admin.get("/api/v1/admin/reports/overview?format=CSV").getStatus()).isEqualTo(200);

        // ---------------- PDF exports
        MockHttpServletResponse pdfResponse = admin.get("/api/v1/admin/reports/overview?from=" + periodFrom + "&to=" + today + "&format=pdf");
        assertThat(pdfResponse.getStatus()).isEqualTo(200);
        assertThat(pdfResponse.getContentType()).startsWith("application/pdf");
        assertThat(pdfResponse.getHeader("Content-Disposition")).contains("attachment").contains(".pdf");
        assertThat(pdfResponse.getHeader("Cache-Control")).contains("no-store");
        byte[] pdfBytesOut = pdfResponse.getContentAsByteArray();
        assertThat(new String(pdfBytesOut, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(pdfBytesOut.length).isGreaterThan(1500);
        MockHttpServletResponse pdfUpper = admin.get("/api/v1/admin/reports/collections?from=" + periodFrom + "&to=" + today + "&format=PDF");
        assertThat(pdfUpper.getStatus()).isEqualTo(200);
        assertThat(pdfUpper.getContentType()).startsWith("application/pdf");

        // ---------------- validation and authorization
        JsonNode badFormat = expectError(admin.get("/api/v1/admin/reports/overview?format=xlsx"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badFormat)).contains("format");
        JsonNode badRange = expectError(admin.get("/api/v1/admin/reports/overview?from=" + today + "&to=" + today.minusDays(1)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badRange)).contains("from");
        JsonNode badRangeFunds = expectError(admin.get("/api/v1/admin/reports/funds-received?from=" + today + "&to=" + today.minusDays(1)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badRangeFunds)).contains("from");
        expectError(admin.get("/api/v1/admin/reports/overview?from=2026-13-40"), 400, "INVALID_PARAMETER");
        expectError(admin.get("/api/v1/admin/reports/overview?from=not-a-date"), 400, "INVALID_PARAMETER");
        JsonNode badLedger = expectError(admin.get("/api/v1/admin/reports/outstanding?ledger=BOTH"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badLedger)).contains("ledger");
        JsonNode badLedgerOverdue = expectError(admin.get("/api/v1/admin/reports/overdue?ledger=BOTH"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badLedgerOverdue)).contains("ledger");
        JsonNode badScheduleLedger = expectError(admin.get("/api/v1/admin/reports/due-schedules?ledger=OTHER"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badScheduleLedger)).contains("ledger");
        expectError(admin.get("/api/v1/admin/reports/collections?status=UNKNOWN"), 400, "INVALID_PARAMETER");
        expectError(admin.get("/api/v1/admin/reports/collections?from=2026-02-30"), 400, "INVALID_PARAMETER");
        expectError(admin.get("/api/v1/admin/reports/users?role=SUPERUSER"), 400, "INVALID_PARAMETER");
        // from-only or to-only periods are valid (defaults fill the missing bound).
        MockHttpServletResponse fromOnly = admin.get("/api/v1/admin/reports/overview?from=" + periodFrom);
        assertThat(fromOnly.getStatus()).isEqualTo(200);
        assertThat(json(fromOnly).path("to").asText()).isEqualTo(today.toString());
        MockHttpServletResponse toOnly = admin.get("/api/v1/admin/reports/overview?to=" + today);
        assertThat(toOnly.getStatus()).isEqualTo(200);
        assertThat(json(toOnly).path("from").asText()).isEqualTo(today.withDayOfMonth(1).toString());

        expectError(provider.client().get("/api/v1/admin/reports/overview"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/admin/reports/outstanding"), 403, "FORBIDDEN");
        expectError(anon().get("/api/v1/admin/reports/overview"), 401, "UNAUTHENTICATED");
    }

    // ------------------------------------------------------------------ statements

    @Test
    void accountStatementsJsonCsvPdfAndValidation() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Statement Provider", "stmt-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Statement Recipient", "stmt-recipient");
        LocalDate today = Times.today();

        // Provider: 30,000 zero-rate over 3 months, first installment overdue by 10 days.
        LocalDate providerStart = today.minusDays(40);
        LocalDate providerFirstDue = today.minusDays(10);
        JsonNode providerRecord = postFundsReceived(admin, createDraftFundsReceived(admin, provider.id(),
                "30000.00", "0", 3, providerStart, providerFirstDue));
        long providerRecordId = providerRecord.path("id").asLong();
        String providerRef = providerRecord.path("reference").asText();
        long pp1 = recordProviderPayment(admin, providerRecordId, "4000.00", today.minusDays(20));
        long pp2 = recordProviderPayment(admin, providerRecordId, "10000.00", today.minusDays(5));
        assertThat(admin.post("/api/v1/admin/provider-payments/" + pp2 + "/reverse", Map.of("reason", "Duplicate debit")).getStatus())
                .isEqualTo(200);

        // Recipient: 20,000 zero-rate over 2 months, first installment overdue by 3 days, 2,000 paid.
        LocalDate recipientStart = today.minusDays(15);
        LocalDate recipientFirstDue = today.minusDays(3);
        JsonNode recipientRecord = postFundsDisbursed(admin, createDraftFundsDisbursed(admin, recipient.id(),
                "20000.00", "0", 2, recipientStart, recipientFirstDue));
        long recipientRecordId = recipientRecord.path("id").asLong();
        String recipientRef = recipientRecord.path("reference").asText();
        long rp1 = recordRecipientPayment(admin, recipientRecordId, "2000.00", today.minusDays(1));

        // ---------------- provider statement: explicit wide period
        LocalDate wideFrom = today.minusDays(45);
        MockHttpServletResponse providerStmtResponse = provider.client().get(
                "/api/v1/provider/statements?from=" + wideFrom + "&to=" + today);
        assertThat(providerStmtResponse.getStatus()).as(bodyOf(providerStmtResponse)).isEqualTo(200);
        assertThat(providerStmtResponse.getHeader("Cache-Control")).contains("no-store");
        JsonNode ps = json(providerStmtResponse);
        assertThat(ps.path("ledger").asText()).isEqualTo("PROVIDER");
        assertThat(ps.path("title").asText()).isEqualTo("Funds Provider Account Statement");
        assertThat(ps.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
        assertThat(ps.path("currencyCode").asText()).isEqualTo("INR");
        assertThat(ps.path("currencySymbol").asText()).isEqualTo("INR");
        assertThat(ps.path("generatedAt").asText()).isNotBlank();
        assertThat(ps.path("from").asText()).isEqualTo(wideFrom.toString());
        assertThat(ps.path("to").asText()).isEqualTo(today.toString());

        JsonNode account = ps.path("account");
        assertThat(account.path("id").asLong()).isEqualTo(provider.id());
        assertThat(account.path("fullName").asText()).isEqualTo("Statement Provider");
        assertThat(account.path("email").asText()).isEqualTo(provider.email());
        assertThat(account.path("kycStatus").asText()).isEqualTo("NOT_SUBMITTED");
        assertThat(account.path("memberSince").asText()).isNotBlank();

        JsonNode summary = ps.path("summary");
        assertMoney(summary.path("openingOutstanding"), "0");
        assertMoney(summary.path("principalPostedInception"), "30000.00");
        assertMoney(summary.path("principalPostedInPeriod"), "30000.00");
        assertMoney(summary.path("paymentsInPeriod"), "4000.00");
        assertThat(summary.path("paymentsInPeriodCount").asLong()).isEqualTo(1);
        assertMoney(summary.path("closingOutstanding"), "26000.00");
        assertMoney(summary.path("overdueAmount"), "6000.00");
        assertThat(summary.path("overdueCount").asLong()).isEqualTo(1);
        assertMoney(summary.path("dueSoonAmount"), "10000.00");
        assertThat(summary.path("dueSoonCount").asLong()).isEqualTo(1);
        assertThat(summary.path("nextDueDate").asText()).isEqualTo(providerFirstDue.toString());
        assertMoney(summary.path("nextDueAmount"), "6000.00");
        assertThat(summary.path("activeRecords").asLong()).isEqualTo(1);
        assertThat(summary.path("completedRecords").asLong()).isZero();
        assertThat(summary.path("statementFooter").asText()).contains("system-generated record");

        JsonNode records = ps.path("records");
        assertThat(records).hasSize(1);
        JsonNode record = records.get(0);
        assertThat(record.path("id").asLong()).isEqualTo(providerRecordId);
        assertThat(record.path("reference").asText()).isEqualTo(providerRef);
        assertThat(record.path("ledger").asText()).isEqualTo("PROVIDER");
        assertMoney(record.path("principalAmount"), "30000.00");
        assertMoney(record.path("totalScheduledAmount"), "30000.00");
        assertMoney(record.path("totalPaidAmount"), "4000.00");
        assertMoney(record.path("outstandingAmount"), "26000.00");
        assertMoney(record.path("overdueAmount"), "6000.00");
        assertThat(record.path("nextDueDate").asText()).isEqualTo(providerFirstDue.toString());
        assertThat(record.path("installments").asInt()).isEqualTo(3);
        assertThat(record.path("paidInstallments").asInt()).isZero();
        assertThat(record.path("remainingInstallments").asInt()).isEqualTo(3);
        assertThat(record.path("status").asText()).isEqualTo("ACTIVE");
        // The provider statement never contains recipient-ledger data.
        assertThat(ps.toString()).doesNotContain(recipientRef).doesNotContain(recipient.email());

        // Payments in period include POSTED and REVERSED payments, ordered by payment date.
        JsonNode payments = ps.path("payments");
        assertThat(payments).hasSize(2);
        JsonNode firstPayment = payments.get(0);
        assertThat(firstPayment.path("paymentId").asLong()).isEqualTo(pp1);
        assertThat(firstPayment.path("systemReference").asText()).matches("PP-\\d{6}");
        assertThat(firstPayment.path("recordId").asLong()).isEqualTo(providerRecordId);
        assertThat(firstPayment.path("recordReference").asText()).isEqualTo(providerRef);
        assertThat(firstPayment.path("paymentDate").asText()).isEqualTo(today.minusDays(20).toString());
        assertMoney(firstPayment.path("amount"), "4000.00");
        assertThat(firstPayment.path("method").asText()).isEqualTo("BANK_TRANSFER");
        assertThat(firstPayment.path("status").asText()).isEqualTo("POSTED");
        assertThat(firstPayment.path("reference").asText()).isEqualTo("UTR-PROVIDER-TEST");
        assertThat(firstPayment.path("reversedAt").isMissingNode() || firstPayment.path("reversedAt").isNull()).isTrue();
        JsonNode secondPayment = payments.get(1);
        assertThat(secondPayment.path("paymentId").asLong()).isEqualTo(pp2);
        assertThat(secondPayment.path("paymentDate").asText()).isEqualTo(today.minusDays(5).toString());
        assertMoney(secondPayment.path("amount"), "10000.00");
        assertThat(secondPayment.path("status").asText()).isEqualTo("REVERSED");
        assertThat(secondPayment.path("reversalReason").asText()).isEqualTo("Duplicate debit");
        assertThat(secondPayment.path("reversedAt").asText()).isNotBlank();

        // Open installments: only unpaid/partially paid lines, sorted by due date.
        JsonNode open = ps.path("openInstallments");
        assertThat(open).hasSize(3);
        String[] expectedRemaining = {"6000.00", "10000.00", "10000.00"};
        List<LocalDate> providerDates = expectedDueDates(providerFirstDue, 3);
        for (int i = 0; i < 3; i++) {
            JsonNode line = open.get(i);
            assertThat(line.path("recordId").asLong()).isEqualTo(providerRecordId);
            assertThat(line.path("recordReference").asText()).isEqualTo(providerRef);
            assertThat(line.path("installmentNumber").asInt()).isEqualTo(i + 1);
            assertThat(line.path("dueDate").asText()).isEqualTo(providerDates.get(i).toString());
            assertMoney(line.path("scheduledAmount"), "10000.00");
            assertMoney(line.path("remainingAmount"), expectedRemaining[i]);
            assertThat(line.path("scheduleId").asLong()).isPositive();
        }
        assertMoney(open.get(0).path("paidAmount"), "4000.00");
        assertThat(open.get(0).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(open.get(0).path("daysOverdue").asLong()).isEqualTo(10);
        assertThat(open.get(1).path("paymentStatus").asText()).isEqualTo("UPCOMING");
        assertThat(open.get(1).path("daysOverdue").asLong()).isZero();

        // ---------------- provider statement: later period has opening balance equal to prior closing
        LocalDate laterFrom = today.minusDays(10);
        JsonNode later = json(provider.client().get("/api/v1/provider/statements?from=" + laterFrom + "&to=" + today));
        assertMoney(later.path("summary").path("openingOutstanding"), "26000.00");
        assertMoney(later.path("summary").path("closingOutstanding"), "26000.00");
        assertMoney(later.path("summary").path("principalPostedInPeriod"), "0");
        assertMoney(later.path("summary").path("paymentsInPeriod"), "0");
        assertThat(later.path("summary").path("paymentsInPeriodCount").asLong()).isZero();
        assertThat(later.path("payments")).hasSize(1);
        assertThat(later.path("payments").get(0).path("status").asText()).isEqualTo("REVERSED");

        // ---------------- provider statement: period between the two payments
        LocalDate midFrom = today.minusDays(25);
        LocalDate midTo = today.minusDays(15);
        JsonNode mid = json(provider.client().get("/api/v1/provider/statements?from=" + midFrom + "&to=" + midTo));
        assertMoney(mid.path("summary").path("openingOutstanding"), "30000.00");
        assertMoney(mid.path("summary").path("closingOutstanding"), "26000.00");
        assertMoney(mid.path("summary").path("paymentsInPeriod"), "4000.00");
        assertThat(mid.path("summary").path("paymentsInPeriodCount").asLong()).isEqualTo(1);
        assertThat(mid.path("payments")).hasSize(1);
        assertThat(mid.path("payments").get(0).path("paymentId").asLong()).isEqualTo(pp1);
        // The record started before the period, so no principal was posted inside it.
        assertMoney(mid.path("summary").path("principalPostedInPeriod"), "0");

        // ---------------- defaults: current month up to today
        JsonNode defaultStmt = json(provider.client().get("/api/v1/provider/statements"));
        LocalDate monthStart = today.withDayOfMonth(1);
        assertThat(defaultStmt.path("from").asText()).isEqualTo(monthStart.toString());
        assertThat(defaultStmt.path("to").asText()).isEqualTo(today.toString());
        BigDecimal openingScheduled = providerStart.isAfter(monthStart.minusDays(1)) ? BigDecimal.ZERO : new BigDecimal("30000.00");
        BigDecimal paidBefore = (!today.minusDays(20).isAfter(monthStart.minusDays(1))) ? new BigDecimal("4000.00") : BigDecimal.ZERO;
        assertMoney(defaultStmt.path("summary").path("openingOutstanding"), openingScheduled.subtract(paidBefore).max(BigDecimal.ZERO).toPlainString());
        assertMoney(defaultStmt.path("summary").path("closingOutstanding"), "26000.00");
        // Only to supplied: from defaults to the first day of that month.
        LocalDate explicitTo = today.withDayOfMonth(Math.min(today.getDayOfMonth(), 15));
        JsonNode toOnlyStmt = json(provider.client().get("/api/v1/provider/statements?to=" + explicitTo));
        assertThat(toOnlyStmt.path("from").asText()).isEqualTo(explicitTo.withDayOfMonth(1).toString());
        assertThat(toOnlyStmt.path("to").asText()).isEqualTo(explicitTo.toString());

        // ---------------- recipient statement
        JsonNode rs = json(recipient.client().get("/api/v1/recipient/statements?from=" + wideFrom + "&to=" + today));
        assertThat(rs.path("ledger").asText()).isEqualTo("RECIPIENT");
        assertThat(rs.path("title").asText()).isEqualTo("Funds Recipient Account Statement");
        assertThat(rs.path("account").path("email").asText()).isEqualTo(recipient.email());
        JsonNode rsum = rs.path("summary");
        assertMoney(rsum.path("openingOutstanding"), "0");
        assertMoney(rsum.path("principalPostedInception"), "20000.00");
        assertMoney(rsum.path("principalPostedInPeriod"), "20000.00");
        assertMoney(rsum.path("paymentsInPeriod"), "2000.00");
        assertThat(rsum.path("paymentsInPeriodCount").asLong()).isEqualTo(1);
        assertMoney(rsum.path("closingOutstanding"), "18000.00");
        assertMoney(rsum.path("overdueAmount"), "8000.00");
        assertThat(rsum.path("overdueCount").asLong()).isEqualTo(1);
        assertThat(rsum.path("nextDueDate").asText()).isEqualTo(recipientFirstDue.toString());
        assertMoney(rsum.path("nextDueAmount"), "8000.00");
        assertThat(rsum.path("activeRecords").asLong()).isEqualTo(1);
        assertThat(rsum.path("completedRecords").asLong()).isZero();
        assertThat(rs.path("records")).hasSize(1);
        assertThat(rs.path("records").get(0).path("reference").asText()).isEqualTo(recipientRef);
        assertThat(rs.path("records").get(0).path("ledger").asText()).isEqualTo("RECIPIENT");
        assertMoney(rs.path("records").get(0).path("outstandingAmount"), "18000.00");
        assertThat(rs.path("payments")).hasSize(1);
        JsonNode rp = rs.path("payments").get(0);
        assertThat(rp.path("paymentId").asLong()).isEqualTo(rp1);
        assertThat(rp.path("systemReference").asText()).matches("RP-\\d{6}");
        assertThat(rp.path("recordReference").asText()).isEqualTo(recipientRef);
        assertMoney(rp.path("amount"), "2000.00");
        assertThat(rp.path("status").asText()).isEqualTo("POSTED");
        assertThat(rp.path("method").asText()).isEqualTo("UPI");
        JsonNode ropen = rs.path("openInstallments");
        assertThat(ropen).hasSize(2);
        assertMoney(ropen.get(0).path("remainingAmount"), "8000.00");
        assertThat(ropen.get(0).path("paymentStatus").asText()).isEqualTo("OVERDUE");
        assertThat(ropen.get(0).path("daysOverdue").asLong()).isEqualTo(3);
        assertMoney(ropen.get(1).path("remainingAmount"), "10000.00");
        // The recipient statement never leaks provider-ledger data.
        assertThat(rs.toString()).doesNotContain(providerRef).doesNotContain(provider.email());

        // ---------------- CSV export: payments in the period
        MockHttpServletResponse csvResponse = provider.client().get(
                "/api/v1/provider/statements?from=" + wideFrom + "&to=" + today + "&format=csv");
        assertThat(csvResponse.getStatus()).isEqualTo(200);
        assertThat(csvResponse.getContentType()).startsWith("text/csv");
        assertThat(csvResponse.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        assertThat(csvResponse.getHeader("Cache-Control")).contains("no-store");
        byte[] csvBytes = csvResponse.getContentAsByteArray();
        assertThat(csvBytes[0]).isEqualTo((byte) 0xEF);
        assertThat(csvBytes[1]).isEqualTo((byte) 0xBB);
        assertThat(csvBytes[2]).isEqualTo((byte) 0xBF);
        String csv = new String(csvBytes, StandardCharsets.UTF_8).substring(1);
        String[] lines = csv.split("\r\n");
        assertThat(lines[0]).isEqualTo("Date,Payment Ref,Record Ref,Method,External Ref,Amount,Status,Reversal Reason,Remarks");
        assertThat(lines).hasSize(3);
        assertThat(lines[1]).contains(today.minusDays(20).toString()).contains(providerRef)
                .contains("BANK_TRANSFER").contains("4000.00").contains("POSTED");
        assertThat(lines[1]).contains(String.format("PP-%06d", pp1));
        assertThat(lines[2]).contains(today.minusDays(5).toString()).contains("10000.00")
                .contains("REVERSED").contains("Duplicate debit");
        assertThat(lines[2]).contains(String.format("PP-%06d", pp2));

        MockHttpServletResponse recipientCsvResponse = recipient.client().get(
                "/api/v1/recipient/statements?from=" + wideFrom + "&to=" + today + "&format=csv");
        assertThat(recipientCsvResponse.getStatus()).isEqualTo(200);
        String recipientCsv = new String(recipientCsvResponse.getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(recipientCsv).contains("Date,Payment Ref,Record Ref,Method,External Ref,Amount,Status,Reversal Reason,Remarks");
        assertThat(recipientCsv).contains(String.format("RP-%06d", rp1)).contains(recipientRef).contains("2000.00").contains("POSTED");
        assertThat(recipientCsv).doesNotContain(providerRef);

        // ---------------- PDF export
        MockHttpServletResponse pdfResponse = provider.client().get(
                "/api/v1/provider/statements?from=" + wideFrom + "&to=" + today + "&format=pdf");
        assertThat(pdfResponse.getStatus()).isEqualTo(200);
        assertThat(pdfResponse.getContentType()).startsWith("application/pdf");
        assertThat(pdfResponse.getHeader("Content-Disposition")).contains("attachment").contains(".pdf");
        assertThat(pdfResponse.getHeader("Cache-Control")).contains("no-store");
        byte[] pdfBytes = pdfResponse.getContentAsByteArray();
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(pdfBytes.length).isGreaterThan(1500);
        MockHttpServletResponse recipientPdfResponse = recipient.client().get(
                "/api/v1/recipient/statements?from=" + wideFrom + "&to=" + today + "&format=PDF");
        assertThat(recipientPdfResponse.getStatus()).isEqualTo(200);
        assertThat(recipientPdfResponse.getContentType()).startsWith("application/pdf");
        assertThat(new String(recipientPdfResponse.getContentAsByteArray(), 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

        // ---------------- validation and isolation
        JsonNode badRange = expectError(provider.client().get("/api/v1/provider/statements?from=" + today + "&to=" + today.minusDays(1)),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badRange)).contains("from");
        JsonNode badRangeCsv = expectError(provider.client().get("/api/v1/provider/statements?from=" + today + "&to=" + today.minusDays(1) + "&format=csv"),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badRangeCsv)).contains("from");
        JsonNode badRangeRecipient = expectError(recipient.client().get("/api/v1/recipient/statements?from=" + today + "&to=" + today.minusDays(1)),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badRangeRecipient)).contains("from");
        JsonNode badFormat = expectError(provider.client().get("/api/v1/provider/statements?format=xlsx"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badFormat)).contains("format");
        expectError(provider.client().get("/api/v1/provider/statements?from=2026-02-30"), 400, "INVALID_PARAMETER");
        expectError(recipient.client().get("/api/v1/recipient/statements?to=oops"), 400, "INVALID_PARAMETER");

        expectError(provider.client().get("/api/v1/recipient/statements"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/provider/statements"), 403, "FORBIDDEN");
        expectError(admin.get("/api/v1/provider/statements"), 403, "FORBIDDEN");
        expectError(admin.get("/api/v1/recipient/statements"), 403, "FORBIDDEN");
        expectError(anon().get("/api/v1/provider/statements"), 401, "UNAUTHENTICATED");
        expectError(anon().get("/api/v1/recipient/statements"), 401, "UNAUTHENTICATED");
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

    private static String summaryText(JsonNode report, String label) {
        for (JsonNode item : report.path("summary")) {
            if (label.equals(item.path("label").asText())) {
                return item.path("value").asText();
            }
        }
        throw new AssertionError("Summary item not found: " + label);
    }

    /** Parses a formatted summary money string such as "INR 12,345.67" into a decimal. */
    private static BigDecimal summaryMoney(JsonNode report, String label) {
        String text = summaryText(report, label).trim();
        int lastSpace = text.lastIndexOf(' ');
        String number = (lastSpace >= 0 ? text.substring(lastSpace + 1) : text).replace(",", "");
        return new BigDecimal(number);
    }

    private static JsonNode findRow(JsonNode rows, String... keyValues) {
        if (rows == null || !rows.isArray()) {
            return null;
        }
        for (JsonNode row : rows) {
            boolean match = true;
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                if (!keyValues[i + 1].equals(row.path(keyValues[i]).asText())) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return row;
            }
        }
        return null;
    }
}
