package com.lendbridge.common;

import com.lendbridge.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class ClientInfoResolver {

    private final AppProperties properties;

    public ClientInfoResolver(AppProperties properties) {
        this.properties = properties;
    }

    public String clientIp(HttpServletRequest request) {
        if (properties.getSecurity().isTrustProxyHeaders()) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return trim(forwarded.split(",")[0].trim(), 64);
            }
        }
        return trim(request.getRemoteAddr(), 64);
    }

    public String userAgent(HttpServletRequest request) {
        return trim(request.getHeader("User-Agent"), 255);
    }

    public static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
