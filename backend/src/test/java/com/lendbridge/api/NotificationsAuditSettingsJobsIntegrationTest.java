package com.lendbridge.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.lendbridge.common.Times;
import com.lendbridge.job.ScheduledJobs;
import com.lendbridge.support.Account;
import com.lendbridge.support.ApiClient;
import com.lendbridge.support.Invitation;
import com.lendbridge.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Notifications, audit trail, system settings, scheduled maintenance jobs, admin user management and
 * the OpenAPI contract.
 */
class NotificationsAuditSettingsJobsIntegrationTest extends IntegrationTestSupport {

    private static final String DEFAULT_ORG = "LendBridge Financial Services";
    private static final String DEFAULT_FOOTER = "This statement is a system-generated record of financial transactions recorded in LendBridge. "
            + "Actual movement of funds occurs outside the application.";
    private static final byte[] PDF_BYTES = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);

    @Autowired
    private ScheduledJobs scheduledJobs;

    // ------------------------------------------------------------------ notifications

    @Test
    void notificationsLifecycleUnreadCountsOwnershipAndPagination() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Notify Provider", "notify-provider");
        Account other = createAccount(admin, "FUNDS_RECIPIENT", "Notify Other", "notify-other");
        ApiClient owner = provider.client();

        // Accepting the invitation produced exactly one welcome notification for the new account.
        assertThat(unreadCount(owner)).isEqualTo(1);
        MockHttpServletResponse listResponse = owner.get("/api/v1/notifications?size=50");
        assertThat(listResponse.getStatus()).isEqualTo(200);
        JsonNode list = json(listResponse);
        assertThat(list.path("page").asInt()).isZero();
        assertThat(list.path("size").asInt()).isEqualTo(50);
        assertThat(list.path("totalElements").asLong()).isEqualTo(1);
        assertThat(list.path("totalPages").asInt()).isEqualTo(1);
        JsonNode welcome = list.path("content").get(0);
        long welcomeId = welcome.path("id").asLong();
        assertThat(welcomeId).isPositive();
        assertThat(welcome.path("type").asText()).isEqualTo("WELCOME");
        assertThat(welcome.path("title").asText()).isEqualTo("Welcome to LendBridge");
        assertThat(welcome.path("message").asText()).contains("FUNDS_PROVIDER");
        assertThat(welcome.path("entityType").asText()).isEqualTo("USER");
        assertThat(welcome.path("entityId").asLong()).isEqualTo(provider.id());
        assertThat(welcome.path("read").asBoolean()).isFalse();
        assertThat(welcome.path("readAt").isMissingNode() || welcome.path("readAt").isNull()).isTrue();
        assertThat(welcome.path("createdAt").asText()).isNotBlank();

        // No unread-only rows are hidden when everything is unread.
        assertThat(json(owner.get("/api/v1/notifications?unreadOnly=true")).path("totalElements").asLong()).isEqualTo(1);

        // Submitting KYC notifies administrators, not the owner.
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("fullName", "Notify Provider Legal Name");
        fields.put("dateOfBirth", "1991-02-03");
        fields.put("phone", "+91 98765 43210");
        fields.put("address", "4 Notification Lane, Pune 411001");
        fields.put("idDocumentType", "PASSPORT");
        fields.put("idDocumentNumber", "P7654321");
        MockHttpServletResponse submitted = owner.postMultipart("/api/v1/kyc/me", fields,
                List.of(new MockMultipartFile("documents", "notify-id.pdf", "application/pdf", PDF_BYTES)));
        assertThat(submitted.getStatus()).as(bodyOf(submitted)).isEqualTo(200);
        long kycId = json(submitted).path("id").asLong();
        assertThat(unreadCount(owner)).isEqualTo(1);

        // Approval creates a second notification for the owner, delivered newest first.
        MockHttpServletResponse approved = admin.patch("/api/v1/admin/kyc/" + kycId + "/approve", null);
        assertThat(approved.getStatus()).as(bodyOf(approved)).isEqualTo(200);
        assertThat(unreadCount(owner)).isEqualTo(2);
        JsonNode afterApproval = json(owner.get("/api/v1/notifications?size=50"));
        assertThat(afterApproval.path("totalElements").asLong()).isEqualTo(2);
        JsonNode newest = afterApproval.path("content").get(0);
        long approvalNotificationId = newest.path("id").asLong();
        assertThat(newest.path("type").asText()).isEqualTo("KYC_APPROVED");
        assertThat(newest.path("title").asText()).isEqualTo("KYC approved");
        assertThat(newest.path("message").asText()).contains("approved");
        assertThat(newest.path("entityType").asText()).isEqualTo("USER_KYC");
        assertThat(newest.path("entityId").asLong()).isEqualTo(kycId);
        assertThat(newest.path("read").asBoolean()).isFalse();
        assertThat(afterApproval.path("content").get(1).path("id").asLong()).isEqualTo(welcomeId);

        MockHttpServletResponse unreadOnly = owner.get("/api/v1/notifications?unreadOnly=true&size=50");
        assertThat(json(unreadOnly).path("totalElements").asLong()).isEqualTo(2);

        // Pagination: size=1 gives two pages, second page holds the older welcome notification.
        JsonNode page0 = json(owner.get("/api/v1/notifications?page=0&size=1"));
        assertThat(page0.path("content")).hasSize(1);
        assertThat(page0.path("totalElements").asLong()).isEqualTo(2);
        assertThat(page0.path("totalPages").asInt()).isEqualTo(2);
        assertThat(page0.path("content").get(0).path("id").asLong()).isEqualTo(approvalNotificationId);
        JsonNode page1 = json(owner.get("/api/v1/notifications?page=1&size=1"));
        assertThat(page1.path("content")).hasSize(1);
        assertThat(page1.path("content").get(0).path("id").asLong()).isEqualTo(welcomeId);

        // Mark one as read.
        MockHttpServletResponse marked = owner.patch("/api/v1/notifications/" + approvalNotificationId + "/read", null);
        assertThat(marked.getStatus()).as(bodyOf(marked)).isEqualTo(200);
        JsonNode markedBody = json(marked);
        assertThat(markedBody.path("id").asLong()).isEqualTo(approvalNotificationId);
        assertThat(markedBody.path("read").asBoolean()).isTrue();
        assertThat(markedBody.path("readAt").asText()).isNotBlank();
        assertThat(unreadCount(owner)).isEqualTo(1);
        JsonNode unreadAfterMark = json(owner.get("/api/v1/notifications?unreadOnly=true&size=50"));
        assertThat(unreadAfterMark.path("totalElements").asLong()).isEqualTo(1);
        assertThat(unreadAfterMark.path("content").get(0).path("id").asLong()).isEqualTo(welcomeId);
        assertThat(json(owner.get("/api/v1/notifications?size=50")).path("totalElements").asLong()).isEqualTo(2);
        // Marking an already-read notification is idempotent and keeps the original read timestamp.
        String readAt = markedBody.path("readAt").asText();
        JsonNode markedAgain = json(owner.patch("/api/v1/notifications/" + approvalNotificationId + "/read", null));
        assertThat(markedAgain.path("readAt").asText()).isEqualTo(readAt);
        assertThat(unreadCount(owner)).isEqualTo(1);

        // Notifications are strictly private: another account gets 404 and cannot alter them.
        assertThat(unreadCount(other.client())).isEqualTo(1);
        expectError(other.client().patch("/api/v1/notifications/" + approvalNotificationId + "/read", null),
                404, "NOTIFICATION_NOT_FOUND");
        expectError(other.client().patch("/api/v1/notifications/" + welcomeId + "/read", null),
                404, "NOTIFICATION_NOT_FOUND");
        assertThat(unreadCount(other.client())).isEqualTo(1);
        assertThat(json(other.client().get("/api/v1/notifications?unreadOnly=true")).path("content").get(0)
                .path("id").asLong()).isNotEqualTo(welcomeId);

        // Mark-all-read only affects the caller.
        MockHttpServletResponse readAll = owner.post("/api/v1/notifications/read-all", null);
        assertThat(readAll.getStatus()).isEqualTo(200);
        assertThat(json(readAll).path("updated").asInt()).isEqualTo(1);
        assertThat(unreadCount(owner)).isZero();
        JsonNode noneUnread = json(owner.get("/api/v1/notifications?unreadOnly=true"));
        assertThat(noneUnread.path("totalElements").asLong()).isZero();
        assertThat(noneUnread.path("content")).isEmpty();
        assertThat(json(owner.post("/api/v1/notifications/read-all", null)).path("updated").asInt()).isZero();
        assertThat(unreadCount(other.client())).isEqualTo(1);

        // Unknown ids and invalid paging parameters.
        expectError(owner.patch("/api/v1/notifications/99999999/read", null), 404, "NOTIFICATION_NOT_FOUND");
        JsonNode badPage = expectError(owner.get("/api/v1/notifications?page=-1"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badPage)).contains("page");
        JsonNode badSize = expectError(owner.get("/api/v1/notifications?size=0"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badSize)).contains("size");
        JsonNode hugeSize = expectError(owner.get("/api/v1/notifications?size=101"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(hugeSize)).contains("size");
        expectError(anon().get("/api/v1/notifications"), 401, "UNAUTHENTICATED");
        expectError(anon().get("/api/v1/notifications/unread-count"), 401, "UNAUTHENTICATED");
        expectError(anon().post("/api/v1/notifications/read-all", null), 401, "UNAUTHENTICATED");
    }

    private long unreadCount(ApiClient client) {
        MockHttpServletResponse response = client.get("/api/v1/notifications/unread-count");
        assertThat(response.getStatus()).as(bodyOf(response)).isEqualTo(200);
        return json(response).path("count").asLong();
    }

    // ------------------------------------------------------------------ audit logs

    @Test
    void auditTrailIsSearchableDetailedAndImmutable() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Audit Provider", "audit-provider");
        LocalDate today = Times.today();

        long recordId = createPostedFundsReceived(admin, provider.id(), "6000.00", "0", 2, today.minusDays(2), today.plusDays(5));
        long paymentId = recordProviderPayment(admin, recordId, "500.00", today);
        MockHttpServletResponse reversed = admin.post("/api/v1/admin/provider-payments/" + paymentId + "/reverse",
                Map.of("reason", "Audit test reversal"));
        assertThat(reversed.getStatus()).as(bodyOf(reversed)).isEqualTo(200);

        // Exact lookup of the payment-recorded audit entry.
        MockHttpServletResponse recordedResponse = admin.get(
                "/api/v1/admin/audit-logs?action=PROVIDER_PAYMENT_RECORDED&entityId=" + paymentId);
        assertThat(recordedResponse.getStatus()).isEqualTo(200);
        JsonNode recordedPage = json(recordedResponse);
        assertThat(recordedPage.path("totalElements").asLong()).isEqualTo(1);
        JsonNode recorded = recordedPage.path("content").get(0);
        long auditId = recorded.path("id").asLong();
        assertThat(auditId).isPositive();
        assertThat(recorded.path("actorEmail").asText()).isEqualTo(ADMIN_EMAIL);
        assertThat(recorded.path("actorUserId").asLong()).isPositive();
        assertThat(recorded.path("action").asText()).isEqualTo("PROVIDER_PAYMENT_RECORDED");
        assertThat(recorded.path("entityType").asText()).isEqualTo("PROVIDER_PAYMENT");
        assertThat(recorded.path("entityId").asLong()).isEqualTo(paymentId);
        String paymentRef = String.format("PP-%06d", paymentId);
        assertThat(recorded.path("summary").asText()).contains("Recorded provider payment " + paymentRef).contains("500.00");
        JsonNode metadata = recorded.path("metadata");
        assertThat(metadata.path("amount").asText()).isEqualTo("500.00");
        assertThat(metadata.path("fundsReceivedId").asLong()).isEqualTo(recordId);
        assertThat(metadata.path("paymentDate").asText()).isEqualTo(today.toString());
        assertThat(metadata.path("method").asText()).isEqualTo("BANK_TRANSFER");
        assertThat(metadata.path("allocations").asInt()).isEqualTo(1);
        assertThat(recorded.path("ipAddress").asText()).isNotBlank();
        assertThat(recorded.path("requestId").asText()).isNotBlank();
        assertThat(recorded.path("createdAt").asText()).isNotBlank();

        // Single-entry endpoint returns the same immutable record.
        MockHttpServletResponse singleResponse = admin.get("/api/v1/admin/audit-logs/" + auditId);
        assertThat(singleResponse.getStatus()).isEqualTo(200);
        JsonNode single = json(singleResponse);
        assertThat(single.path("id").asLong()).isEqualTo(auditId);
        assertThat(single.path("summary").asText()).isEqualTo(recorded.path("summary").asText());
        assertThat(single.path("metadata").path("reason").isMissingNode()).isTrue();
        expectError(admin.get("/api/v1/admin/audit-logs/99999999"), 404, "AUDIT_LOG_NOT_FOUND");

        // Reversal entry.
        JsonNode reversalPage = json(admin.get("/api/v1/admin/audit-logs?action=PAYMENT_REVERSED&entityId=" + paymentId));
        assertThat(reversalPage.path("totalElements").asLong()).isEqualTo(1);
        JsonNode reversal = reversalPage.path("content").get(0);
        assertThat(reversal.path("entityType").asText()).isEqualTo("PROVIDER_PAYMENT");
        assertThat(reversal.path("entityId").asLong()).isEqualTo(paymentId);
        assertThat(reversal.path("actorEmail").asText()).isEqualTo(ADMIN_EMAIL);
        assertThat(reversal.path("summary").asText())
                .contains("Reversed provider payment " + paymentRef).contains("Audit test reversal");
        assertThat(reversal.path("metadata").path("reason").asText()).isEqualTo("Audit test reversal");
        assertThat(reversal.path("metadata").path("fundsReceivedId").asLong()).isEqualTo(recordId);

        // Filters: entityType (case-insensitive), actor, free-text q on summary.
        JsonNode typed = json(admin.get("/api/v1/admin/audit-logs?action=provider_payment_recorded&entityType=provider_payment&entityId="
                + paymentId));
        assertThat(typed.path("totalElements").asLong()).isEqualTo(1);
        JsonNode wrongType = json(admin.get("/api/v1/admin/audit-logs?entityType=USER&entityId=" + paymentId + "&size=50"));
        for (JsonNode item : wrongType.path("content")) {
            assertThat(item.path("entityType").asText()).isEqualTo("USER");
            assertThat(item.path("action").asText()).isNotEqualTo("PROVIDER_PAYMENT_RECORDED");
        }

        JsonNode byActor = json(admin.get("/api/v1/admin/audit-logs?action=INVITATION_ACCEPTED&actor="
                + provider.email().toUpperCase() + "&size=50"));
        assertThat(byActor.path("totalElements").asLong()).isEqualTo(1);
        JsonNode accepted = byActor.path("content").get(0);
        assertThat(accepted.path("actorEmail").asText()).isEqualTo(provider.email());
        assertThat(accepted.path("action").asText()).isEqualTo("INVITATION_ACCEPTED");
        assertThat(accepted.path("entityType").asText()).isEqualTo("USER");
        assertThat(accepted.path("entityId").asLong()).isEqualTo(provider.id());
        assertThat(accepted.path("metadata").path("role").asText()).isEqualTo("FUNDS_PROVIDER");

        String recordRef = String.format("FR-%06d", recordId);
        JsonNode byText = json(admin.get("/api/v1/admin/audit-logs?action=PROVIDER_PAYMENT_RECORDED&entityId=" + paymentId
                + "&q=" + recordRef));
        assertThat(byText.path("totalElements").asLong()).isEqualTo(1);
        JsonNode noMatchText = json(admin.get("/api/v1/admin/audit-logs?q=no-such-summary-fragment-xyz"));
        assertThat(noMatchText.path("totalElements").asLong()).isZero();
        JsonNode noMatchActor = json(admin.get("/api/v1/admin/audit-logs?actor=no-such-actor@example.invalid"));
        assertThat(noMatchActor.path("totalElements").asLong()).isZero();
        JsonNode attachment = json(admin.get("/api/v1/admin/audit-logs?action=FUNDS_RECEIVED_POSTED&entityType=FUNDS_RECEIVED&entityId="
                + recordId));
        assertThat(attachment.path("totalElements").asLong()).isEqualTo(1);

        // Date range filters on createdAt (UTC dates).
        String baseQuery = "/api/v1/admin/audit-logs?action=PROVIDER_PAYMENT_RECORDED&entityId=" + paymentId;
        assertThat(json(admin.get(baseQuery + "&from=" + today + "&to=" + today)).path("totalElements").asLong()).isEqualTo(1);
        assertThat(json(admin.get(baseQuery + "&from=" + today.plusDays(1))).path("totalElements").asLong()).isZero();
        assertThat(json(admin.get(baseQuery + "&to=" + today.minusDays(1))).path("totalElements").asLong()).isZero();
        expectError(admin.get("/api/v1/admin/audit-logs?from=not-a-date"), 400, "INVALID_PARAMETER");
        expectError(admin.get("/api/v1/admin/audit-logs?to=2026-02-30"), 400, "INVALID_PARAMETER");
        expectError(admin.get("/api/v1/admin/audit-logs?entityId=abc"), 400, "INVALID_PARAMETER");

        // Sorting and paging.
        JsonNode ascending = json(admin.get("/api/v1/admin/audit-logs?sort=createdAt,asc&size=20"));
        assertThat(ascending.get("content").size()).isBetween(2, 20);
        LocalDateTime firstAsc = LocalDateTime.parse(ascending.path("content").get(0).path("createdAt").asText());
        LocalDateTime lastAsc = LocalDateTime.parse(ascending.path("content").get(ascending.path("content").size() - 1)
                .path("createdAt").asText());
        assertThat(firstAsc).isBeforeOrEqualTo(lastAsc);
        JsonNode descending = json(admin.get("/api/v1/admin/audit-logs?sort=createdAt,desc&size=20"));
        LocalDateTime firstDesc = LocalDateTime.parse(descending.path("content").get(0).path("createdAt").asText());
        assertThat(firstDesc).isAfterOrEqualTo(firstAsc);
        JsonNode byAction = json(admin.get("/api/v1/admin/audit-logs?sort=action,asc&size=20"));
        String firstAction = byAction.path("content").get(0).path("action").asText();
        String lastAction = byAction.path("content").get(byAction.path("content").size() - 1).path("action").asText();
        assertThat(firstAction.compareTo(lastAction)).isLessThanOrEqualTo(0);
        JsonNode paged = json(admin.get("/api/v1/admin/audit-logs?page=0&size=2&sort=createdAt,desc"));
        assertThat(paged.path("content").size()).isEqualTo(2);
        assertThat(paged.path("totalElements").asLong()).isGreaterThanOrEqualTo(5);
        assertThat(paged.path("totalPages").asLong()).isEqualTo((paged.path("totalElements").asLong() + 1) / 2);

        JsonNode badSort = expectError(admin.get("/api/v1/admin/audit-logs?sort=summary,asc"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badSort)).contains("sort");
        JsonNode badDirection = expectError(admin.get("/api/v1/admin/audit-logs?sort=createdAt,sideways"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badDirection)).contains("sort");
        JsonNode badPage = expectError(admin.get("/api/v1/admin/audit-logs?page=-1"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badPage)).contains("page");
        JsonNode badSize = expectError(admin.get("/api/v1/admin/audit-logs?size=0"), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badSize)).contains("size");

        // Audit records cannot be edited or deleted through the API.
        expectError(admin.delete("/api/v1/admin/audit-logs/" + auditId), 405, "METHOD_NOT_ALLOWED");
        expectError(admin.put("/api/v1/admin/audit-logs/" + auditId, Map.of("summary", "tampered")), 405, "METHOD_NOT_ALLOWED");
        expectError(admin.patch("/api/v1/admin/audit-logs/" + auditId, Map.of("summary", "tampered")), 405, "METHOD_NOT_ALLOWED");
        JsonNode afterTamperAttempt = json(admin.get("/api/v1/admin/audit-logs/" + auditId));
        assertThat(afterTamperAttempt.path("summary").asText()).isEqualTo(recorded.path("summary").asText());

        // Only administrators can read the audit trail.
        expectError(provider.client().get("/api/v1/admin/audit-logs"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/admin/audit-logs/" + auditId), 403, "FORBIDDEN");
        expectError(anon().get("/api/v1/admin/audit-logs"), 401, "UNAUTHENTICATED");
        expectError(anon().get("/api/v1/admin/audit-logs/" + auditId), 401, "UNAUTHENTICATED");
    }

    // ------------------------------------------------------------------ settings

    @Test
    void settingsUpdateValidationAuditAndLiveEffect() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Settings Provider", "settings-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Settings Recipient", "settings-recipient");

        Map<String, Object> defaults = settingsPayload(DEFAULT_ORG, "INR", "INR", 30, 7,
                "support@lendbridge.local", DEFAULT_FOOTER);
        Map<String, Object> updated = settingsPayload("LendBridge Test Org", "INR", "\u20B9", 45, 10,
                "help@lendbridge.test", "Custom footer for test statements.");

        try {
            // Public settings are readable anonymously and start with the seeded defaults.
            MockHttpServletResponse publicResponse = anon().get("/api/v1/settings/public");
            assertThat(publicResponse.getStatus()).isEqualTo(200);
            JsonNode pub = json(publicResponse);
            assertThat(pub.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
            assertThat(pub.path("currencyCode").asText()).isEqualTo("INR");
            assertThat(pub.path("currencySymbol").asText()).isEqualTo("INR");
            assertThat(pub.path("dueSoonDays").asInt()).isEqualTo(30);
            assertThat(pub.path("dueReminderDays").asInt()).isEqualTo(7);
            assertThat(pub.path("supportEmail").asText()).isEqualTo("support@lendbridge.local");
            assertThat(pub.path("statementFooter").asText()).isEqualTo(DEFAULT_FOOTER);

            // Admin listing exposes all seven seeded settings.
            MockHttpServletResponse listResponse = admin.get("/api/v1/admin/settings");
            assertThat(listResponse.getStatus()).isEqualTo(200);
            JsonNode settings = json(listResponse);
            assertThat(settings).hasSize(7);
            List<String> keys = new java.util.ArrayList<>();
            settings.forEach(item -> keys.add(item.path("key").asText()));
            assertThat(keys).containsExactly("currency.code", "currency.symbol", "due_reminder_days", "due_soon_days",
                    "organization.name", "statement.footer", "support.email");
            assertThat(settingValue(settings, "organization.name")).isEqualTo(DEFAULT_ORG);
            assertThat(settingValue(settings, "currency.code")).isEqualTo("INR");
            assertThat(settingValue(settings, "currency.symbol")).isEqualTo("INR");
            assertThat(settingValue(settings, "due_soon_days")).isEqualTo("30");
            assertThat(settingValue(settings, "due_reminder_days")).isEqualTo("7");
            assertThat(settingValue(settings, "support.email")).isEqualTo("support@lendbridge.local");
            assertThat(settingValue(settings, "statement.footer")).isEqualTo(DEFAULT_FOOTER);
            for (JsonNode item : settings) {
                assertThat(item.path("description").asText()).isNotBlank();
                assertThat(item.path("updatedAt").asText()).isNotBlank();
            }

            // Access control.
            expectError(provider.client().get("/api/v1/admin/settings"), 403, "FORBIDDEN");
            expectError(provider.client().put("/api/v1/admin/settings", updated), 403, "FORBIDDEN");
            expectError(recipient.client().put("/api/v1/admin/settings", updated), 403, "FORBIDDEN");
            expectError(anon().get("/api/v1/admin/settings"), 401, "UNAUTHENTICATED");
            expectError(anon().put("/api/v1/admin/settings", updated), 401, "UNAUTHENTICATED");

            // Field validation.
            assertSettingsFieldError(admin, with(updated, "organizationName", "   "), "organizationName");
            assertSettingsFieldError(admin, with(updated, "currencyCode", "inr"), "currencyCode");
            assertSettingsFieldError(admin, with(updated, "currencyCode", "USDD"), "currencyCode");
            assertSettingsFieldError(admin, with(updated, "currencySymbol", ""), "currencySymbol");
            assertSettingsFieldError(admin, with(updated, "dueSoonDays", 0), "dueSoonDays");
            assertSettingsFieldError(admin, with(updated, "dueSoonDays", 181), "dueSoonDays");
            assertSettingsFieldError(admin, with(updated, "dueSoonDays", null), "dueSoonDays");
            assertSettingsFieldError(admin, with(updated, "dueReminderDays", 0), "dueReminderDays");
            assertSettingsFieldError(admin, with(updated, "dueReminderDays", 61), "dueReminderDays");
            assertSettingsFieldError(admin, with(updated, "supportEmail", "not-an-email"), "supportEmail");
            assertSettingsFieldError(admin, with(updated, "statementFooter", ""), "statementFooter");
            assertSettingsFieldError(admin, with(updated, "statementFooter", "x".repeat(501)), "statementFooter");
            JsonNode emptyBody = expectError(admin.put("/api/v1/admin/settings", Map.of()), 400, "VALIDATION_ERROR");
            assertThat(fieldErrorFields(emptyBody)).contains("organizationName", "currencyCode", "currencySymbol",
                    "dueSoonDays", "dueReminderDays", "supportEmail", "statementFooter");
            // Failed updates must not have changed anything.
            assertThat(json(anon().get("/api/v1/settings/public")).path("dueSoonDays").asInt()).isEqualTo(30);

            // Valid update.
            MockHttpServletResponse put = admin.put("/api/v1/admin/settings", updated);
            assertThat(put.getStatus()).as(bodyOf(put)).isEqualTo(200);
            JsonNode updatedList = json(put);
            assertThat(updatedList).hasSize(7);
            assertThat(settingValue(updatedList, "organization.name")).isEqualTo("LendBridge Test Org");
            assertThat(settingValue(updatedList, "currency.symbol")).isEqualTo("\u20B9");
            assertThat(settingValue(updatedList, "due_soon_days")).isEqualTo("45");
            assertThat(settingValue(updatedList, "due_reminder_days")).isEqualTo("10");
            assertThat(settingValue(updatedList, "support.email")).isEqualTo("help@lendbridge.test");
            assertThat(settingValue(updatedList, "statement.footer")).isEqualTo("Custom footer for test statements.");
            long adminId = json(admin.get("/api/v1/users/me")).path("id").asLong();
            for (JsonNode item : updatedList) {
                assertThat(item.path("updatedBy").asLong()).isEqualTo(adminId);
            }

            // Public endpoint reflects the change immediately.
            JsonNode updatedPublic = json(anon().get("/api/v1/settings/public"));
            assertThat(updatedPublic.path("organizationName").asText()).isEqualTo("LendBridge Test Org");
            assertThat(updatedPublic.path("currencySymbol").asText()).isEqualTo("\u20B9");
            assertThat(updatedPublic.path("dueSoonDays").asInt()).isEqualTo(45);
            assertThat(updatedPublic.path("dueReminderDays").asInt()).isEqualTo(10);
            assertThat(updatedPublic.path("supportEmail").asText()).isEqualTo("help@lendbridge.test");
            assertThat(updatedPublic.path("statementFooter").asText()).isEqualTo("Custom footer for test statements.");

            // Dashboards, reports, portal account context and statements all use the new values.
            JsonNode adminDashboard = json(admin.get("/api/v1/admin/dashboard"));
            assertThat(adminDashboard.path("organizationName").asText()).isEqualTo("LendBridge Test Org");
            assertThat(adminDashboard.path("currencySymbol").asText()).isEqualTo("\u20B9");
            assertThat(adminDashboard.path("dueSoonDays").asInt()).isEqualTo(45);
            assertThat(adminDashboard.path("dueReminderDays").asInt()).isEqualTo(10);

            JsonNode overview = json(admin.get("/api/v1/admin/reports/overview"));
            assertThat(overview.path("organizationName").asText()).isEqualTo("LendBridge Test Org");
            assertThat(overview.path("currencySymbol").asText()).isEqualTo("\u20B9");
            assertThat(summaryText(overview, "Funds received (principal) in period")).startsWith("\u20B9 ");

            JsonNode account = json(recipient.client().get("/api/v1/recipient/account"));
            assertThat(account.path("organizationName").asText()).isEqualTo("LendBridge Test Org");
            assertThat(account.path("currencySymbol").asText()).isEqualTo("\u20B9");
            assertThat(account.path("dueSoonDays").asInt()).isEqualTo(45);
            assertThat(account.path("dueReminderDays").asInt()).isEqualTo(10);
            assertThat(account.path("supportEmail").asText()).isEqualTo("help@lendbridge.test");

            JsonNode statement = json(provider.client().get("/api/v1/provider/statements"));
            assertThat(statement.path("organizationName").asText()).isEqualTo("LendBridge Test Org");
            assertThat(statement.path("currencyCode").asText()).isEqualTo("INR");
            assertThat(statement.path("currencySymbol").asText()).isEqualTo("\u20B9");
            assertThat(statement.path("summary").path("statementFooter").asText()).isEqualTo("Custom footer for test statements.");
            // PDF generation remains safe with the rupee symbol.
            MockHttpServletResponse statementPdf = provider.client().get("/api/v1/provider/statements?format=pdf");
            assertThat(statementPdf.getStatus()).as(bodyOf(statementPdf)).isEqualTo(200);
            assertThat(statementPdf.getContentType()).startsWith("application/pdf");
            assertThat(new String(statementPdf.getContentAsByteArray(), 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

            // The change is audited with before -> after metadata for each changed setting.
            JsonNode auditPage = json(admin.get("/api/v1/admin/audit-logs?action=SETTINGS_UPDATED&sort=createdAt,desc&size=10"));
            assertThat(auditPage.path("totalElements").asLong()).isGreaterThanOrEqualTo(1);
            JsonNode audit = auditPage.path("content").get(0);
            assertThat(audit.path("action").asText()).isEqualTo("SETTINGS_UPDATED");
            assertThat(audit.path("entityType").asText()).isEqualTo("SYSTEM_SETTINGS");
            assertThat(audit.path("actorEmail").asText()).isEqualTo(ADMIN_EMAIL);
            assertThat(audit.path("summary").asText()).isEqualTo("System settings updated");
            JsonNode changes = audit.path("metadata");
            assertThat(changes.path("organization.name").asText()).isEqualTo(DEFAULT_ORG + " -> LendBridge Test Org");
            assertThat(changes.path("currency.symbol").asText()).isEqualTo("INR -> \u20B9");
            assertThat(changes.path("due_soon_days").asText()).isEqualTo("30 -> 45");
            assertThat(changes.path("due_reminder_days").asText()).isEqualTo("7 -> 10");
            assertThat(changes.path("support.email").asText()).isEqualTo("support@lendbridge.local -> help@lendbridge.test");
            assertThat(changes.has("currency.code")).isFalse();
        } finally {
            MockHttpServletResponse restore = admin.put("/api/v1/admin/settings", defaults);
            assertThat(restore.getStatus()).as("restore settings defaults; body=%s", bodyOf(restore)).isEqualTo(200);
            JsonNode restored = json(anon().get("/api/v1/settings/public"));
            assertThat(restored.path("organizationName").asText()).isEqualTo(DEFAULT_ORG);
            assertThat(restored.path("currencyCode").asText()).isEqualTo("INR");
            assertThat(restored.path("currencySymbol").asText()).isEqualTo("INR");
            assertThat(restored.path("dueSoonDays").asInt()).isEqualTo(30);
            assertThat(restored.path("dueReminderDays").asInt()).isEqualTo(7);
            assertThat(restored.path("supportEmail").asText()).isEqualTo("support@lendbridge.local");
            assertThat(restored.path("statementFooter").asText()).isEqualTo(DEFAULT_FOOTER);
        }
    }

    private static Map<String, Object> settingsPayload(String organizationName, String currencyCode, String currencySymbol,
                                                       Integer dueSoonDays, Integer dueReminderDays,
                                                       String supportEmail, String statementFooter) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("organizationName", organizationName);
        payload.put("currencyCode", currencyCode);
        payload.put("currencySymbol", currencySymbol);
        payload.put("dueSoonDays", dueSoonDays);
        payload.put("dueReminderDays", dueReminderDays);
        payload.put("supportEmail", supportEmail);
        payload.put("statementFooter", statementFooter);
        return payload;
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(base);
        copy.put(key, value);
        return copy;
    }

    private void assertSettingsFieldError(ApiClient admin, Map<String, Object> payload, String field) {
        MockHttpServletResponse response = admin.put("/api/v1/admin/settings", payload);
        assertThat(response.getStatus()).as("settings validation for %s; body=%s", field, bodyOf(response)).isEqualTo(400);
        JsonNode error = json(response);
        assertThat(error.path("errorCode").asText()).isEqualTo("VALIDATION_ERROR");
        assertThat(fieldErrorFields(error)).as("validation error for %s", field).contains(field);
    }

    private static String settingValue(JsonNode settings, String key) {
        for (JsonNode item : settings) {
            if (key.equals(item.path("key").asText())) {
                return item.path("value").asText();
            }
        }
        throw new AssertionError("Setting not found: " + key);
    }

    private static String summaryText(JsonNode report, String label) {
        for (JsonNode item : report.path("summary")) {
            if (label.equals(item.path("label").asText())) {
                return item.path("value").asText();
            }
        }
        throw new AssertionError("Summary item not found: " + label);
    }

    // ------------------------------------------------------------------ scheduled jobs

    @Test
    void scheduledJobsExpireInvitationsRefreshStatusesAndSendDueRemindersOnce() {
        ApiClient admin = loginAdmin();
        LocalDate today = Times.today();

        // ---------------- invitation expiry via daily maintenance
        Invitation expiring = invite(admin, "Expiring Invitee", uniqueEmail("expiring"), "FUNDS_PROVIDER");
        MockHttpServletResponse previewBefore = anon().get("/api/v1/auth/invitation?token=" + expiring.token());
        assertThat(previewBefore.getStatus()).isEqualTo(200);
        assertThat(json(previewBefore).path("status").asText()).isEqualTo("PENDING");
        assertThat(json(previewBefore).path("role").asText()).isEqualTo("FUNDS_PROVIDER");

        jdbcTemplate.update("update invitations set expires_at = ? where id = ?",
                Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5)), expiring.id());
        scheduledJobs.dailyMaintenance();
        assertThat(jdbcTemplate.queryForObject("select status from invitations where id = ?", String.class, expiring.id()))
                .isEqualTo("EXPIRED");

        expectError(anon().get("/api/v1/auth/invitation?token=" + expiring.token()), 410, "INVITATION_NOT_VALID");
        expectError(anon().post("/api/v1/auth/accept-invitation",
                Map.of("token", expiring.token(), "password", MEMBER_PASSWORD)), 410, "INVITATION_NOT_VALID");
        // Once expired, the same email can be invited again; the fresh invitation can still be revoked.
        String email = expiring.email();
        Invitation fresh = invite(admin, "Expiring Invitee", email, "FUNDS_PROVIDER");
        assertThat(fresh.id()).isNotEqualTo(expiring.id());
        MockHttpServletResponse revoke = admin.patch("/api/v1/admin/invitations/" + fresh.id() + "/revoke", null);
        assertThat(revoke.getStatus()).as(bodyOf(revoke)).isEqualTo(200);
        assertThat(json(revoke).path("status").asText()).isEqualTo("REVOKED");
        expectError(anon().get("/api/v1/auth/invitation?token=" + fresh.token()), 410, "INVITATION_NOT_VALID");
        JsonNode expiredList = json(admin.get("/api/v1/admin/invitations?status=EXPIRED&size=100"));
        boolean expiredListed = false;
        for (JsonNode item : expiredList.path("content")) {
            if (item.path("id").asLong() == expiring.id()) {
                expiredListed = true;
                assertThat(item.path("status").asText()).isEqualTo("EXPIRED");
            }
        }
        assertThat(expiredListed).isTrue();

        // ---------------- status refresh across both ledgers
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Jobs Provider", "jobs-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Jobs Recipient", "jobs-recipient");

        // A: first installment overdue, two upcoming (1000 each).
        long recordA = createPostedFundsReceived(admin, provider.id(), "3000.00", "0", 3, today.minusDays(20), today.minusDays(10));
        // B: first installment due today, second upcoming (1000 each).
        long recordB = createPostedFundsReceived(admin, provider.id(), "2000.00", "0", 2, today.minusDays(5), today);
        // C: partially paid future installment (400 of 1000 paid).
        long recordC = createPostedFundsReceived(admin, provider.id(), "3000.00", "0", 3, today.minusDays(10), today.plusDays(5));
        assertThat(admin.post("/api/v1/admin/provider-payments", providerPaymentPayload(recordC, "400.00", today)).getStatus())
                .isEqualTo(201);
        // D: recipient first installment overdue, second upcoming (1000 each).
        long recordD = createPostedFundsDisbursed(admin, recipient.id(), "2000.00", "0", 2, today.minusDays(5), today.minusDays(3));

        for (long id : List.of(recordA, recordB, recordC)) {
            jdbcTemplate.update("update provider_due_schedules set payment_status = 'UPCOMING' where funds_received_id = ? and schedule_version = 1", id);
        }
        jdbcTemplate.update("update recipient_due_schedules set payment_status = 'UPCOMING' where funds_disbursed_id = ? and schedule_version = 1", recordD);
        assertThat(providerStatuses(recordA)).containsExactly("UPCOMING", "UPCOMING", "UPCOMING");
        assertThat(recipientStatuses(recordD)).containsExactly("UPCOMING", "UPCOMING");

        int updated = scheduledJobs.refreshScheduleStatuses();
        assertThat(updated).as("updated schedule rows").isGreaterThanOrEqualTo(4);
        assertThat(providerStatuses(recordA)).containsExactly("OVERDUE", "UPCOMING", "UPCOMING");
        assertThat(providerStatuses(recordB)).containsExactly("DUE", "UPCOMING");
        assertThat(providerStatuses(recordC)).containsExactly("PARTIALLY_PAID", "UPCOMING", "UPCOMING");
        assertThat(recipientStatuses(recordD)).containsExactly("OVERDUE", "UPCOMING");
        // A second pass finds nothing left to change.
        assertThat(scheduledJobs.refreshScheduleStatuses()).isZero();
        // Stored statuses are also visible through the admin schedules listing (the shared test database holds
        // rows from other test classes, so rows are located by record id within the filtered page).
        JsonNode dueToday = json(admin.get("/api/v1/admin/schedules?ledger=PROVIDER&status=DUE&size=100"));
        JsonNode dueRowForRecordB = null;
        for (JsonNode row : dueToday.path("content")) {
            assertThat(row.path("paymentStatus").asText()).isEqualTo("DUE");
            if (row.path("recordId").asLong() == recordB) {
                assertThat(dueRowForRecordB).isNull();
                dueRowForRecordB = row;
            }
        }
        assertThat(dueRowForRecordB).isNotNull();
        assertThat(dueRowForRecordB.path("installmentNumber").asInt()).isEqualTo(1);
        JsonNode partial = json(admin.get("/api/v1/admin/schedules?ledger=PROVIDER&status=PARTIALLY_PAID&size=100"));
        JsonNode partialRowForRecordC = null;
        for (JsonNode row : partial.path("content")) {
            assertThat(row.path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");
            if (row.path("recordId").asLong() == recordC) {
                assertThat(partialRowForRecordC).isNull();
                partialRowForRecordC = row;
            }
        }
        assertThat(partialRowForRecordC).isNotNull();
        assertThat(partialRowForRecordC.path("paymentStatus").asText()).isEqualTo("PARTIALLY_PAID");

        // ---------------- due reminders (deduplicated per installment)
        Account remProvider = createAccount(admin, "FUNDS_PROVIDER", "Reminder Provider", "reminder-provider");
        Account remRecipient = createAccount(admin, "FUNDS_RECIPIENT", "Reminder Recipient", "reminder-recipient");
        Account remTodayProvider = createAccount(admin, "FUNDS_PROVIDER", "Reminder Today Provider", "reminder-today");

        long remP = createPostedFundsReceived(admin, remProvider.id(), "3000.00", "0", 3, today.minusDays(1), today.plusDays(2));
        long remR = createPostedFundsDisbursed(admin, remRecipient.id(), "2000.00", "0", 3, today.minusDays(1), today.plusDays(5));
        long remT = createPostedFundsReceived(admin, remTodayProvider.id(), "1500.00", "0", 2, today.minusDays(1), today);

        int created = scheduledJobs.sendDueReminders();
        assertThat(created).as("reminder notifications created").isGreaterThanOrEqualTo(3);
        // Re-running the job never duplicates reminders.
        assertThat(scheduledJobs.sendDueReminders()).isZero();

        String remPRef = String.format("FR-%06d", remP);
        JsonNode remPNotification = singleUpcomingDueNotification(remProvider.client(), remP);
        assertThat(remPNotification.path("title").asText()).isEqualTo("Upcoming installment due");
        assertThat(remPNotification.path("message").asText()).isEqualTo("Installment 1 of funds received " + remPRef
                + " (1000.00) is due on " + today.plusDays(2) + ".");
        assertThat(remPNotification.path("entityType").asText()).isEqualTo("FUNDS_RECEIVED");
        assertThat(remPNotification.path("read").asBoolean()).isFalse();

        String remRRef = String.format("FD-%06d", remR);
        JsonNode remRNotification = singleUpcomingDueNotification(remRecipient.client(), remR);
        assertThat(remRNotification.path("title").asText()).isEqualTo("Upcoming installment due");
        assertThat(remRNotification.path("message").asText()).isEqualTo("Installment 1 of funds disbursed " + remRRef
                + " (666.67) is due on " + today.plusDays(5) + ". Please ensure timely payment.");
        assertThat(remRNotification.path("entityType").asText()).isEqualTo("FUNDS_DISBURSED");

        String remTRef = String.format("FR-%06d", remT);
        JsonNode remTNotification = singleUpcomingDueNotification(remTodayProvider.client(), remT);
        assertThat(remTNotification.path("title").asText()).isEqualTo("Installment due today");
        assertThat(remTNotification.path("message").asText()).isEqualTo("Installment 1 of funds received " + remTRef
                + " (750.00) is due on " + today + ".");

        // Only the installment inside the reminder window produced a reminder.
        assertThat(json(remProvider.client().get("/api/v1/notifications?size=100")).path("content"))
                .allMatch(n -> !"UPCOMING_DUE".equals(n.path("type").asText()) || n.path("entityId").asLong() == remP);
        assertThat(json(remTodayProvider.client().get("/api/v1/notifications?size=100")).path("content"))
                .allMatch(n -> !"UPCOMING_DUE".equals(n.path("type").asText()) || n.path("entityId").asLong() == remT);

        // The dedupe key is persisted so a reminder is created at most once per user and installment.
        Long scheduleId = jdbcTemplate.queryForObject(
                "select id from provider_due_schedules where funds_received_id = ? and schedule_version = 1 and installment_number = 1",
                Long.class, remP);
        String dedupeKey = "due:PROVIDER:" + scheduleId + ":1";
        Integer dedupeCount = jdbcTemplate.queryForObject(
                "select count(*) from notifications where user_id = ? and dedupe_key = ?", Integer.class, remProvider.id(), dedupeKey);
        assertThat(dedupeCount).isEqualTo(1);
        Long recipientScheduleId = jdbcTemplate.queryForObject(
                "select id from recipient_due_schedules where funds_disbursed_id = ? and schedule_version = 1 and installment_number = 1",
                Long.class, remR);
        Integer recipientDedupeCount = jdbcTemplate.queryForObject(
                "select count(*) from notifications where user_id = ? and dedupe_key = ?", Integer.class, remRecipient.id(),
                "due:RECIPIENT:" + recipientScheduleId + ":1");
        assertThat(recipientDedupeCount).isEqualTo(1);
    }

    private Map<String, Object> providerPaymentPayload(long fundsReceivedId, String amount, LocalDate paymentDate) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fundsReceivedId", fundsReceivedId);
        payload.put("paymentDate", paymentDate.toString());
        payload.put("amount", new BigDecimal(amount));
        payload.put("reference", "UTR-JOBS-TEST");
        payload.put("method", "BANK_TRANSFER");
        payload.put("remarks", "Jobs test payment");
        return payload;
    }

    private List<String> providerStatuses(long recordId) {
        return jdbcTemplate.queryForList(
                "select payment_status from provider_due_schedules where funds_received_id = ? and schedule_version = 1 order by installment_number",
                String.class, recordId);
    }

    private List<String> recipientStatuses(long recordId) {
        return jdbcTemplate.queryForList(
                "select payment_status from recipient_due_schedules where funds_disbursed_id = ? and schedule_version = 1 order by installment_number",
                String.class, recordId);
    }

    private JsonNode singleUpcomingDueNotification(ApiClient client, long entityId) {
        MockHttpServletResponse response = client.get("/api/v1/notifications?size=100");
        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode matches = null;
        int count = 0;
        for (JsonNode item : json(response).path("content")) {
            if ("UPCOMING_DUE".equals(item.path("type").asText()) && item.path("entityId").asLong() == entityId) {
                matches = item;
                count++;
            }
        }
        assertThat(count).as("UPCOMING_DUE notifications for entity %s", entityId).isEqualTo(1);
        return matches;
    }

    // ------------------------------------------------------------------ admin users & OpenAPI

    @Test
    void adminUsersSearchStatusChangesAndOpenApiDocument() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Directory Provider", "directory-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Directory Recipient", "directory-recipient");

        // List with role, status and free-text filters.
        MockHttpServletResponse listResponse = admin.get("/api/v1/admin/users?role=FUNDS_PROVIDER&status=ACTIVE&q="
                + provider.email() + "&sort=email,asc");
        assertThat(listResponse.getStatus()).isEqualTo(200);
        JsonNode list = json(listResponse);
        assertThat(list.path("totalElements").asLong()).isEqualTo(1);
        JsonNode row = list.path("content").get(0);
        assertThat(row.path("id").asLong()).isEqualTo(provider.id());
        assertThat(row.path("fullName").asText()).isEqualTo("Directory Provider");
        assertThat(row.path("email").asText()).isEqualTo(provider.email());
        assertThat(row.path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        assertThat(row.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(row.path("kycStatus").asText()).isEqualTo("NOT_SUBMITTED");
        assertThat(list.toString()).doesNotContain("password");
        JsonNode noMatch = json(admin.get("/api/v1/admin/users?q=no-such-user-xyz"));
        assertThat(noMatch.path("totalElements").asLong()).isZero();

        // Profile endpoints for the user themselves.
        JsonNode me = json(admin.get("/api/v1/users/me"));
        long adminId = me.path("id").asLong();
        assertThat(me.path("role").asText()).isEqualTo("ADMIN");

        // Lookup and status changes.
        JsonNode byId = json(admin.get("/api/v1/admin/users/" + recipient.id()));
        assertThat(byId.path("email").asText()).isEqualTo(recipient.email());
        expectError(admin.get("/api/v1/admin/users/99999999"), 404, "USER_NOT_FOUND");
        expectError(admin.patch("/api/v1/admin/users/99999999/deactivate", null), 404, "USER_NOT_FOUND");

        MockHttpServletResponse deactivated = admin.patch("/api/v1/admin/users/" + recipient.id() + "/deactivate", null);
        assertThat(deactivated.getStatus()).as(bodyOf(deactivated)).isEqualTo(200);
        assertThat(json(deactivated).path("status").asText()).isEqualTo("INACTIVE");
        // Deactivation takes effect immediately: existing sessions and logins stop working.
        expectError(recipient.client().get("/api/v1/recipient/dashboard"), 401, "UNAUTHENTICATED");
        expectError(anon().login(recipient.email(), MEMBER_PASSWORD), 403, "ACCOUNT_INACTIVE");

        MockHttpServletResponse reactivated = admin.patch("/api/v1/admin/users/" + recipient.id() + "/activate", null);
        assertThat(reactivated.getStatus()).as(bodyOf(reactivated)).isEqualTo(200);
        assertThat(json(reactivated).path("status").asText()).isEqualTo("ACTIVE");
        assertThat(recipient.client().get("/api/v1/recipient/dashboard").getStatus()).isEqualTo(200);

        // Admins cannot deactivate themselves.
        expectError(admin.patch("/api/v1/admin/users/" + adminId + "/deactivate", null), 422, "CANNOT_MODIFY_SELF");

        // Status changes are audited.
        JsonNode deactivationAudit = json(admin.get("/api/v1/admin/audit-logs?action=USER_DEACTIVATED&entityType=USER&entityId="
                + recipient.id()));
        assertThat(deactivationAudit.path("totalElements").asLong()).isEqualTo(1);
        assertThat(json(admin.get("/api/v1/admin/audit-logs?action=USER_ACTIVATED&entityId=" + recipient.id()))
                .path("totalElements").asLong()).isEqualTo(1);

        // Access control.
        expectError(provider.client().get("/api/v1/admin/users"), 403, "FORBIDDEN");
        expectError(provider.client().patch("/api/v1/admin/users/" + recipient.id() + "/deactivate", null), 403, "FORBIDDEN");
        expectError(anon().get("/api/v1/admin/users"), 401, "UNAUTHENTICATED");

        // OpenAPI contract.
        MockHttpServletResponse docsResponse = anon().get("/v3/api-docs");
        assertThat(docsResponse.getStatus()).isEqualTo(200);
        JsonNode docs = json(docsResponse);
        assertThat(docs.path("openapi").asText()).startsWith("3.");
        assertThat(docs.path("info").path("title").asText()).isEqualTo("LendBridge API");
        assertThat(docs.path("info").path("version").asText()).isEqualTo("1.0.0");
        JsonNode paths = docs.path("paths");
        for (String expectedPath : List.of(
                "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/accept-invitation",
                "/api/v1/admin/dashboard", "/api/v1/admin/users", "/api/v1/admin/invitations",
                "/api/v1/admin/kyc", "/api/v1/admin/funds-received", "/api/v1/admin/funds-disbursed",
                "/api/v1/admin/provider-payments", "/api/v1/admin/recipient-payments",
                "/api/v1/admin/reports/overview", "/api/v1/admin/audit-logs", "/api/v1/admin/settings",
                "/api/v1/admin/schedules", "/api/v1/provider/dashboard", "/api/v1/provider/statements",
                "/api/v1/recipient/dashboard", "/api/v1/recipient/statements", "/api/v1/notifications",
                "/api/v1/settings/public")) {
            assertThat(paths.has(expectedPath)).as("OpenAPI path %s", expectedPath).isTrue();
        }
        JsonNode schemes = docs.path("components").path("securitySchemes");
        assertThat(schemes.path("bearerAuth").path("scheme").asText()).isEqualTo("bearer");
        assertThat(schemes.path("cookieAuth").path("in").asText()).isEqualTo("cookie");
        assertThat(schemes.path("cookieAuth").path("name").asText()).isEqualTo("lb_access");
        for (String tag : List.of("Authentication", "Admin - Reports", "Statements", "Notifications")) {
            boolean found = false;
            for (JsonNode tagNode : docs.path("tags")) {
                if (tag.equals(tagNode.path("name").asText())) {
                    found = true;
                    break;
                }
            }
            assertThat(found).as("OpenAPI tag %s", tag).isTrue();
        }

        MockHttpServletResponse swaggerUi = anon().get("/swagger-ui/index.html");
        assertThat(swaggerUi.getStatus()).isEqualTo(200);
        assertThat(bodyOf(swaggerUi).toLowerCase()).contains("swagger");
    }
}
