package com.barabar.common.error;

import org.springframework.http.HttpStatus;

/** Stable machine-readable error codes. The list mirrors docs/API_SPECIFICATION.md section 1.5. */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    SPLIT_INVALID(HttpStatus.BAD_REQUEST, "Split is invalid"),
    IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "Idempotency key required"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials"),
    REFRESH_INVALID(HttpStatus.UNAUTHORIZED, "Session expired"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Not allowed"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    GOOGLE_SIGN_IN_DISABLED(HttpStatus.NOT_FOUND, "Google sign-in is not enabled"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    EMAIL_TAKEN(HttpStatus.CONFLICT, "Email already registered"),
    CONFLICT_STALE_VERSION(HttpStatus.CONFLICT, "Changed by someone else"),
    BALANCE_NOT_ZERO(HttpStatus.CONFLICT, "Balance is not settled"),
    LAST_ADMIN(HttpStatus.CONFLICT, "A circle needs an admin"),
    ALREADY_MEMBER(HttpStatus.CONFLICT, "Already a member"),
    MEMBER_LIMIT_REACHED(HttpStatus.CONFLICT, "Member limit reached"),
    INVITATION_UNUSABLE(HttpStatus.GONE, "Invitation can no longer be used"),
    TOKEN_UNUSABLE(HttpStatus.GONE, "Link can no longer be used"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }
}
