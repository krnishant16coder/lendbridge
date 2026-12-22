package com.lendbridge.auth;

import com.lendbridge.role.RoleName;

import java.security.Principal;

/**
 * Lightweight authenticated principal placed in the SecurityContext.
 */
public record AuthUser(Long id, String email, String fullName, RoleName role) implements Principal {

    @Override
    public String getName() {
        return email;
    }
}
