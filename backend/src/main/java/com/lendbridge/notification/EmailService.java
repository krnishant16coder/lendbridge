package com.lendbridge.notification;

public interface EmailService {

    /**
     * Sends a plain text email. When SMTP delivery is disabled the message is logged instead.
     * Delivery failures are logged and never propagate to the caller.
     */
    void send(String to, String subject, String body);
}
