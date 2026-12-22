package com.lendbridge.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.lendbridge.support.Account;
import com.lendbridge.support.ApiClient;
import com.lendbridge.support.IntegrationTestSupport;
import com.lendbridge.support.Invitation;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * End-to-end security tests: JWT cookies + CSRF, mobile bearer tokens, refresh token rotation and
 * reuse detection, invitation-only onboarding, role isolation, account deactivation and password reset.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthAndSecurityIntegrationTest extends IntegrationTestSupport {

    @Test
    @Order(1)
    void loginSetsHttpOnlyCookiesAndReturnsCsrfToken() {
        ApiClient admin = anon();
        MockHttpServletResponse response = admin.login(ADMIN_EMAIL, ADMIN_PASSWORD);

        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode body = json(response);
        assertThat(body.at("/user/email").asText()).isEqualTo(ADMIN_EMAIL);
        assertThat(body.at("/user/role").asText()).isEqualTo("ADMIN");
        assertThat(body.at("/user/status").asText()).isEqualTo("ACTIVE");
        assertThat(body.path("csrfToken").asText()).isNotBlank();
        assertThat(body.path("accessToken").isMissingNode() || body.path("accessToken").isNull()).isTrue();
        assertThat(body.path("refreshToken").isMissingNode() || body.path("refreshToken").isNull()).isTrue();
        assertThat(body.path("tokenType").isMissingNode() || body.path("tokenType").isNull()).isTrue();
        assertThat(body.path("expiresIn").asLong()).isPositive();

        List<String> setCookies = response.getHeaders("Set-Cookie");
        assertThat(setCookies).hasSize(3);
        String access = header(setCookies, "lb_access=");
        assertThat(access).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
        String refresh = header(setCookies, "lb_refresh=");
        assertThat(refresh).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/v1/auth");
        String csrfCookie = header(setCookies, "lb_csrf=");
        assertThat(csrfCookie).doesNotContain("HttpOnly").contains("SameSite=Lax").contains("Path=/");
        assertThat(csrfCookie).contains("lb_csrf=" + body.path("csrfToken").asText());
        // Secure flag is disabled explicitly for the test profile.
        assertThat(access).doesNotContain("Secure");

        assertThat(admin.cookies).containsKeys("lb_access", "lb_refresh", "lb_csrf");
        assertThat(admin.csrf).isEqualTo(body.path("csrfToken").asText());

        // The access cookie authenticates subsequent requests.
        MockHttpServletResponse me = admin.get("/api/v1/users/me");
        assertThat(me.getStatus()).isEqualTo(200);
        assertThat(json(me).path("email").asText()).isEqualTo(ADMIN_EMAIL);
    }

    @Test
    @Order(2)
    void unauthenticatedRequestsAndInvalidCredentialsAreRejected() {
        ApiClient anon = anon();
        expectError(anon.get("/api/v1/users/me"), 401, "UNAUTHENTICATED");
        expectError(anon.get("/api/v1/admin/users"), 401, "UNAUTHENTICATED");
        expectError(anon.get("/api/v1/admin/reports/overview"), 401, "UNAUTHENTICATED");
        expectError(anon.get("/api/v1/notifications"), 401, "UNAUTHENTICATED");
        expectError(anon.get("/api/v1/provider/dashboard"), 401, "UNAUTHENTICATED");
        expectError(anon.get("/api/v1/recipient/statements"), 401, "UNAUTHENTICATED");

        // Wrong password and unknown email return the exact same error (no account enumeration).
        MockHttpServletResponse wrongPassword = anon.post("/api/v1/auth/login",
                Map.of("email", ADMIN_EMAIL, "password", "WrongPassword@123"));
        JsonNode wrongBody = expectError(wrongPassword, 401, "INVALID_CREDENTIALS");
        MockHttpServletResponse unknownEmail = anon.post("/api/v1/auth/login",
                Map.of("email", uniqueEmail("nobody"), "password", "WrongPassword@123"));
        JsonNode unknownBody = expectError(unknownEmail, 401, "INVALID_CREDENTIALS");
        assertThat(unknownBody.path("message").asText()).isEqualTo(wrongBody.path("message").asText());
        assertThat(wrongPassword.getHeaders("Set-Cookie")).isEmpty();

        // Request validation uses the standard error envelope with field errors.
        JsonNode validation = expectError(anon.post("/api/v1/auth/login", Map.of("email", "not-an-email", "password", "")),
                400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(validation)).contains("email", "password");

        // Public endpoints stay reachable anonymously.
        assertThat(anon.get("/api/v1/settings/public").getStatus()).isEqualTo(200);
        assertThat(anon.get("/actuator/health").getStatus()).isEqualTo(200);
        assertThat(anon.get("/v3/api-docs").getStatus()).isEqualTo(200);
        assertThat(anon.get("/swagger-ui/index.html").getStatus()).isEqualTo(200);

        // There is no public self-registration endpoint.
        MockHttpServletResponse register = anon.post("/api/v1/auth/register",
                Map.of("email", uniqueEmail("selfreg"), "password", "SelfReg@2026!"));
        assertThat(register.getStatus()).isIn(401, 404, 405);
    }

    @Test
    @Order(3)
    void csrfDoubleSubmitIsRequiredForCookieAuthenticatedMutations() {
        ApiClient admin = loginAdmin();
        String email = uniqueEmail("csrf");
        Map<String, Object> payload = Map.of("name", "CSRF Target", "email", email, "role", "FUNDS_PROVIDER");
        String validCsrf = admin.csrf;

        // Missing header -> rejected before reaching the controller.
        admin.csrf = null;
        expectError(admin.post("/api/v1/admin/invitations", payload), 403, "CSRF_TOKEN_INVALID");

        // Header that does not match the lb_csrf cookie -> rejected.
        admin.csrf = "not-the-cookie-value";
        expectError(admin.post("/api/v1/admin/invitations", payload), 403, "CSRF_TOKEN_INVALID");

        // Matching cookie + header -> accepted.
        admin.csrf = validCsrf;
        MockHttpServletResponse created = admin.post("/api/v1/admin/invitations", payload);
        assertThat(created.getStatus()).isEqualTo(201);
        assertThat(json(created).path("email").asText()).isEqualTo(email);

        // Safe methods do not require the CSRF header.
        admin.csrf = null;
        assertThat(admin.get("/api/v1/admin/invitations?size=5").getStatus()).isEqualTo(200);
        admin.csrf = validCsrf;
    }

    @Test
    @Order(4)
    void invitationOnlyOnboardingFlow() {
        ApiClient admin = loginAdmin();
        String email = uniqueEmail("invitee");
        Invitation invitation = invite(admin, "Invitee Person", email, "FUNDS_PROVIDER");
        assertThat(invitation.inviteUrl()).startsWith("http://localhost:5173/accept-invitation?token=");

        // Public preview shows masked email and role, never the raw address.
        ApiClient anon = anon();
        MockHttpServletResponse preview = anon.get("/api/v1/auth/invitation?token=" + invitation.token());
        assertThat(preview.getStatus()).isEqualTo(200);
        JsonNode previewBody = json(preview);
        assertThat(previewBody.path("name").asText()).isEqualTo("Invitee Person");
        assertThat(previewBody.path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        assertThat(previewBody.path("status").asText()).isEqualTo("PENDING");
        assertThat(previewBody.path("email").asText()).isNotEqualTo(email).contains("*");

        // Unknown token -> 404; missing parameter -> 400.
        expectError(anon.get("/api/v1/auth/invitation?token=" + "A".repeat(43)), 404, "INVITATION_NOT_FOUND");
        expectError(anon.get("/api/v1/auth/invitation"), 400, "INVALID_PARAMETER");

        // Weak password is rejected with field-level details, invitation stays usable.
        JsonNode weak = expectError(anon.post("/api/v1/auth/accept-invitation",
                Map.of("token", invitation.token(), "password", "weak")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(weak)).contains("password");
        assertThat(anon.get("/api/v1/auth/invitation?token=" + invitation.token()).getStatus()).isEqualTo(200);

        // Valid acceptance creates an ACTIVE account.
        MockHttpServletResponse accepted = anon.post("/api/v1/auth/accept-invitation",
                Map.of("token", invitation.token(), "password", MEMBER_PASSWORD));
        assertThat(accepted.getStatus()).isEqualTo(201);
        JsonNode user = json(accepted);
        assertThat(user.path("email").asText()).isEqualTo(email);
        assertThat(user.path("fullName").asText()).isEqualTo("Invitee Person");
        assertThat(user.path("role").asText()).isEqualTo("FUNDS_PROVIDER");
        assertThat(user.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(user.path("kycStatus").asText()).isEqualTo("NOT_SUBMITTED");

        // Invitations are single-use.
        expectError(anon.post("/api/v1/auth/accept-invitation",
                Map.of("token", invitation.token(), "password", MEMBER_PASSWORD)), 410, "INVITATION_NOT_VALID");
        expectError(anon.get("/api/v1/auth/invitation?token=" + invitation.token()), 410, "INVITATION_NOT_VALID");

        // The new account can sign in.
        ApiClient invitee = anon();
        MockHttpServletResponse login = invitee.login(email, MEMBER_PASSWORD);
        assertThat(login.getStatus()).isEqualTo(200);
        assertThat(json(login).at("/user/role").asText()).isEqualTo("FUNDS_PROVIDER");

        // Existing accounts cannot be invited again.
        expectError(admin.post("/api/v1/admin/invitations",
                Map.of("name", "Dup", "email", email, "role", "FUNDS_PROVIDER")), 409, "EMAIL_ALREADY_REGISTERED");

        // Only one pending invitation per email; revoking invalidates the link.
        String pendingEmail = uniqueEmail("pending");
        Invitation pending = invite(admin, "Pending Person", pendingEmail, "FUNDS_RECIPIENT");
        expectError(admin.post("/api/v1/admin/invitations",
                Map.of("name", "Pending Again", "email", pendingEmail, "role", "FUNDS_RECIPIENT")), 409, "INVITATION_ALREADY_PENDING");

        MockHttpServletResponse revoked = admin.patch("/api/v1/admin/invitations/" + pending.id() + "/revoke", null);
        assertThat(revoked.getStatus()).isEqualTo(200);
        assertThat(json(revoked).path("status").asText()).isEqualTo("REVOKED");
        expectError(admin.patch("/api/v1/admin/invitations/" + pending.id() + "/revoke", null), 422, "INVITATION_NOT_PENDING");
        expectError(anon.get("/api/v1/auth/invitation?token=" + pending.token()), 410, "INVITATION_NOT_VALID");
        expectError(anon.post("/api/v1/auth/accept-invitation",
                Map.of("token", pending.token(), "password", MEMBER_PASSWORD)), 410, "INVITATION_NOT_VALID");

        // Malformed invitation payloads are validated.
        JsonNode invalid = expectError(admin.post("/api/v1/admin/invitations",
                Map.of("name", "", "email", "nope", "role", "SUPERUSER")), 400, "MALFORMED_REQUEST");
        assertThat(invalid.path("errorCode").asText()).isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    @Order(5)
    void mobileBearerFlowIsExemptFromCsrfAndRotatesRefreshTokens() {
        ApiClient admin = loginAdmin();
        Account account = createAccount(admin, "FUNDS_RECIPIENT", "Mobile User", "mobile");

        ApiClient mobile = anon();
        mobile.headers.put("X-Client-Platform", "mobile");
        MockHttpServletResponse login = mobile.login(account.email(), MEMBER_PASSWORD);
        assertThat(login.getStatus()).isEqualTo(200);
        JsonNode body = json(login);
        assertThat(body.path("tokenType").asText()).isEqualTo("Bearer");
        String access1 = body.path("accessToken").asText();
        String refresh1 = body.path("refreshToken").asText();
        assertThat(access1).isNotBlank();
        assertThat(refresh1).isNotBlank();
        assertThat(body.path("csrfToken").isMissingNode() || body.path("csrfToken").isNull()).isTrue();
        assertThat(login.getHeaders("Set-Cookie")).isEmpty();
        assertThat(mobile.cookies).isEmpty();

        // Bearer authenticates without cookies.
        mobile.bearer = access1;
        MockHttpServletResponse me = mobile.get("/api/v1/users/me");
        assertThat(me.getStatus()).isEqualTo(200);
        assertThat(json(me).path("email").asText()).isEqualTo(account.email());

        // Bearer requests are not ambient credentials, so unsafe methods need no CSRF header.
        MockHttpServletResponse updated = mobile.patch("/api/v1/users/me",
                Map.of("fullName", "Mobile User Updated", "phone", "+91 98765 43210"));
        assertThat(updated.getStatus()).isEqualTo(200);
        assertThat(json(updated).path("fullName").asText()).isEqualTo("Mobile User Updated");
        assertThat(json(updated).path("phone").asText()).isEqualTo("+91 98765 43210");

        // A forged / invalid bearer token is rejected.
        ApiClient forged = anon();
        forged.bearer = "not.a.valid.jwt";
        expectError(forged.get("/api/v1/users/me"), 401, "UNAUTHENTICATED");

        // Refresh rotates the opaque token.
        MockHttpServletResponse refreshed = mobile.post("/api/v1/auth/refresh", Map.of("refreshToken", refresh1));
        assertThat(refreshed.getStatus()).isEqualTo(200);
        JsonNode refreshedBody = json(refreshed);
        String access2 = refreshedBody.path("accessToken").asText();
        String refresh2 = refreshedBody.path("refreshToken").asText();
        assertThat(refresh2).isNotBlank().isNotEqualTo(refresh1);
        assertThat(access2).isNotBlank();
        assertThat(refreshedBody.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(refreshed.getHeaders("Set-Cookie")).isEmpty();

        // Re-using the rotated token is treated as theft: request fails and the whole family is revoked.
        expectError(mobile.post("/api/v1/auth/refresh", Map.of("refreshToken", refresh1)), 401, "INVALID_REFRESH_TOKEN");
        expectError(mobile.post("/api/v1/auth/refresh", Map.of("refreshToken", refresh2)), 401, "INVALID_REFRESH_TOKEN");

        // A fresh login works; logout revokes the presented refresh token.
        MockHttpServletResponse login2 = mobile.login(account.email(), MEMBER_PASSWORD);
        assertThat(login2.getStatus()).isEqualTo(200);
        String refresh3 = json(login2).path("refreshToken").asText();
        MockHttpServletResponse logout = mobile.post("/api/v1/auth/logout", Map.of("refreshToken", refresh3));
        assertThat(logout.getStatus()).isEqualTo(204);
        expectError(mobile.post("/api/v1/auth/refresh", Map.of("refreshToken", refresh3)), 401, "INVALID_REFRESH_TOKEN");

        // Missing refresh token is rejected.
        expectError(mobile.post("/api/v1/auth/refresh", Map.of()), 401, "INVALID_REFRESH_TOKEN");
    }

    @Test
    @Order(6)
    void webRefreshRotatesCookiesAndDetectsTokenReuse() {
        ApiClient admin = loginAdmin();
        Account account = createAccount(admin, "FUNDS_PROVIDER", "Web Refresh User", "webrefresh");

        ApiClient web = anon();
        MockHttpServletResponse login = web.login(account.email(), MEMBER_PASSWORD);
        assertThat(login.getStatus()).isEqualTo(200);
        String oldAccess = web.cookies.get("lb_access");
        String oldRefresh = web.cookies.get("lb_refresh");
        String oldCsrf = web.cookies.get("lb_csrf");
        assertThat(oldAccess).isNotBlank();
        assertThat(oldRefresh).isNotBlank();
        assertThat(oldCsrf).isNotBlank();

        // Refresh via the lb_refresh cookie with the double-submit CSRF header.
        MockHttpServletResponse refreshed = web.post("/api/v1/auth/refresh", null);
        assertThat(refreshed.getStatus()).isEqualTo(200);
        JsonNode body = json(refreshed);
        assertThat(body.path("csrfToken").asText()).isNotBlank().isNotEqualTo(oldCsrf);
        assertThat(body.path("accessToken").isMissingNode() || body.path("accessToken").isNull()).isTrue();
        assertThat(body.path("refreshToken").isMissingNode() || body.path("refreshToken").isNull()).isTrue();
        String newAccess = web.cookies.get("lb_access");
        String newRefresh = web.cookies.get("lb_refresh");
        assertThat(newAccess).isNotBlank().isNotEqualTo(oldAccess);
        assertThat(newRefresh).isNotBlank().isNotEqualTo(oldRefresh);
        assertThat(web.cookies.get("lb_csrf")).isEqualTo(body.path("csrfToken").asText());
        assertThat(web.get("/api/v1/users/me").getStatus()).isEqualTo(200);

        // An attacker replaying the old refresh cookie triggers reuse detection.
        ApiClient attacker = anon();
        attacker.cookies.put("lb_refresh", oldRefresh);
        expectError(attacker.post("/api/v1/auth/refresh", null), 401, "INVALID_REFRESH_TOKEN");
        assertThat(attacker.cookies).doesNotContainKey("lb_refresh");

        // The legitimate session's new refresh token has been revoked as part of the token family.
        expectError(web.post("/api/v1/auth/refresh", null), 401, "INVALID_REFRESH_TOKEN");
        assertThat(web.cookies).doesNotContainKeys("lb_access", "lb_refresh", "lb_csrf");

        // Refresh without any refresh cookie is rejected and clears the cookies.
        ApiClient cookieLess = anon();
        expectError(cookieLess.post("/api/v1/auth/refresh", null), 401, "INVALID_REFRESH_TOKEN");

        // Logout revokes the refresh token and clears cookies.
        MockHttpServletResponse login2 = web.login(account.email(), MEMBER_PASSWORD);
        assertThat(login2.getStatus()).isEqualTo(200);
        String refreshBeforeLogout = web.cookies.get("lb_refresh");
        MockHttpServletResponse logout = web.post("/api/v1/auth/logout", null);
        assertThat(logout.getStatus()).isEqualTo(204);
        assertThat(web.cookies).doesNotContainKeys("lb_access", "lb_refresh", "lb_csrf");
        ApiClient replay = anon();
        replay.cookies.put("lb_refresh", refreshBeforeLogout);
        expectError(replay.post("/api/v1/auth/refresh", null), 401, "INVALID_REFRESH_TOKEN");
    }

    @Test
    @Order(7)
    void roleIsolationIsEnforcedAcrossWorkspaces() {
        ApiClient admin = loginAdmin();
        Account provider = createAccount(admin, "FUNDS_PROVIDER", "Isolation Provider", "iso-provider");
        Account recipient = createAccount(admin, "FUNDS_RECIPIENT", "Isolation Recipient", "iso-recipient");

        // Provider cannot enter admin or recipient areas.
        expectError(provider.client().get("/api/v1/admin/users"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/admin/reports/overview"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/admin/settings"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/recipient/dashboard"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/recipient/statements"), 403, "FORBIDDEN");
        expectError(provider.client().get("/api/v1/recipient/payments"), 403, "FORBIDDEN");
        // ...but can use the provider portal.
        assertThat(provider.client().get("/api/v1/provider/dashboard").getStatus()).isEqualTo(200);
        assertThat(provider.client().get("/api/v1/provider/funds").getStatus()).isEqualTo(200);
        assertThat(provider.client().get("/api/v1/provider/statements").getStatus()).isEqualTo(200);
        // Unknown records are reported as 404 to avoid leaking existence.
        expectError(provider.client().get("/api/v1/provider/funds/99999999"), 404, "FUNDS_RECEIVED_NOT_FOUND");

        // Recipient cannot enter admin or provider areas.
        expectError(recipient.client().get("/api/v1/admin/users"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/admin/kyc"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/provider/dashboard"), 403, "FORBIDDEN");
        expectError(recipient.client().get("/api/v1/provider/funds"), 403, "FORBIDDEN");
        assertThat(recipient.client().get("/api/v1/recipient/dashboard").getStatus()).isEqualTo(200);
        assertThat(recipient.client().get("/api/v1/recipient/disbursements").getStatus()).isEqualTo(200);
        assertThat(recipient.client().get("/api/v1/recipient/statements").getStatus()).isEqualTo(200);
        expectError(recipient.client().get("/api/v1/recipient/disbursements/99999999"), 404, "FUNDS_DISBURSED_NOT_FOUND");

        // Admin does not automatically get portal access.
        expectError(admin.get("/api/v1/provider/dashboard"), 403, "FORBIDDEN");
        expectError(admin.get("/api/v1/recipient/dashboard"), 403, "FORBIDDEN");
        expectError(admin.get("/api/v1/provider/funds"), 403, "FORBIDDEN");

        // Admin-only endpoints work for the admin.
        assertThat(admin.get("/api/v1/admin/users?size=5").getStatus()).isEqualTo(200);
        assertThat(admin.get("/api/v1/admin/reports/overview?format=json").getStatus()).isEqualTo(200);
        assertThat(admin.get("/api/v1/admin/settings").getStatus()).isEqualTo(200);
    }

    @Test
    @Order(8)
    void deactivationRevokesAccessImmediatelyAndReactivationRestoresIt() {
        ApiClient admin = loginAdmin();
        Account account = createAccount(admin, "FUNDS_RECIPIENT", "Deactivate Me", "deactivate");
        ApiClient user = account.client();
        assertThat(user.get("/api/v1/users/me").getStatus()).isEqualTo(200);
        assertThat(user.cookies).containsKey("lb_refresh");

        MockHttpServletResponse deactivated = admin.patch("/api/v1/admin/users/" + account.id() + "/deactivate", null);
        assertThat(deactivated.getStatus()).isEqualTo(200);
        assertThat(json(deactivated).path("status").asText()).isEqualTo("INACTIVE");

        // Existing access cookie no longer authenticates.
        expectError(user.get("/api/v1/users/me"), 401, "UNAUTHENTICATED");
        expectError(user.get("/api/v1/recipient/dashboard"), 401, "UNAUTHENTICATED");
        // Refresh token is revoked by deactivation (or the account is reported inactive).
        MockHttpServletResponse refresh = user.post("/api/v1/auth/refresh", null);
        assertThat(refresh.getStatus()).isIn(401, 403);
        // Fresh login is refused with a clear error code.
        expectError(anon().post("/api/v1/auth/login", Map.of("email", account.email(), "password", MEMBER_PASSWORD)),
                403, "ACCOUNT_INACTIVE");

        MockHttpServletResponse reactivated = admin.patch("/api/v1/admin/users/" + account.id() + "/activate", null);
        assertThat(reactivated.getStatus()).isEqualTo(200);
        assertThat(json(reactivated).path("status").asText()).isEqualTo("ACTIVE");

        ApiClient again = anon();
        assertThat(again.login(account.email(), MEMBER_PASSWORD).getStatus()).isEqualTo(200);
        assertThat(again.get("/api/v1/users/me").getStatus()).isEqualTo(200);
    }

    @Test
    @Order(9)
    void forgotPasswordIsNonEnumeratingAndResetRevokesSessions() {
        ApiClient admin = loginAdmin();
        Account account = createAccount(admin, "FUNDS_PROVIDER", "Reset Password User", "reset");
        ApiClient user = account.client();
        String refreshBeforeReset = user.cookies.get("lb_refresh");

        ApiClient anon = anon();
        MockHttpServletResponse unknown = anon.post("/api/v1/auth/forgot-password", Map.of("email", uniqueEmail("ghost")));
        assertThat(unknown.getStatus()).isEqualTo(202);
        String unknownMessage = json(unknown).path("message").asText();
        assertThat(unknownMessage).isNotBlank();
        assertThat(bodyOf(unknown)).doesNotContain("token");
        assertThat(bodyOf(unknown)).doesNotContain("reset-password");

        MockHttpServletResponse known = anon.post("/api/v1/auth/forgot-password", Map.of("email", account.email()));
        assertThat(known.getStatus()).isEqualTo(202);
        assertThat(json(known).path("message").asText()).isEqualTo(unknownMessage);

        // The reset link is only delivered by email (captured from the spied EmailService).
        ArgumentCaptor<String> toCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).send(toCaptor.capture(), subjectCaptor.capture(), bodyCaptor.capture());
        String resetBody = null;
        for (int i = 0; i < bodyCaptor.getAllValues().size(); i++) {
            if (account.email().equals(toCaptor.getAllValues().get(i))
                    && bodyCaptor.getAllValues().get(i).contains("/reset-password?token=")) {
                resetBody = bodyCaptor.getAllValues().get(i);
            }
        }
        assertThat(resetBody).as("reset email body").isNotNull();
        String marker = "/reset-password?token=";
        String rawToken = resetBody.substring(resetBody.indexOf(marker) + marker.length()).split("\\s+")[0].trim();
        assertThat(rawToken).isNotBlank();

        // Weak passwords are rejected and the token stays usable.
        JsonNode weak = expectError(anon.post("/api/v1/auth/reset-password",
                Map.of("token", rawToken, "password", "weak")), 400, "VALIDATION_ERROR");
        assertThat(fieldErrorFields(weak)).contains("password");

        String newPassword = "NewPass@2026!";
        MockHttpServletResponse reset = anon.post("/api/v1/auth/reset-password",
                Map.of("token", rawToken, "password", newPassword));
        assertThat(reset.getStatus()).isEqualTo(200);

        // Reset tokens are single use.
        expectError(anon.post("/api/v1/auth/reset-password",
                Map.of("token", rawToken, "password", "Another@Pass2026")), 400, "INVALID_RESET_TOKEN");
        expectError(anon.post("/api/v1/auth/reset-password",
                Map.of("token", "definitely-not-a-real-token", "password", newPassword)), 400, "INVALID_RESET_TOKEN");

        // Old password no longer works, new password does.
        expectError(anon().post("/api/v1/auth/login", Map.of("email", account.email(), "password", MEMBER_PASSWORD)),
                401, "INVALID_CREDENTIALS");
        ApiClient relogin = anon();
        assertThat(relogin.login(account.email(), newPassword).getStatus()).isEqualTo(200);
        assertThat(relogin.get("/api/v1/users/me").getStatus()).isEqualTo(200);

        // All refresh tokens issued before the reset are revoked.
        ApiClient stale = anon();
        stale.cookies.put("lb_refresh", refreshBeforeReset);
        expectError(stale.post("/api/v1/auth/refresh", null), 401, "INVALID_REFRESH_TOKEN");
    }

    private static String header(List<String> headers, String prefix) {
        return headers.stream().filter(h -> h.startsWith(prefix)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing Set-Cookie header starting with " + prefix + ": " + headers));
    }
}
