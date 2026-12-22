package com.lendbridge.common;

/**
 * Human friendly references derived from database identifiers. References are display-only:
 * APIs always use numeric ids for relationships.
 */
public final class References {

    private References() {
    }

    public static String fundsReceived(Long id) {
        return id == null ? null : "FR-" + String.format("%06d", id);
    }

    public static String fundsDisbursed(Long id) {
        return id == null ? null : "FD-" + String.format("%06d", id);
    }

    public static String providerPayment(Long id) {
        return id == null ? null : "PP-" + String.format("%06d", id);
    }

    public static String recipientPayment(Long id) {
        return id == null ? null : "RP-" + String.format("%06d", id);
    }
}
