package com.barabar.common.error;

import java.util.List;

/** Thrown by services for any expected failure. Mapped to a problem response by {@link GlobalExceptionHandler}. */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final transient List<FieldErrorDetail> fieldErrors;
    private final long retryAfterSeconds;

    public ApiException(ErrorCode code, String detail) {
        this(code, detail, List.of(), 0);
    }

    public ApiException(ErrorCode code, String detail, List<FieldErrorDetail> fieldErrors) {
        this(code, detail, fieldErrors, 0);
    }

    private ApiException(ErrorCode code, String detail, List<FieldErrorDetail> fieldErrors, long retryAfterSeconds) {
        super(detail);
        this.code = code;
        this.fieldErrors = List.copyOf(fieldErrors);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public ErrorCode code() {
        return code;
    }

    public List<FieldErrorDetail> fieldErrors() {
        return fieldErrors;
    }

    /** Seconds the client should wait before trying again; 0 when not applicable. */
    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "The requested resource was not found.");
    }

    public static ApiException forbidden() {
        return new ApiException(ErrorCode.FORBIDDEN, "You are not allowed to do this.");
    }

    /** A validation failure on one named field, in the same shape as bean-validation errors. */
    public static ApiException invalidField(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED,
                "One or more fields are invalid.",
                List.of(new FieldErrorDetail(field, message)));
    }

    public static ApiException rateLimited(long retryAfterSeconds) {
        return new ApiException(
                ErrorCode.RATE_LIMITED, "Too many attempts. Please wait and try again.", List.of(), retryAfterSeconds);
    }
}
