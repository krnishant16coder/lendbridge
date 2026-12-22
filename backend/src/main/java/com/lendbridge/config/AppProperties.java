package com.lendbridge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Type-safe application configuration bound from the "lendbridge.*" namespace.
 * Every secret / environment specific value is supplied through environment variables.
 */
@ConfigurationProperties(prefix = "lendbridge")
public class AppProperties {

    private final Security security = new Security();
    private final Cors cors = new Cors();
    private final Bootstrap bootstrap = new Bootstrap();
    private final Storage storage = new Storage();
    private final Mail mail = new Mail();
    private final Scheduling scheduling = new Scheduling();

    private String appBaseUrl = "http://localhost:5173";
    private int invitationExpiryHours = 72;
    private int passwordResetExpiryMinutes = 30;

    public Security getSecurity() { return security; }
    public Cors getCors() { return cors; }
    public Bootstrap getBootstrap() { return bootstrap; }
    public Storage getStorage() { return storage; }
    public Mail getMail() { return mail; }
    public Scheduling getScheduling() { return scheduling; }
    public String getAppBaseUrl() { return appBaseUrl; }
    public void setAppBaseUrl(String appBaseUrl) { this.appBaseUrl = appBaseUrl; }
    public int getInvitationExpiryHours() { return invitationExpiryHours; }
    public void setInvitationExpiryHours(int invitationExpiryHours) { this.invitationExpiryHours = invitationExpiryHours; }
    public int getPasswordResetExpiryMinutes() { return passwordResetExpiryMinutes; }
    public void setPasswordResetExpiryMinutes(int passwordResetExpiryMinutes) { this.passwordResetExpiryMinutes = passwordResetExpiryMinutes; }

    public static class Security {
        private String jwtSecret = "";
        private String jwtIssuer = "lendbridge";
        private int accessTokenMinutes = 15;
        private int refreshTokenDays = 7;
        private boolean cookieSecure = true;
        private int authRateLimitPerMinute = 20;
        private boolean trustProxyHeaders = false;

        public String getJwtSecret() { return jwtSecret; }
        public void setJwtSecret(String jwtSecret) { this.jwtSecret = jwtSecret; }
        public String getJwtIssuer() { return jwtIssuer; }
        public void setJwtIssuer(String jwtIssuer) { this.jwtIssuer = jwtIssuer; }
        public int getAccessTokenMinutes() { return accessTokenMinutes; }
        public void setAccessTokenMinutes(int accessTokenMinutes) { this.accessTokenMinutes = accessTokenMinutes; }
        public int getRefreshTokenDays() { return refreshTokenDays; }
        public void setRefreshTokenDays(int refreshTokenDays) { this.refreshTokenDays = refreshTokenDays; }
        public boolean isCookieSecure() { return cookieSecure; }
        public void setCookieSecure(boolean cookieSecure) { this.cookieSecure = cookieSecure; }
        public int getAuthRateLimitPerMinute() { return authRateLimitPerMinute; }
        public void setAuthRateLimitPerMinute(int authRateLimitPerMinute) { this.authRateLimitPerMinute = authRateLimitPerMinute; }
        public boolean isTrustProxyHeaders() { return trustProxyHeaders; }
        public void setTrustProxyHeaders(boolean trustProxyHeaders) { this.trustProxyHeaders = trustProxyHeaders; }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));

        public List<String> getAllowedOrigins() { return allowedOrigins; }
        public void setAllowedOrigins(List<String> allowedOrigins) { this.allowedOrigins = allowedOrigins; }
    }

    public static class Bootstrap {
        private String adminEmail = "";
        private String adminPassword = "";
        private String adminName = "LendBridge Administrator";

        public String getAdminEmail() { return adminEmail; }
        public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }
        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
        public String getAdminName() { return adminName; }
        public void setAdminName(String adminName) { this.adminName = adminName; }
    }

    public static class Storage {
        private String localPath = "./storage";

        public String getLocalPath() { return localPath; }
        public void setLocalPath(String localPath) { this.localPath = localPath; }
    }

    public static class Mail {
        private boolean enabled = false;
        private String fromAddress = "no-reply@lendbridge.local";
        private String fromName = "LendBridge";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getFromAddress() { return fromAddress; }
        public void setFromAddress(String fromAddress) { this.fromAddress = fromAddress; }
        public String getFromName() { return fromName; }
        public void setFromName(String fromName) { this.fromName = fromName; }
    }

    public static class Scheduling {
        private boolean enabled = true;
        private String dueReminderCron = "0 0 8 * * *";
        private String statusRefreshCron = "0 5 0 * * *";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getDueReminderCron() { return dueReminderCron; }
        public void setDueReminderCron(String dueReminderCron) { this.dueReminderCron = dueReminderCron; }
        public String getStatusRefreshCron() { return statusRefreshCron; }
        public void setStatusRefreshCron(String statusRefreshCron) { this.statusRefreshCron = statusRefreshCron; }
    }
}
