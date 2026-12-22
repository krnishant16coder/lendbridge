package com.lendbridge.common;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Consistent error envelope for every non-2xx API response.
 */
public record ApiError(
        LocalDateTime timestamp,
        int status,
        String errorCode,
        String message,
        List<FieldErrorItem> fieldErrors,
        String requestId,
        String path
) {

    public record FieldErrorItem(String field, String message) {
    }

    public static ApiError of(int status, String errorCode, String message, List<FieldErrorItem> fieldErrors,
                              String requestId, String path) {
        return new ApiError(Times.now(), status, errorCode, message, fieldErrors, requestId, path);
    }
}
