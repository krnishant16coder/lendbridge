package com.lendbridge.common;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

public final class RequestContext {

    public static final String MDC_KEY = "requestId";
    public static final String HEADER = "X-Request-Id";
    private static final Pattern SAFE_IDS = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private RequestContext() {
    }

    public static String currentRequestId() {
        return MDC.get(MDC_KEY);
    }

    public static String sanitizeOrGenerate(String incoming) {
        if (incoming != null && SAFE_IDS.matcher(incoming).matches()) {
            return incoming;
        }
        return UUID.randomUUID().toString();
    }
}
