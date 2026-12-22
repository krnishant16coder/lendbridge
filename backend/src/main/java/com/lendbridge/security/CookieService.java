package com.lendbridge.security;

import com.lendbridge.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Web client token strategy:
 *  - lb_access  : HttpOnly, SameSite=Lax, Path=/                     (JWT access token)
 *  - lb_refresh : HttpOnly, SameSite=Strict, Path=/api/v1/auth       (opaque rotating refresh token)
 *  - lb_csrf    : readable, SameSite=Lax, Path=/                     (double-submit CSRF token)
 *
 * Mobile clients do not use cookies: they receive tokens in the JSON response body and send
 * "Authorization: Bearer <accessToken>" with X-Client-Platform: mobile.
 */
@Component
public class CookieService {

    public static final String ACCESS_COOKIE = "lb_access";
    public static final String REFRESH_COOKIE = "lb_refresh";
    public static final String CSRF_COOKIE = "lb_csrf";
    public static final String CSRF_HEADER = "X-CSRF-Token";
    public static final String CLIENT_PLATFORM_HEADER = "X-Client-Platform";
    public static final String REFRESH_COOKIE_PATH = "/api/v1/auth";

    private final boolean secure;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public CookieService(AppProperties properties) {
        this.secure = properties.getSecurity().isCookieSecure();
        this.accessTtl = Duration.ofMinutes(properties.getSecurity().getAccessTokenMinutes());
        this.refreshTtl = Duration.ofDays(properties.getSecurity().getRefreshTokenDays());
    }

    public void writeAuthCookies(HttpServletResponse response, String accessToken, String refreshToken, String csrfToken) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(ACCESS_COOKIE, accessToken, "/", accessTtl, true, "Lax").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, build(REFRESH_COOKIE, refreshToken, REFRESH_COOKIE_PATH, refreshTtl, true, "Strict").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, build(CSRF_COOKIE, csrfToken, "/", refreshTtl, false, "Lax").toString());
    }

    public void clearAuthCookies(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(ACCESS_COOKIE, "", "/", Duration.ZERO, true, "Lax").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, build(REFRESH_COOKIE, "", REFRESH_COOKIE_PATH, Duration.ZERO, true, "Strict").toString());
        response.addHeader(HttpHeaders.SET_COOKIE, build(CSRF_COOKIE, "", "/", Duration.ZERO, false, "Lax").toString());
    }

    public String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private ResponseCookie build(String name, String value, String path, Duration maxAge, boolean httpOnly, String sameSite) {
        return ResponseCookie.from(name, value)
                .httpOnly(httpOnly)
                .secure(secure)
                .sameSite(sameSite)
                .path(path)
                .maxAge(maxAge)
                .build();
    }
}
