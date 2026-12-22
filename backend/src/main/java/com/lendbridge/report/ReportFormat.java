package com.lendbridge.report;

import com.lendbridge.exception.ApiException;

import java.util.Locale;

public enum ReportFormat {
    JSON,
    CSV,
    PDF;

    public static ReportFormat from(String value) {
        if (value == null || value.isBlank()) {
            return JSON;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (ReportFormat format : values()) {
            if (format.name().equals(normalized)) {
                return format;
            }
        }
        throw ApiException.field("format", "format must be one of: json, csv, pdf");
    }
}
