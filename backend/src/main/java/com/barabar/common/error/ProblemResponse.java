package com.barabar.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** RFC 7807 body with our stable {@code code}, optional field errors and the request id. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProblemResponse(
        String type,
        String title,
        int status,
        String code,
        String detail,
        List<FieldErrorDetail> fieldErrors,
        String requestId) {

    public static ProblemResponse of(
            ErrorCode code, String detail, List<FieldErrorDetail> fieldErrors, String requestId) {
        return new ProblemResponse(
                "about:blank",
                code.title(),
                code.status().value(),
                code.name(),
                detail,
                fieldErrors == null || fieldErrors.isEmpty() ? null : fieldErrors,
                requestId);
    }
}
