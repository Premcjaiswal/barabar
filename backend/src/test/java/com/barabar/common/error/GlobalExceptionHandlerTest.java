package com.barabar.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.common.web.RequestIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestIdFilter())
                .build();
    }

    @Test
    void apiExceptionBecomesProblemWithCodeAndRequestId() throws Exception {
        mvc.perform(get("/probe/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"))
                .andExpect(jsonPath("$.title").value("Balance is not settled"))
                .andExpect(jsonPath("$.detail").value("Settle up before leaving."))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").doesNotExist())
                .andExpect(header().exists(RequestIdFilter.HEADER));
    }

    @Test
    void apiExceptionCarriesFieldErrors() throws Exception {
        mvc.perform(get("/probe/split"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SPLIT_INVALID"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("participants"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("must add up to the amount"));
    }

    @Test
    void invalidBodyListsEveryFieldError() throws Exception {
        mvc.perform(post("/probe/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"amountMinor\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='name')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='amountMinor')]").exists());
    }

    @Test
    void malformedJsonIsAValidationFailure() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void wrongPathVariableTypeIsAValidationFailure() throws Exception {
        mvc.perform(get("/probe/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("id"));
    }

    @Test
    void optimisticLockFailureIsAStaleVersionConflict() throws Exception {
        mvc.perform(get("/probe/stale"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT_STALE_VERSION"));
    }

    @Test
    void unsupportedMethodIs405() throws Exception {
        mvc.perform(delete("/probe/conflict"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unsupportedContentTypeIs415() throws Exception {
        mvc.perform(post("/probe/body").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void unexpectedExceptionIs500WithoutInternals() throws Exception {
        mvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Something went wrong on our side. Please try again."))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("secret database detail"))));
    }

    record ProbeBody(@NotBlank String name, @Min(1) long amountMinor) {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/conflict")
        String conflict() {
            throw new ApiException(ErrorCode.BALANCE_NOT_ZERO, "Settle up before leaving.");
        }

        @GetMapping("/probe/split")
        String split() {
            throw new ApiException(
                    ErrorCode.SPLIT_INVALID,
                    "The split does not add up.",
                    List.of(new FieldErrorDetail("participants", "must add up to the amount")));
        }

        @PostMapping("/probe/body")
        String body(@Valid @RequestBody ProbeBody body) {
            return body.name();
        }

        @GetMapping("/probe/items/{id}")
        String item(@PathVariable long id) {
            return String.valueOf(id);
        }

        @GetMapping("/probe/stale")
        String stale() {
            throw new OptimisticLockingFailureException("row was updated");
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("secret database detail");
        }
    }
}
