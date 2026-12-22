package com.lendbridge.role;

/**
 * The three roles supported by LendBridge. A user holds exactly one role.
 */
public enum RoleName {
    ADMIN,
    FUNDS_PROVIDER,
    FUNDS_RECIPIENT;

    public String authority() {
        return "ROLE_" + name();
    }
}
