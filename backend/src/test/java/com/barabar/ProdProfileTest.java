package com.barabar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.auth.AuthController;
import com.barabar.dev.DevSeed;
import com.barabar.support.RequiresDatabase;
import com.barabar.support.TestDatabase;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The application as it runs in production: the "prod" profile, with every setting supplied
 * the way the environment supplies it. What must be absent there is checked to be absent.
 */
@SpringBootTest
@ActiveProfiles("prod")
@AutoConfigureMockMvc
@RequiresDatabase
class ProdProfileTest {

    private static final String[] REQUIRED = {
        "DB_URL", "DB_USER", "DB_PASSWORD", "JWT_SECRET", "APP_ORIGIN", "SMTP_HOST", "SMTP_PORT", "SMTP_USER",
        "SMTP_PASSWORD", "MAIL_FROM", "TRUSTED_PROXIES",
    };

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void environment(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
        registry.add("DB_URL", () -> "unused: the test database above takes its place");
        registry.add("DB_USER", () -> "unused");
        registry.add("DB_PASSWORD", () -> "unused");
        registry.add("JWT_SECRET", () -> "a-production-style-secret-of-more-than-32-bytes-0123456789");
        registry.add("APP_ORIGIN", () -> "https://barabar.example.com");
        // Nothing listens here; sending is tried on another thread and the failure is logged.
        registry.add("SMTP_HOST", () -> "127.0.0.1");
        registry.add("SMTP_PORT", () -> "9");
        registry.add("SMTP_USER", () -> "mailer");
        registry.add("SMTP_PASSWORD", () -> "mailer-password");
        registry.add("MAIL_FROM", () -> "Barabar <no-reply@barabar.example.com>");
        registry.add("TRUSTED_PROXIES", () -> "172.28.0.10");
        registry.add("barabar.auth.bcrypt-strength", () -> "4");
    }

    @Test
    void theSampleDataSeedDoesNotExist() {
        assertThat(context.getBeansOfType(DevSeed.class)).isEmpty();
        assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM users WHERE email LIKE '%@barabar.localhost'", Integer.class))
                .isZero();
    }

    @Test
    void theApiDocumentationIsNotServedToAnyone() throws Exception {
        MvcResult signUp = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Prod Check\",\"email\":\"prod-check@example.com\","
                                + "\"password\":\"correct horse battery\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        try {
            String bearer = "Bearer " + JsonPath.<String>read(signUp.getResponse().getContentAsString(), "$.accessToken");
            for (String path : new String[] {"/v3/api-docs", "/swagger-ui/index.html", "/swagger-ui.html"}) {
                mvc.perform(get(path)).andExpect(status().isUnauthorized());
                mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isNotFound());
            }
            for (String path : new String[] {"/actuator/env", "/actuator/beans", "/actuator/metrics", "/actuator"}) {
                mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isNotFound());
            }

            // The session cookie can only travel over HTTPS.
            Cookie cookie = signUp.getResponse().getCookie(AuthController.REFRESH_COOKIE);
            assertThat(cookie).isNotNull();
            assertThat(cookie.getSecure()).isTrue();
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
        } finally {
            jdbc.update("DELETE FROM auth_tokens");
            jdbc.update("DELETE FROM refresh_tokens");
            jdbc.update("DELETE FROM users WHERE email = 'prod-check@example.com'");
        }
    }

    @Test
    void healthSaysOnlyUpOrDown() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void onlyTheConfiguredOriginMayCallFromABrowser() throws Exception {
        mvc.perform(get("/api/v1/config").header("Origin", "https://evil.example")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/config").header("Origin", "http://localhost:5173")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/config").header("Origin", "https://barabar.example.com")).andExpect(status().isOk());
    }

    /** A complete, valid production environment, pointing at the test database. */
    private static Map<String, String> validEnvironment() {
        Map<String, String> env = new LinkedHashMap<>(TestDatabase.connection());
        env.put("JWT_SECRET", "a-production-style-secret-of-more-than-32-bytes-0123456789");
        env.put("APP_ORIGIN", "https://barabar.example.com");
        env.put("SMTP_HOST", "127.0.0.1");
        env.put("SMTP_PORT", "9");
        env.put("SMTP_USER", "mailer");
        env.put("SMTP_PASSWORD", "mailer-password");
        env.put("MAIL_FROM", "Barabar <no-reply@barabar.example.com>");
        env.put("TRUSTED_PROXIES", "172.28.0.10");
        return env;
    }

    private static SpringApplicationBuilder application(String... profiles) {
        return BarabarApplication.application()
                .profiles(profiles)
                .properties("server.port=0", "spring.main.banner-mode=off", "logging.level.root=OFF");
    }

    @Test
    void itRefusesToStartWhenAnyRequiredSettingIsMissing() {
        // With everything set it does start, so each refusal below is about the one missing name.
        SpringApplicationBuilder complete = application("prod");
        validEnvironment().forEach((name, value) -> complete.properties(name + "=" + value));
        complete.run().close();

        assertThat(validEnvironment().keySet()).containsExactlyInAnyOrder(REQUIRED);
        for (String missing : REQUIRED) {
            if (System.getenv(missing) != null) {
                // This machine really has it set, and a test cannot take an environment variable away.
                continue;
            }
            SpringApplicationBuilder builder = application("prod");
            validEnvironment().forEach((name, value) -> {
                if (!name.equals(missing)) {
                    builder.properties(name + "=" + value);
                }
            });
            try {
                builder.run().close();
            } catch (Exception refused) {
                assertThat(refused).hasStackTraceContaining("these settings are missing: " + missing);
                continue;
            }
            org.junit.jupiter.api.Assertions.fail("The application started without " + missing);
        }
    }

    @Test
    void itRefusesAnOriginThatIsNotHttps() {
        SpringApplicationBuilder builder = application("prod");
        validEnvironment().forEach((name, value) -> builder.properties(name + "=" + value));
        assertThatThrownBy(() -> builder.run("--APP_ORIGIN=http://barabar.example.com").close())
                .hasStackTraceContaining("APP_ORIGIN must be an https:// address");
    }

    @Test
    void itRefusesToStartWithNoProfileAtAllRatherThanFallBackOnDevelopmentSettings() {
        assertThatThrownBy(() -> application().run().close()).isInstanceOf(Exception.class);
    }

    @Test
    void itRefusesToPrintEmailsToTheLogInProduction() {
        SpringApplicationBuilder builder = application("prod");
        validEnvironment().forEach((name, value) -> builder.properties(name + "=" + value));
        // MAIL_MODE is not even read in production; this forces the setting past that.
        assertThatThrownBy(() -> builder.run("--barabar.mail.mode=log").close())
                .hasStackTraceContaining("not allowed in production");
    }
}
