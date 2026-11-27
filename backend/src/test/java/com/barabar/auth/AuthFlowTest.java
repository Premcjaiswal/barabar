package com.barabar.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MvcResult;

/** Email and password authentication, end to end against MySQL, with Google sign-in switched off. */
class AuthFlowTest extends IntegrationTest {

    private static final String EMAIL = "asha@example.com";

    @Nested
    class Registration {

        @Test
        void createsTheAccountSignsInAndSendsAVerificationEmail() throws Exception {
            MvcResult result = mvc.perform(postJson(
                            "/api/v1/auth/register",
                            json("{'name':'  Asha Rao ','email':'  Asha@Example.COM ','password':'%s'}", PASSWORD)))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.accessToken").isNotEmpty())
                    .andExpect(jsonPath("$.expiresIn").value(900))
                    .andExpect(jsonPath("$.user.name").value("Asha Rao"))
                    .andExpect(jsonPath("$.user.email").value(EMAIL))
                    .andExpect(jsonPath("$.user.emailVerified").value(false))
                    .andExpect(jsonPath("$.user.hasPassword").value(true))
                    .andExpect(jsonPath("$.user.googleLinked").value(false))
                    .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                    .andReturn();

            assertThat(mailer.sent()).hasSize(1);
            assertThat(mailer.last().to()).isEqualTo(EMAIL);
            assertThat(mailer.last().body()).contains("http://localhost:5173/verify-email#t=");

            String stored = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, EMAIL);
            assertThat(stored).startsWith("$2").doesNotContain(PASSWORD);
            assertThat(signed(result).refreshToken()).isNotBlank();
        }

        @Test
        void theRefreshCookieIsLockedDown() throws Exception {
            MvcResult result = mvc.perform(postJson(
                            "/api/v1/auth/register",
                            json("{'name':'Asha','email':'%s','password':'%s'}", EMAIL, PASSWORD)))
                    .andReturn();
            Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
            assertThat(cookie).isNotNull();
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
            assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
            assertThat(cookie.getMaxAge()).isEqualTo((int) Duration.ofDays(30).toSeconds());
        }

        @Test
        void tokensAreStoredOnlyAsHashes() throws Exception {
            Signed signed = register("Asha", EMAIL);
            String refreshHash = jdbc.queryForObject("SELECT token_hash FROM refresh_tokens", String.class);
            String verifyHash = jdbc.queryForObject("SELECT token_hash FROM auth_tokens", String.class);
            assertThat(refreshHash).hasSize(64).isNotEqualTo(signed.refreshToken());
            assertThat(verifyHash).hasSize(64).isNotEqualTo(mailer.lastToken());
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "''           | asha@example.com | correct horse battery | name",
            "Asha         | not-an-email     | correct horse battery | email",
            "Asha         | ''               | correct horse battery | email",
            "Asha         | asha@example.com | short                 | password",
            "Asha         | asha@example.com | password123           | password",
            "Asha         | asha@example.com | ''                    | password",
        })
        void rejectsInvalidInputAndNamesTheField(String name, String email, String password, String field)
                throws Exception {
            mvc.perform(postJson(
                            "/api/v1/auth/register",
                            json("{'name':'%s','email':'%s','password':'%s'}", name, email, password)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='" + field + "')]").exists());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
        }

        @Test
        void rejectsAPasswordLongerThanBcryptCanHash() throws Exception {
            mvc.perform(postJson(
                            "/api/v1/auth/register",
                            json("{'name':'Asha','email':'%s','password':'%s'}", EMAIL, "x".repeat(73))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
        }

        @Test
        void refusesAnEmailThatIsAlreadyRegisteredWhateverItsCase() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson(
                            "/api/v1/auth/register",
                            json("{'name':'Other','email':'ASHA@example.com','password':'%s'}", PASSWORD)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        }
    }

    @Nested
    class Login {

        @Test
        void succeedsWithTheRightPasswordAndIgnoresEmailCase() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/login", json("{'email':'ASHA@Example.com','password':'%s'}", PASSWORD)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.email").value(EMAIL));
        }

        @Test
        void aWrongPasswordAndAnUnknownEmailLookIdentical() throws Exception {
            register("Asha", EMAIL);
            String wrongPassword = mvc.perform(postJson(
                            "/api/v1/auth/login", json("{'email':'%s','password':'wrong password 1'}", EMAIL)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                    .andReturn().getResponse().getContentAsString();
            String unknownEmail = mvc.perform(postJson(
                            "/api/v1/auth/login", json("{'email':'nobody@example.com','password':'%s'}", PASSWORD)))
                    .andExpect(status().isUnauthorized())
                    .andReturn().getResponse().getContentAsString();

            assertThat(stripRequestId(wrongPassword)).isEqualTo(stripRequestId(unknownEmail));
        }

        @Test
        void theSixthAttemptOnOneAccountInAMinuteIsRateLimited() throws Exception {
            register("Asha", EMAIL);
            String body = json("{'email':'%s','password':'wrong password 1'}", EMAIL);
            for (int i = 0; i < 5; i++) {
                mvc.perform(postJson("/api/v1/auth/login", body)).andExpect(status().isUnauthorized());
            }
            mvc.perform(postJson("/api/v1/auth/login", body))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                    .andExpect(header().exists("Retry-After"));
            // Even the right password is refused while limited.
            mvc.perform(postJson("/api/v1/auth/login", json("{'email':'%s','password':'%s'}", EMAIL, PASSWORD)))
                    .andExpect(status().isTooManyRequests());
        }

        private static String stripRequestId(String body) {
            return body.replaceAll("\"requestId\":\"[0-9a-f]+\"", "");
        }
    }

    @Nested
    class AccessTokens {

        @Test
        void aValidTokenReachesProtectedEndpoints() throws Exception {
            Signed signed = register("Asha", EMAIL);
            mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(signed.userId()))
                    .andExpect(jsonPath("$.email").value(EMAIL));
        }

        @Test
        void missingTamperedOrForeignTokensAreRejected() throws Exception {
            Signed signed = register("Asha", EMAIL);
            String token = signed.accessToken();
            String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");
            // A structurally valid token with "alg":"none" and no signature.
            String unsigned = "eyJhbGciOiJub25lIn0."
                    + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                            ("{\"sub\":\"" + signed.userId() + "\",\"exp\":9999999999}").getBytes())
                    + ".";

            mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
            for (String bad : new String[] {tampered, unsigned, "not-a-jwt", ""}) {
                mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + bad))
                        .andExpect(status().isUnauthorized())
                        .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
            }
        }

        @Test
        void expireAfterFifteenMinutes() throws Exception {
            Signed signed = register("Asha", EMAIL);
            clock.advance(Duration.ofMinutes(14).plusSeconds(59));
            mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer())).andExpect(status().isOk());
            clock.advance(Duration.ofSeconds(1));
            mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer()))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void theRefreshCookieAloneGrantsNoAccess() throws Exception {
            Signed signed = register("Asha", EMAIL);
            mvc.perform(get("/api/v1/me").cookie(new Cookie(AuthController.REFRESH_COOKIE, signed.refreshToken())))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class RefreshAndLogout {

        @Test
        void refreshIssuesANewSessionAndReplacesTheCookie() throws Exception {
            Signed first = register("Asha", EMAIL);
            clock.advance(Duration.ofMinutes(20));

            Signed second = signed(mvc.perform(cookiePost("/api/v1/auth/refresh", first.refreshToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.email").value(EMAIL))
                    .andReturn());

            assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
            mvc.perform(get("/api/v1/me").header("Authorization", second.bearer())).andExpect(status().isOk());
        }

        @Test
        void reusingARetiredTokenRevokesTheWholeSession() throws Exception {
            Signed first = register("Asha", EMAIL);
            Signed second = signed(mvc.perform(cookiePost("/api/v1/auth/refresh", first.refreshToken())).andReturn());
            clock.advance(Duration.ofMinutes(1));

            // The stolen (old) token is replayed.
            mvc.perform(cookiePost("/api/v1/auth/refresh", first.refreshToken()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
            // The legitimate, newer token is now dead too.
            mvc.perform(cookiePost("/api/v1/auth/refresh", second.refreshToken()))
                    .andExpect(status().isUnauthorized());
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM refresh_tokens WHERE revoked_at IS NULL", Integer.class))
                    .isZero();
        }

        @Test
        void twoTabsRefreshingAtTheSameMomentDoNotEndTheSession() throws Exception {
            Signed first = register("Asha", EMAIL);
            Signed second = signed(mvc.perform(cookiePost("/api/v1/auth/refresh", first.refreshToken())).andReturn());
            clock.advance(Duration.ofSeconds(3));

            mvc.perform(cookiePost("/api/v1/auth/refresh", first.refreshToken())).andExpect(status().isUnauthorized());
            mvc.perform(cookiePost("/api/v1/auth/refresh", second.refreshToken())).andExpect(status().isOk());
        }

        @Test
        void otherSessionsOfTheSameUserSurviveARevokedOne() throws Exception {
            Signed laptop = register("Asha", EMAIL);
            Signed phone = login(EMAIL, PASSWORD);
            signed(mvc.perform(cookiePost("/api/v1/auth/refresh", laptop.refreshToken())).andReturn());
            clock.advance(Duration.ofMinutes(1));
            mvc.perform(cookiePost("/api/v1/auth/refresh", laptop.refreshToken())).andExpect(status().isUnauthorized());

            mvc.perform(cookiePost("/api/v1/auth/refresh", phone.refreshToken())).andExpect(status().isOk());
        }

        @Test
        void refreshNeedsTheCookieTheCustomHeaderAndOurOrigin() throws Exception {
            Signed signed = register("Asha", EMAIL);
            Cookie cookie = new Cookie(AuthController.REFRESH_COOKIE, signed.refreshToken());

            mvc.perform(cookiePost("/api/v1/auth/refresh", null)).andExpect(status().isUnauthorized());
            mvc.perform(cookiePost("/api/v1/auth/refresh", "made-up-token")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/v1/auth/refresh").cookie(cookie))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(post("/api/v1/auth/refresh")
                            .cookie(cookie)
                            .header("X-Requested-With", "XMLHttpRequest")
                            .header("Origin", "https://evil.example"))
                    .andExpect(status().isForbidden());
            // None of the refused attempts consumed the token.
            mvc.perform(cookiePost("/api/v1/auth/refresh", signed.refreshToken())).andExpect(status().isOk());
        }

        @Test
        void refreshTokensExpireAfterThirtyDays() throws Exception {
            Signed signed = register("Asha", EMAIL);
            clock.advance(Duration.ofDays(30).plusSeconds(1));
            mvc.perform(cookiePost("/api/v1/auth/refresh", signed.refreshToken())).andExpect(status().isUnauthorized());
        }

        @Test
        void logoutEndsTheSessionAndClearsTheCookie() throws Exception {
            Signed signed = register("Asha", EMAIL);

            MvcResult result = mvc.perform(cookiePost("/api/v1/auth/logout", signed.refreshToken()))
                    .andExpect(status().isNoContent())
                    .andReturn();
            Cookie cleared = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
            assertThat(cleared.getMaxAge()).isZero();
            assertThat(cleared.getValue()).isEmpty();

            mvc.perform(cookiePost("/api/v1/auth/refresh", signed.refreshToken())).andExpect(status().isUnauthorized());
        }

        @Test
        void logoutWithoutASessionStillSucceedsButNeedsTheCustomHeader() throws Exception {
            mvc.perform(cookiePost("/api/v1/auth/logout", null)).andExpect(status().isNoContent());
            mvc.perform(post("/api/v1/auth/logout")).andExpect(status().isForbidden());
        }
    }

    @Nested
    class EmailVerification {

        @Test
        void theEmailedLinkVerifiesTheAddressExactlyOnce() throws Exception {
            Signed signed = register("Asha", EMAIL);
            String token = mailer.lastToken();

            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", token)))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer()))
                    .andExpect(jsonPath("$.emailVerified").value(true));
            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", token)))
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.code").value("TOKEN_UNUSABLE"));
        }

        @Test
        void theLinkExpiresAfterADay() throws Exception {
            register("Asha", EMAIL);
            String token = mailer.lastToken();
            clock.advance(Duration.ofHours(24).plusSeconds(1));
            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", token)))
                    .andExpect(status().isGone());
        }

        @Test
        void unknownTokensAndResetTokensAreRefused() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            String resetToken = mailer.lastToken();

            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'nonsense'}")))
                    .andExpect(status().isGone());
            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", resetToken)))
                    .andExpect(status().isGone());
        }

        @Test
        void resendingReplacesTheOldLink() throws Exception {
            Signed signed = register("Asha", EMAIL);
            String oldToken = mailer.lastToken();

            mvc.perform(post("/api/v1/auth/resend-verification").header("Authorization", signed.bearer()))
                    .andExpect(status().isAccepted());
            String newToken = mailer.lastToken();
            assertThat(mailer.sent()).hasSize(2);
            assertThat(newToken).isNotEqualTo(oldToken);

            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", oldToken)))
                    .andExpect(status().isGone());
            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", newToken)))
                    .andExpect(status().isNoContent());
        }

        @Test
        void resendNeedsASignedInUserAndDoesNothingOnceVerified() throws Exception {
            mvc.perform(post("/api/v1/auth/resend-verification")).andExpect(status().isUnauthorized());

            Signed signed = register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", mailer.lastToken())));
            mailer.clear();
            mvc.perform(post("/api/v1/auth/resend-verification").header("Authorization", signed.bearer()))
                    .andExpect(status().isAccepted());
            assertThat(mailer.sent()).isEmpty();
        }
    }

    @Nested
    class PasswordReset {

        @Test
        void forgotPasswordAnswersTheSameWhetherOrNotTheAccountExists() throws Exception {
            register("Asha", EMAIL);
            mailer.clear();

            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'nobody@example.com'}")))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
            assertThat(mailer.sent()).isEmpty();

            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
            assertThat(mailer.sent()).hasSize(1);
            assertThat(mailer.last().body()).contains("http://localhost:5173/reset-password#t=");
        }

        @Test
        void resettingChangesThePasswordSignsOutEverywhereAndWorksOnce() throws Exception {
            Signed oldSession = register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            String token = mailer.lastToken();
            String newPassword = "a brand new passphrase";

            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'%s'}", token, newPassword)))
                    .andExpect(status().isNoContent());

            mvc.perform(postJson("/api/v1/auth/login", json("{'email':'%s','password':'%s'}", EMAIL, PASSWORD)))
                    .andExpect(status().isUnauthorized());
            login(EMAIL, newPassword);
            mvc.perform(cookiePost("/api/v1/auth/refresh", oldSession.refreshToken()))
                    .andExpect(status().isUnauthorized());
            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'yet another passphrase'}", token)))
                    .andExpect(status().isGone());
        }

        @Test
        void aRejectedPasswordDoesNotUseUpTheLink() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            String token = mailer.lastToken();

            mvc.perform(postJson(
                            "/api/v1/auth/reset-password", json("{'token':'%s','newPassword':'short'}", token)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("newPassword"));
            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'a brand new passphrase'}", token)))
                    .andExpect(status().isNoContent());
        }

        @Test
        void theLinkExpiresAfterThirtyMinutesAndANewRequestReplacesIt() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            String first = mailer.lastToken();
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            String second = mailer.lastToken();

            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'a brand new passphrase'}", first)))
                    .andExpect(status().isGone());

            clock.advance(Duration.ofMinutes(30).plusSeconds(1));
            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'a brand new passphrase'}", second)))
                    .andExpect(status().isGone());
        }

        @Test
        void resettingAlsoConfirmsTheEmailAddress() throws Exception {
            register("Asha", EMAIL);
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
            mvc.perform(postJson(
                    "/api/v1/auth/reset-password",
                    json("{'token':'%s','newPassword':'a brand new passphrase'}", mailer.lastToken())));

            Signed signed = login(EMAIL, "a brand new passphrase");
            mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer()))
                    .andExpect(jsonPath("$.emailVerified").value(true));
        }
    }

    @Nested
    class GoogleSwitchedOff {

        @Test
        void configReportsNoClientIdAndTheEndpointAnswers404() throws Exception {
            mvc.perform(get("/api/v1/config"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.googleClientId").value((Object) null));
            mvc.perform(postJson("/api/v1/auth/google", json("{'credential':'anything'}")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("GOOGLE_SIGN_IN_DISABLED"));
        }
    }
}
