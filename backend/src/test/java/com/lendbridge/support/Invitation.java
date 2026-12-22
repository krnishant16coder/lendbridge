package com.lendbridge.support;

/** A created invitation with its raw token (extracted from the returned invite URL). */
public record Invitation(long id, String email, String token, String inviteUrl) {
}
