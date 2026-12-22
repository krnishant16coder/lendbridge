package com.lendbridge.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/**
 * Double-submit cookie CSRF protection for cookie-authenticated state changing requests.
 * Requests authenticated with an Authorization: Bearer header are not ambient credentials
 * and are therefore not subject to CSRF checks.
 */
public class CsrfFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final CookieService cookieService;
    private final ApiErrorWriter errorWriter;

    public CsrfFilter(CookieService cookieService, ApiErrorWriter errorWriter) {
        this.cookieService = cookieService;
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        boolean cookieAuthenticated = JwtAuthenticationFilter.SOURCE_COOKIE.equals(
                request.getAttribute(JwtAuthenticationFilter.AUTH_SOURCE_ATTRIBUTE));
        if (!SAFE_METHODS.contains(request.getMethod()) && cookieAuthenticated) {
            String cookieToken = cookieService.readCookie(request, CookieService.CSRF_COOKIE);
            String headerToken = request.getHeader(CookieService.CSRF_HEADER);
            if (cookieToken == null || headerToken == null || !MessageDigest.isEqual(
                    cookieToken.getBytes(StandardCharsets.UTF_8), headerToken.getBytes(StandardCharsets.UTF_8))) {
                errorWriter.write(request, response, org.springframework.http.HttpStatus.FORBIDDEN,
                        "CSRF_TOKEN_INVALID", "CSRF validation failed. Refresh the page and try again.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
