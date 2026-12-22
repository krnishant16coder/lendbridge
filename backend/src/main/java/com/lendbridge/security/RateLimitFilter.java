package com.lendbridge.security;

import com.lendbridge.common.ClientInfoResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Rate limits unauthenticated / credential-handling endpoints to slow down brute force attempts.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> LIMITED_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password",
            "/api/v1/auth/accept-invitation",
            "/api/v1/auth/invitation"
    );

    private final AuthRateLimiter rateLimiter;
    private final ClientInfoResolver clientInfoResolver;
    private final ApiErrorWriter errorWriter;

    public RateLimitFilter(AuthRateLimiter rateLimiter, ClientInfoResolver clientInfoResolver, ApiErrorWriter errorWriter) {
        this.rateLimiter = rateLimiter;
        this.clientInfoResolver = clientInfoResolver;
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (LIMITED_PATHS.contains(path)) {
            String key = clientInfoResolver.clientIp(request) + "|" + path;
            if (!rateLimiter.tryAcquire(key)) {
                response.setHeader(HttpHeaders.RETRY_AFTER, "60");
                errorWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
                        "RATE_LIMIT_EXCEEDED", "Too many requests. Please wait a moment and try again.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
