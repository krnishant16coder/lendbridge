package com.lendbridge.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.lendbridge.support.Account;
import com.lendbridge.support.ApiClient;
import com.lendbridge.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * KYC manual review: submission, document validation & private storage, owner/admin document access,
 * approve/reject decisions, resubmission after rejection and role restrictions.
 */
class KycIntegrationTest extends IntegrationTestSupport {

    private static final byte[] PDF_BYTES = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] PNG_BYTES = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D};

    private Map<String, String> validFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("fullName", "Kyc Test Person");
        fields.put("dateOfBirth", "1990-05-15");
        fields.put("phone", "+91 98765 43210");
        fields.put("address", "12 MG Road, Bengaluru 560001");
        fields.put("idDocumentType", "PASSPORT");
        fields.put("idDocumentNumber", "P1234567");
        return fields;
    }

    private static MockMultipartFile pdf(String name) {
        return new MockMultipartFile("documents", name, "application/pdf", PDF_BYTES);
    }

    @Test
    void kycSubmissionApprovalAndPrivateDocumentAccess() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "KYC Provider", "kyc-provider");
        Account other = createAccount(admin, "FUNDS_RECIPIENT", "KYC Other", "kyc-other");
        ApiClient owner = provider.client();

        // Before any submission.
        MockHttpServletResponse initial = owner.get("/api/v1/kyc/me");
        assertThat(initial.getStatus()).isEqualTo(200);
        assertThat(json(initial).path("status").asText()).isEqualTo("NOT_SUBMITTED");
        assertThat(json(initial).path("id").isMissingNode() || json(initial).path("id").isNull()).isTrue();
        assertThat(json(owner.get("/api/v1/users/me")).path("kycStatus").asText()).isEqualTo("NOT_SUBMITTED");

        // Submit with a valid PDF document.
        MockHttpServletResponse submitted = owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(pdf("passport.pdf")));
        assertThat(submitted.getStatus()).as(bodyOf(submitted)).isEqualTo(200);
        JsonNode kyc = json(submitted);
        long kycId = kyc.path("id").asLong();
        assertThat(kycId).isPositive();
        assertThat(kyc.path("status").asText()).isEqualTo("PENDING");
        assertThat(kyc.path("fullName").asText()).isEqualTo("Kyc Test Person");
        assertThat(kyc.path("idDocumentType").asText()).isEqualTo("PASSPORT");
        assertThat(kyc.path("documentCount").asInt()).isEqualTo(1);
        assertThat(kyc.path("documents")).hasSize(1);
        JsonNode document = kyc.path("documents").get(0);
        long documentId = document.path("id").asLong();
        assertThat(document.path("originalFileName").asText()).isEqualTo("passport.pdf");
        assertThat(document.path("contentType").asText()).isEqualTo("application/pdf");
        assertThat(document.path("fileSize").asLong()).isEqualTo(PDF_BYTES.length);
        // The private storage file name is never exposed through the API.
        assertThat(bodyOf(submitted)).doesNotContain("storedFileName").doesNotContain("storagePath");
        assertThat(kyc.path("history")).isNotEmpty();
        assertThat(kyc.path("history").get(0).path("action").asText()).isEqualTo("SUBMITTED");

        // The user's profile reflects the pending KYC state.
        assertThat(json(owner.get("/api/v1/users/me")).path("kycStatus").asText()).isEqualTo("PENDING");

        // Admin sees the submission in the pending queue and in the filtered list.
        ApiClient adminClient = loginAdmin();
        MockHttpServletResponse pending = adminClient.get("/api/v1/admin/kyc/pending?size=100");
        assertThat(pending.getStatus()).isEqualTo(200);
        assertThat(containsId(json(pending).path("content"), kycId)).isTrue();
        MockHttpServletResponse filtered = adminClient.get("/api/v1/admin/kyc?status=PENDING&size=100");
        assertThat(filtered.getStatus()).isEqualTo(200);
        assertThat(containsId(json(filtered).path("content"), kycId)).isTrue();
        // List view omits document lists; full detail exposes them.
        JsonNode detail = json(adminClient.get("/api/v1/admin/kyc/" + kycId));
        assertThat(detail.path("status").asText()).isEqualTo("PENDING");
        assertThat(detail.path("documents")).hasSize(1);
        assertThat(detail.path("history")).isNotEmpty();

        // Owner downloads the document.
        MockHttpServletResponse ownerDownload = owner.get("/api/v1/kyc/documents/" + documentId);
        assertThat(ownerDownload.getStatus()).isEqualTo(200);
        assertThat(ownerDownload.getContentType()).startsWith("application/pdf");
        assertThat(ownerDownload.getContentAsByteArray()).isEqualTo(PDF_BYTES);
        assertThat(ownerDownload.getHeader("Cache-Control")).contains("no-store");
        assertThat(ownerDownload.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(ownerDownload.getHeader("Content-Disposition")).contains("inline").contains("passport.pdf");

        // Admin can download and the access is audited.
        MockHttpServletResponse adminDownload = adminClient.get("/api/v1/kyc/documents/" + documentId);
        assertThat(adminDownload.getStatus()).isEqualTo(200);
        assertThat(adminDownload.getContentAsByteArray()).isEqualTo(PDF_BYTES);
        MockHttpServletResponse accessAudit = adminClient.get(
                "/api/v1/admin/audit-logs?action=KYC_DOCUMENT_ACCESSED&entityId=" + documentId);
        assertThat(json(accessAudit).path("totalElements").asLong()).isEqualTo(1);

        // Other account holders must not know the document exists (404, not 403).
        expectError(other.client().get("/api/v1/kyc/documents/" + documentId), 404, "KYC_DOCUMENT_NOT_FOUND");
        expectError(anon().get("/api/v1/kyc/documents/" + documentId), 401, "UNAUTHENTICATED");
        expectError(owner.get("/api/v1/kyc/documents/99999999"), 404, "KYC_DOCUMENT_NOT_FOUND");

        // Admin approves; repeated decisions are rejected.
        MockHttpServletResponse approved = adminClient.patch("/api/v1/admin/kyc/" + kycId + "/approve", null);
        assertThat(approved.getStatus()).isEqualTo(200);
        JsonNode approvedBody = json(approved);
        assertThat(approvedBody.path("status").asText()).isEqualTo("APPROVED");
        assertThat(approvedBody.path("reviewedByName").asText()).isEqualTo("Test Administrator");
        assertThat(approvedBody.path("reviewedAt").asText()).isNotBlank();
        assertThat(approvedBody.path("rejectionReason").isMissingNode() || approvedBody.path("rejectionReason").isNull()).isTrue();
        assertThat(containsAction(approvedBody.path("history"), "APPROVED")).isTrue();
        expectError(adminClient.patch("/api/v1/admin/kyc/" + kycId + "/approve", null), 422, "KYC_NOT_PENDING");
        expectError(adminClient.patch("/api/v1/admin/kyc/" + kycId + "/reject", Map.of("reason", "Too late")),
                422, "KYC_NOT_PENDING");

        // Profile now shows APPROVED and the owner was notified.
        assertThat(json(owner.get("/api/v1/kyc/me")).path("status").asText()).isEqualTo("APPROVED");
        assertThat(json(owner.get("/api/v1/users/me")).path("kycStatus").asText()).isEqualTo("APPROVED");
        JsonNode notifications = json(owner.get("/api/v1/notifications?size=50"));
        assertThat(containsNotificationType(notifications.path("content"), "KYC_APPROVED")).isTrue();

        // Approved KYC can no longer be resubmitted.
        JsonNode resubmit = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(pdf("again.pdf"))),
                422, "KYC_ALREADY_APPROVED");
        assertThat(resubmit.path("errorCode").asText()).isEqualTo("KYC_ALREADY_APPROVED");

        // Unknown KYC id.
        expectError(adminClient.get("/api/v1/admin/kyc/99999999"), 404, "KYC_NOT_FOUND");
    }

    @Test
    void kycValidationAndRoleRestrictions() {
        ApiClient admin = loginAdmin();
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "KYC Validation", "kyc-validation");
        ApiClient owner = recipient.client();

        // Missing supporting document.
        JsonNode noDocs = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), List.of()), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(noDocs)).contains("documents");

        // Unsupported content type.
        MockMultipartFile textFile = new MockMultipartFile("documents", "notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
        JsonNode badType = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(textFile)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badType)).contains("documents");

        // Declared PDF whose content is not a PDF (magic-byte check).
        MockMultipartFile fakePdf = new MockMultipartFile("documents", "fake.pdf", "application/pdf",
                "this is not really a pdf".getBytes(StandardCharsets.UTF_8));
        JsonNode badSignature = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(fakePdf)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(badSignature)).contains("documents");

        // Empty file.
        MockMultipartFile empty = new MockMultipartFile("documents", "empty.pdf", "application/pdf", new byte[0]);
        JsonNode emptyResult = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(empty)), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(emptyResult)).contains("documents");

        // Too many documents (limit is 5 per KYC record).
        List<MockMultipartFile> six = List.of(pdf("1.pdf"), pdf("2.pdf"), pdf("3.pdf"), pdf("4.pdf"), pdf("5.pdf"), pdf("6.pdf"));
        JsonNode tooMany = expectError(owner.postMultipart("/api/v1/kyc/me", validFields(), six), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(tooMany)).contains("documents");

        // Under-age applicant.
        Map<String, String> underage = validFields();
        underage.put("dateOfBirth", LocalDate.now().minusYears(10).toString());
        JsonNode tooYoung = expectError(owner.postMultipart("/api/v1/kyc/me", underage, List.of(pdf("id.pdf"))), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(tooYoung)).contains("dateOfBirth");

        // Bean-validation failures return field errors and create nothing.
        Map<String, String> invalid = validFields();
        invalid.put("fullName", "");
        invalid.put("idDocumentNumber", "");
        invalid.put("phone", "abc");
        JsonNode invalidFields = expectError(owner.postMultipart("/api/v1/kyc/me", invalid, List.of(pdf("id.pdf"))), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(invalidFields)).contains("fullName", "idDocumentNumber", "phone");

        // None of the rejected attempts created a KYC record.
        assertThat(json(owner.get("/api/v1/kyc/me")).path("status").asText()).isEqualTo("NOT_SUBMITTED");

        // ADMIN cannot submit account-holder KYC.
        expectError(admin.postMultipart("/api/v1/kyc/me", validFields(), List.of(pdf("id.pdf"))), 403, "KYC_NOT_APPLICABLE");

        // Account holders cannot reach admin KYC endpoints.
        expectError(owner.get("/api/v1/admin/kyc"), 403, "FORBIDDEN");
        expectError(owner.patch("/api/v1/admin/kyc/1/approve", null), 403, "FORBIDDEN");

        // An admin is not an account holder: no KYC record concept applies, status comes back as NOT_SUBMITTED without a row.
        // (The endpoint is accessible to any authenticated user, but writes are blocked above.)
        MockHttpServletResponse adminKyc = admin.get("/api/v1/kyc/me");
        assertThat(adminKyc.getStatus()).isEqualTo(200);
    }

    @Test
    void kycRejectionAndResubmission() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "KYC Reject", "kyc-reject");
        ApiClient owner = provider.client();

        MockHttpServletResponse submitted = owner.postMultipart("/api/v1/kyc/me", validFields(), List.of(pdf("first.pdf")));
        assertThat(submitted.getStatus()).isEqualTo(200);
        long kycId = json(submitted).path("id").asLong();

        // Rejection requires a reason.
        JsonNode blankReason = expectError(admin.patch("/api/v1/admin/kyc/" + kycId + "/reject", Map.of("reason", "   ")),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(blankReason)).contains("reason");

        MockHttpServletResponse rejected = admin.patch("/api/v1/admin/kyc/" + kycId + "/reject",
                Map.of("reason", "Address proof is illegible"));
        assertThat(rejected.getStatus()).isEqualTo(200);
        JsonNode rejectedBody = json(rejected);
        assertThat(rejectedBody.path("status").asText()).isEqualTo("REJECTED");
        assertThat(rejectedBody.path("rejectionReason").asText()).isEqualTo("Address proof is illegible");
        assertThat(containsAction(rejectedBody.path("history"), "REJECTED")).isTrue();

        // The owner is notified with the reason.
        JsonNode notifications = json(owner.get("/api/v1/notifications?size=50"));
        JsonNode kycRejected = findByType(notifications.path("content"), "KYC_REJECTED");
        assertThat(kycRejected).as("KYC_REJECTED notification").isNotNull();
        assertThat(kycRejected.path("message").asText()).contains("Address proof is illegible");
        assertThat(kycRejected.path("read").asBoolean()).isFalse();

        // Rejecting again is refused.
        expectError(admin.patch("/api/v1/admin/kyc/" + kycId + "/reject", Map.of("reason", "Again")), 422, "KYC_NOT_PENDING");

        // Resubmission is allowed after rejection (a new document is optional when documents already exist).
        Map<String, String> corrected = validFields();
        corrected.put("address", "14 Residency Road, Bengaluru 560025");
        MockMultipartFile png = new MockMultipartFile("documents", "address-proof.png", "image/png", PNG_BYTES);
        MockHttpServletResponse resubmitted = owner.postMultipart("/api/v1/kyc/me", corrected, List.of(png));
        assertThat(resubmitted.getStatus()).as(bodyOf(resubmitted)).isEqualTo(200);
        JsonNode resubmittedBody = json(resubmitted);
        assertThat(resubmittedBody.path("id").asLong()).isEqualTo(kycId);
        assertThat(resubmittedBody.path("status").asText()).isEqualTo("PENDING");
        assertThat(resubmittedBody.path("rejectionReason").isMissingNode() || resubmittedBody.path("rejectionReason").isNull()).isTrue();
        assertThat(resubmittedBody.path("address").asText()).isEqualTo("14 Residency Road, Bengaluru 560025");
        assertThat(resubmittedBody.path("documentCount").asInt()).isEqualTo(2);
        assertThat(containsAction(resubmittedBody.path("history"), "REJECTED")).isTrue();
        assertThat(containsAction(resubmittedBody.path("history"), "SUBMITTED")).isTrue();

        // The admin can now approve the corrected submission.
        MockHttpServletResponse approved = admin.patch("/api/v1/admin/kyc/" + kycId + "/approve", null);
        assertThat(approved.getStatus()).isEqualTo(200);
        assertThat(json(approved).path("status").asText()).isEqualTo("APPROVED");
        assertThat(json(owner.get("/api/v1/users/me")).path("kycStatus").asText()).isEqualTo("APPROVED");
    }

    private static boolean containsId(JsonNode array, long id) {
        for (JsonNode item : array) {
            if (item.path("id").asLong() == id) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAction(JsonNode history, String action) {
        for (JsonNode item : history) {
            if (action.equals(item.path("action").asText())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsNotificationType(JsonNode array, String type) {
        return findByType(array, type) != null;
    }

    private static JsonNode findByType(JsonNode array, String type) {
        for (JsonNode item : array) {
            if (type.equals(item.path("type").asText())) {
                return item;
            }
        }
        return null;
    }
}
