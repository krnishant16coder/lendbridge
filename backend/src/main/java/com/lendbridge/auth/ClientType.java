package com.lendbridge.auth;

public enum ClientType {
    WEB,
    MOBILE;

    public static ClientType fromHeader(String platformHeader) {
        if (platformHeader != null && platformHeader.trim().equalsIgnoreCase("mobile")) {
            return MOBILE;
        }
        return WEB;
    }
}
