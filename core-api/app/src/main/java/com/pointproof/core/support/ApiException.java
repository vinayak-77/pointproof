package com.pointproof.core.support;

import java.util.List;
import org.springframework.http.HttpStatus;

/** An error the API returns as {@code {"error": ..., "details": [...]}} with the given status. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final List<String> details;
    private final Object body;

    public ApiException(HttpStatus status, String message, List<String> details) {
        this(status, message, details, null);
    }

    public ApiException(HttpStatus status, String message, List<String> details, Object body) {
        super(message);
        this.status = status;
        this.details = details == null ? List.of() : List.copyOf(details);
        this.body = body;
    }

    public static ApiException badRequest(String message, List<String> details) {
        return new ApiException(HttpStatus.BAD_REQUEST, message, details);
    }

    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message, List.of());
    }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, what + " not found", List.of());
    }

    public HttpStatus status() {
        return status;
    }

    public List<String> details() {
        return details;
    }

    /** Extra structured body fields, for example golden example failures. */
    public Object body() {
        return body;
    }
}
