package com.lendbridge.security;

import com.lendbridge.auth.AuthUser;
import com.lendbridge.exception.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static AuthUser currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof AuthUser user)) {
            throw ApiException.unauthorized("UNAUTHENTICATED", "Authentication is required.");
        }
        return user;
    }
}
