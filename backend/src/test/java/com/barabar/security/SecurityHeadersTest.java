package com.barabar.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.barabar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/** The headers the API puts on its own responses, whoever is in front of it. */
class SecurityHeadersTest extends IntegrationTest {

    private MockHttpServletResponse response(String path, boolean https) throws Exception {
        return mvc.perform(get(path).secure(https)).andReturn().getResponse();
    }

    @Test
    void everyApiResponseCarriesThemWhetherItSucceedsOrIsRefused() throws Exception {
        for (String path : new String[] {"/api/v1/config", "/api/v1/me", "/actuator/health", "/api/v1/no-such-thing"}) {
            MockHttpServletResponse response = response(path, false);
            assertThat(response.getHeader("Content-Security-Policy"))
                    .as(path)
                    .isEqualTo("default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
            assertThat(response.getHeader("X-Content-Type-Options")).as(path).isEqualTo("nosniff");
            assertThat(response.getHeader("X-Frame-Options")).as(path).isEqualTo("DENY");
            assertThat(response.getHeader("Referrer-Policy")).as(path).isEqualTo("no-referrer");
            assertThat(response.getHeader("Permissions-Policy")).as(path).contains("camera=()", "geolocation=()");
            assertThat(response.getHeader("Cross-Origin-Resource-Policy")).as(path).isEqualTo("same-origin");
            assertThat(response.getHeader("Cache-Control")).as(path).contains("no-store");
        }
    }

    @Test
    void overHttpsBrowsersAreToldToStayOnHttps() throws Exception {
        assertThat(response("/api/v1/config", true).getHeader("Strict-Transport-Security")).contains("max-age=31536000");
        // Over plain HTTP the header means nothing and is not sent; in production Nginx adds it.
        assertThat(response("/api/v1/config", false).getHeader("Strict-Transport-Security")).isNull();
    }

    @Test
    void theDevelopmentDocumentationPageIsNotGivenThePolicyThatWouldBlankIt() throws Exception {
        MockHttpServletResponse docs = response("/v3/api-docs", false);
        assertThat(docs.getStatus()).isEqualTo(200);
        assertThat(docs.getHeader("Content-Security-Policy")).isNull();
        assertThat(docs.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }
}
