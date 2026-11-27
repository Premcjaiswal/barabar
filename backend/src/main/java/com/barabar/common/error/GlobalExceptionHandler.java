package com.barabar.common.error;

import com.barabar.common.web.RequestIdFilter;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * The single place where exceptions become HTTP responses. Every error leaves the API as
 * {@code application/problem+json} in the shape documented in docs/API_SPECIFICATION.md section 1.5.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemResponse> handleApi(ApiException ex) {
        ResponseEntity<ProblemResponse> response = respond(ex.code(), ex.getMessage(), ex.fieldErrors());
        if (ex.retryAfterSeconds() > 0) {
            return ResponseEntity.status(response.getStatusCode())
                    .headers(response.getHeaders())
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.retryAfterSeconds()))
                    .body(response.getBody());
        }
        return response;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemResponse> handleBodyValidation(MethodArgumentNotValidException ex) {
        List<FieldErrorDetail> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldErrorDetail(e.getField(), e.getDefaultMessage()))
                .toList();
        return respond(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.", errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemResponse> handleConstraint(ConstraintViolationException ex) {
        List<FieldErrorDetail> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldErrorDetail(lastNode(v.getPropertyPath().toString()), v.getMessage()))
                .toList();
        return respond(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.", errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        return respond(ErrorCode.VALIDATION_FAILED, "The request body is missing or is not valid JSON.", List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        List<FieldErrorDetail> errors = List.of(new FieldErrorDetail(ex.getName(), "has an invalid value"));
        return respond(ErrorCode.VALIDATION_FAILED, "One or more parameters are invalid.", errors);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemResponse> handleStale(OptimisticLockingFailureException ex) {
        return respond(
                ErrorCode.CONFLICT_STALE_VERSION,
                "This was changed by someone else. Reload and try again.",
                List.of());
    }

    /** Everything else, including Spring MVC's own exceptions (404, 405, 415, missing parameters). */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemResponse> handleOther(Exception ex) {
        if (ex instanceof ErrorResponse springError) {
            ErrorCode code = codeFor(HttpStatus.resolve(springError.getStatusCode().value()));
            if (code != ErrorCode.INTERNAL_ERROR) {
                return respond(code, detailFor(code), List.of());
            }
        }
        log.error("Unhandled exception", ex);
        return respond(
                ErrorCode.INTERNAL_ERROR, "Something went wrong on our side. Please try again.", List.of());
    }

    private static ErrorCode codeFor(HttpStatus status) {
        if (status == null) {
            return ErrorCode.INTERNAL_ERROR;
        }
        return switch (status) {
            case BAD_REQUEST -> ErrorCode.VALIDATION_FAILED;
            case NOT_FOUND -> ErrorCode.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> ErrorCode.METHOD_NOT_ALLOWED;
            case UNSUPPORTED_MEDIA_TYPE, NOT_ACCEPTABLE -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> ErrorCode.INTERNAL_ERROR;
        };
    }

    private static String detailFor(ErrorCode code) {
        return switch (code) {
            case VALIDATION_FAILED -> "The request is invalid.";
            case NOT_FOUND -> "The requested resource was not found.";
            case METHOD_NOT_ALLOWED -> "This method is not supported here.";
            case UNSUPPORTED_MEDIA_TYPE -> "Send and accept application/json.";
            default -> code.title();
        };
    }

    private static String lastNode(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? path : path.substring(dot + 1);
    }

    private static ResponseEntity<ProblemResponse> respond(
            ErrorCode code, String detail, List<FieldErrorDetail> errors) {
        ProblemResponse body = ProblemResponse.of(code, detail, errors, MDC.get(RequestIdFilter.MDC_KEY));
        return ResponseEntity.status(code.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }
}
