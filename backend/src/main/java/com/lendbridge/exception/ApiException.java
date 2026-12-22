package com.lendbridge.exception;

import com.lendbridge.common.ApiError;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Set;

/**
 * Application level exception carrying an HTTP status and a stable machine readable error code.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final List<ApiError.FieldErrorItem> fieldErrors;

    public ApiException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, null);
    }

    public ApiException(HttpStatus status, String errorCode, String message, List<ApiError.FieldErrorItem> fieldErrors) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.fieldErrors = fieldErrors == null || fieldErrors.isEmpty() ? null : List.copyOf(fieldErrors);
    }

    public HttpStatus getStatus() { return status; }
    public String getErrorCode() { return errorCode; }
    public List<ApiError.FieldErrorItem> getFieldErrors() { return fieldErrors; }

    public static ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException validation(String message, List<ApiError.FieldErrorItem> fieldErrors) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message, fieldErrors);
    }

    public static ApiException field(String field, String message) {
        return validation("Validation failed", List.of(new ApiError.FieldErrorItem(field, message)));
    }

    public static ApiException unauthorized(String code, String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, code, message);
    }

    public static ApiException forbidden(String code, String message) {
        return new ApiException(HttpStatus.FORBIDDEN, code, message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    public static ApiException unprocessable(String code, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }

    /** Converts page/size/sort request parameters into a safe Pageable using an allow-list of sortable fields. */
    public static Pageable pageable(int page, int size, String sort, Set<String> allowedSortFields, String defaultSort) {
        if (page < 0) {
            throw field("page", "must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw field("size", "must be between 1 and 100");
        }
        String spec = (sort == null || sort.isBlank()) ? defaultSort : sort;
        String[] parts = spec.split(",");
        String property = parts[0].trim();
        if (!allowedSortFields.contains(property)) {
            throw field("sort", "unsupported sort field '" + property + "'");
        }
        Sort.Direction direction = Sort.Direction.DESC;
        if (parts.length > 1) {
            String dir = parts[1].trim().toUpperCase();
            if (dir.equals("ASC")) {
                direction = Sort.Direction.ASC;
            } else if (!dir.equals("DESC")) {
                throw field("sort", "sort direction must be asc or desc");
            }
        }
        return PageRequest.of(page, size, Sort.by(direction, property));
    }
}
