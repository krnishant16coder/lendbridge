package com.lendbridge.support;

/** A registered and logged-in test account. */
public record Account(long id, String email, String name, ApiClient client) {
}
