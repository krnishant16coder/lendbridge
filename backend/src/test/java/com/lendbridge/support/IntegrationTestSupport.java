package com.lendbridge.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lendbridge.notification.EmailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Base class for full-stack integration tests against a real MySQL instance (the "test" profile).
 * Uses the real Spring Security filter chain, Flyway-migrated schema and bootstrap admin account.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestSupport {

    protected static final String ADMIN_EMAIL = "admin@test.lendbridge.local";
    protected static final String ADMIN_PASSWORD = "TestAdmin@2026!";
    protected static final String MEMBER_PASSWORD = "Member@2026!";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    protected EmailService emailService;

    protected ApiClient anon() {
        return new ApiClient(mockMvc, objectMapper);
    }

    protected ApiClient loginAdmin() {
        ApiClient client = anon();
        MockHttpServletResponse response = client.login(ADMIN_EMAIL, ADMIN_PASSWORD);
        assertThat(response.getStatus())
                .as("Bootstrap admin login must succeed; body=%s", bodyOf(response))
                .isEqualTo(200);
        return client;
    }

    protected String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.lendbridge.local";
    }

    protected Invitation invite(ApiClient admin, String name, String email, String role) {
        MockHttpServletResponse response = admin.post("/api/v1/admin/invitations",
                Map.of("name", name, "email", email, "role", role));
        assertThat(response.getStatus())
                .as("Invitation creation must succeed; body=%s", bodyOf(response))
                .isEqualTo(201);
        JsonNode body = json(response);
        String inviteUrl = body.path("inviteUrl").asText(null);
        assertThat(inviteUrl).as("inviteUrl is returned while MAIL_ENABLED=false").isNotBlank();
        String token = inviteUrl.substring(inviteUrl.indexOf("token=") + "token=".length());
        return new Invitation(body.get("id").asLong(), email, token, inviteUrl);
    }

    /** Invites a user, accepts the invitation and logs the new account in (web session). */
    protected Account createAccount(ApiClient admin, String role, String name, String emailPrefix) {
        String email = uniqueEmail(emailPrefix);
        Invitation invitation = invite(admin, name, email, role);
        ApiClient registration = anon();
        MockHttpServletResponse accepted = registration.post("/api/v1/auth/accept-invitation",
                Map.of("token", invitation.token(), "password", MEMBER_PASSWORD));
        assertThat(accepted.getStatus())
                .as("Invitation acceptance must succeed; body=%s", bodyOf(accepted))
                .isEqualTo(201);
        long id = json(accepted).get("id").asLong();
        ApiClient client = anon();
        MockHttpServletResponse loggedIn = client.login(email, MEMBER_PASSWORD);
        assertThat(loggedIn.getStatus())
                .as("New account login must succeed; body=%s", bodyOf(loggedIn))
                .isEqualTo(200);
        return new Account(id, email, name, client);
    }

    // ------------------------------------------------------------------ ledger scenario helpers

    protected Map<String, Object> fundsReceivedPayload(long providerUserId, String amount, String annualRate,
                                                       int tenureMonths, LocalDate dateReceived, LocalDate firstDueDate) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("providerUserId", providerUserId);
        payload.put("amountProvided", new BigDecimal(amount));
        payload.put("dateReceived", dateReceived.toString());
        payload.put("annualRate", new BigDecimal(annualRate));
        payload.put("tenureMonths", tenureMonths);
        payload.put("firstDueDate", firstDueDate.toString());
        payload.put("calculationMethod", "REDUCING_BALANCE");
        payload.put("remarks", "Integration test record");
        return payload;
    }

    protected Map<String, Object> fundsDisbursedPayload(long recipientUserId, String amount, String annualRate,
                                                        int tenureMonths, LocalDate disbursementDate, LocalDate firstDueDate) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipientUserId", recipientUserId);
        payload.put("amountDisbursed", new BigDecimal(amount));
        payload.put("disbursementDate", disbursementDate.toString());
        payload.put("annualRate", new BigDecimal(annualRate));
        payload.put("tenureMonths", tenureMonths);
        payload.put("firstDueDate", firstDueDate.toString());
        payload.put("calculationMethod", "REDUCING_BALANCE");
        payload.put("remarks", "Integration test record");
        return payload;
    }

    protected long createDraftFundsReceived(ApiClient admin, long providerUserId, String amount, String annualRate,
                                            int tenureMonths, LocalDate dateReceived, LocalDate firstDueDate) {
        MockHttpServletResponse response = admin.post("/api/v1/admin/funds-received",
                fundsReceivedPayload(providerUserId, amount, annualRate, tenureMonths, dateReceived, firstDueDate));
        assertThat(response.getStatus()).as("create funds received; body=%s", bodyOf(response)).isEqualTo(201);
        return json(response).path("id").asLong();
    }

    protected JsonNode postFundsReceived(ApiClient admin, long id) {
        MockHttpServletResponse response = admin.post("/api/v1/admin/funds-received/" + id + "/post", null);
        assertThat(response.getStatus()).as("post funds received; body=%s", bodyOf(response)).isEqualTo(200);
        return json(response);
    }

    protected long createPostedFundsReceived(ApiClient admin, long providerUserId, String amount, String annualRate,
                                             int tenureMonths, LocalDate dateReceived, LocalDate firstDueDate) {
        long id = createDraftFundsReceived(admin, providerUserId, amount, annualRate, tenureMonths, dateReceived, firstDueDate);
        postFundsReceived(admin, id);
        return id;
    }

    protected long createDraftFundsDisbursed(ApiClient admin, long recipientUserId, String amount, String annualRate,
                                             int tenureMonths, LocalDate disbursementDate, LocalDate firstDueDate) {
        MockHttpServletResponse response = admin.post("/api/v1/admin/funds-disbursed",
                fundsDisbursedPayload(recipientUserId, amount, annualRate, tenureMonths, disbursementDate, firstDueDate));
        assertThat(response.getStatus()).as("create funds disbursed; body=%s", bodyOf(response)).isEqualTo(201);
        return json(response).path("id").asLong();
    }

    protected JsonNode postFundsDisbursed(ApiClient admin, long id) {
        MockHttpServletResponse response = admin.post("/api/v1/admin/funds-disbursed/" + id + "/post", null);
        assertThat(response.getStatus()).as("post funds disbursed; body=%s", bodyOf(response)).isEqualTo(200);
        return json(response);
    }

    protected long createPostedFundsDisbursed(ApiClient admin, long recipientUserId, String amount, String annualRate,
                                              int tenureMonths, LocalDate disbursementDate, LocalDate firstDueDate) {
        long id = createDraftFundsDisbursed(admin, recipientUserId, amount, annualRate, tenureMonths, disbursementDate, firstDueDate);
        postFundsDisbursed(admin, id);
        return id;
    }

    protected long recordProviderPayment(ApiClient admin, long fundsReceivedId, String amount, LocalDate paymentDate) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fundsReceivedId", fundsReceivedId);
        payload.put("paymentDate", paymentDate.toString());
        payload.put("amount", new BigDecimal(amount));
        payload.put("reference", "UTR-PROVIDER-TEST");
        payload.put("method", "BANK_TRANSFER");
        payload.put("remarks", "Integration test payment");
        MockHttpServletResponse response = admin.post("/api/v1/admin/provider-payments", payload);
        assertThat(response.getStatus()).as("record provider payment; body=%s", bodyOf(response)).isEqualTo(201);
        return json(response).path("id").asLong();
    }

    protected long recordRecipientPayment(ApiClient admin, long fundsDisbursedId, String amount, LocalDate paymentDate) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fundsDisbursedId", fundsDisbursedId);
        payload.put("paymentDate", paymentDate.toString());
        payload.put("amount", new BigDecimal(amount));
        payload.put("reference", "UTR-RECIPIENT-TEST");
        payload.put("method", "UPI");
        payload.put("remarks", "Integration test payment");
        MockHttpServletResponse response = admin.post("/api/v1/admin/recipient-payments", payload);
        assertThat(response.getStatus()).as("record recipient payment; body=%s", bodyOf(response)).isEqualTo(201);
        return json(response).path("id").asLong();
    }

    protected JsonNode json(MockHttpServletResponse response) {
        try {
            return objectMapper.readTree(response.getContentAsByteArray());
        } catch (Exception ex) {
            throw new IllegalStateException("Response is not JSON: " + bodyOf(response), ex);
        }
    }

    protected static String bodyOf(MockHttpServletResponse response) {
        try {
            return response.getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Response body is unreadable", ex);
        }
    }

    /** Asserts the standard ApiError envelope and returns it for further assertions. */
    protected JsonNode expectError(MockHttpServletResponse response, int expectedStatus, String expectedErrorCode) {
        assertThat(response.getStatus())
                .as("HTTP status; body=%s", bodyOf(response))
                .isEqualTo(expectedStatus);
        JsonNode body = json(response);
        assertThat(body.path("status").asInt()).as("error envelope status").isEqualTo(expectedStatus);
        assertThat(body.path("errorCode").asText()).as("error code; body=%s", bodyOf(response)).isEqualTo(expectedErrorCode);
        assertThat(body.path("message").asText()).isNotBlank();
        assertThat(body.path("requestId").asText()).isNotBlank();
        assertThat(body.path("timestamp").asText()).isNotBlank();
        assertThat(body.path("path").asText()).startsWith("/api/v1/");
        return body;
    }

    protected static List<String> fieldErrorFields(JsonNode errorBody) {
        List<String> fields = new ArrayList<>();
        errorBody.path("fieldErrors").forEach(item -> fields.add(item.path("field").asText()));
        return fields;
    }
}
