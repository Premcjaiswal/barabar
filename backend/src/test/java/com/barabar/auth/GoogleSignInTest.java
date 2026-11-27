package com.barabar.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.auth.GoogleTokenVerifier.GoogleProfile;
import com.barabar.support.IntegrationTest;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

/**
 * Google sign-in with a client id configured. Google itself is replaced by a fake verifier,
 * so these tests need no Google account and no network.
 */
@TestPropertySource(properties = "barabar.auth.google-client-id=test-client-id.apps.googleusercontent.com")
@Import(GoogleSignInTest.FakeGoogle.class)
class GoogleSignInTest extends IntegrationTest {

    private static final String EMAIL = "asha@example.com";

    @TestConfiguration
    static class FakeGoogle {

        /** Credentials the fake accepts, and the profile each stands for. */
        static final Map<String, GoogleProfile> KNOWN = Map.of(
                "asha-token", new GoogleProfile("google-sub-asha", "Asha@Example.com", true, "Asha Rao"),
                "unverified-token", new GoogleProfile("google-sub-x", "x@example.com", false, "X"),
                "nameless-token", new GoogleProfile("google-sub-n", "nameless@example.com", true, null));

        @Bean
        @Primary
        GoogleTokenVerifier fakeGoogleVerifier() {
            return idToken -> Optional.ofNullable(KNOWN.get(idToken));
        }
    }

    private org.springframework.test.web.servlet.ResultActions google(String credential) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/google", json("{'credential':'%s'}", credential)));
    }

    @Test
    void configExposesTheClientId() throws Exception {
        mvc.perform(get("/api/v1/config"))
                .andExpect(jsonPath("$.googleClientId").value("test-client-id.apps.googleusercontent.com"));
    }

    @Test
    void aNewGoogleUserGetsAVerifiedAccountWithoutAPassword() throws Exception {
        Signed signed = signed(google("asha-token")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.user.name").value("Asha Rao"))
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andExpect(jsonPath("$.user.hasPassword").value(false))
                .andExpect(jsonPath("$.user.googleLinked").value(true))
                .andReturn());

        assertThat(signed.refreshToken()).isNotBlank();
        assertThat(mailer.sent()).isEmpty();
        mvc.perform(get("/api/v1/me").header("Authorization", signed.bearer())).andExpect(status().isOk());
    }

    @Test
    void signingInAgainFindsTheSameAccount() throws Exception {
        Signed first = signed(google("asha-token").andReturn());
        Signed second = signed(google("asha-token").andReturn());
        assertThat(second.userId()).isEqualTo(first.userId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test
    void aVerifiedPasswordAccountIsLinkedAndKeepsItsPassword() throws Exception {
        Signed registered = register("Asha", EMAIL);
        mvc.perform(postJson("/api/v1/auth/verify-email", json("{'token':'%s'}", mailer.lastToken())));

        Signed viaGoogle = signed(google("asha-token")
                .andExpect(jsonPath("$.user.hasPassword").value(true))
                .andExpect(jsonPath("$.user.googleLinked").value(true))
                .andReturn());

        assertThat(viaGoogle.userId()).isEqualTo(registered.userId());
        login(EMAIL, PASSWORD);
    }

    @Test
    void linkingAnUnverifiedAccountDiscardsItsUnprovenPasswordAndSessions() throws Exception {
        // An attacker registers the victim's address first and stays signed in.
        Signed attacker = register("Mallory", EMAIL);

        Signed victim = signed(google("asha-token")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.hasPassword").value(false))
                .andExpect(jsonPath("$.user.emailVerified").value(true))
                .andReturn());

        assertThat(victim.userId()).isEqualTo(attacker.userId());
        mvc.perform(postJson("/api/v1/auth/login", json("{'email':'%s','password':'%s'}", EMAIL, PASSWORD)))
                .andExpect(status().isUnauthorized());
        mvc.perform(cookiePost("/api/v1/auth/refresh", attacker.refreshToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnverifiedGoogleEmailOrABadCredentialIsRefused() throws Exception {
        google("unverified-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        google("forged-token").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
    }

    @Test
    void aProfileWithoutANameFallsBackToTheEmailName() throws Exception {
        google("nameless-token").andExpect(jsonPath("$.user.name").value("nameless"));
    }

    /**
     * The attack this closes: register the victim's address, keep the access token alive, wait
     * for the victim to sign in with Google (which removes the password), then set a new
     * password with that token, for which no current password would be asked.
     */
    @Test
    void anAccessTokenFromBeforeTheLinkCannotSetAPasswordOnTheAccount() throws Exception {
        Signed attacker = register("Not Asha", EMAIL);
        mvc.perform(get("/api/v1/me").header("Authorization", attacker.bearer())).andExpect(status().isOk());

        Signed victim = signed(google("asha-token").andExpect(status().isOk()).andReturn());

        // The attacker's token has not expired, and is refused all the same.
        mvc.perform(get("/api/v1/me").header("Authorization", attacker.bearer()))
                .andExpect(status().isUnauthorized());
        mvc.perform(postJson("/api/v1/me/password", json("{'newPassword':'attacker chosen words'}"))
                        .header("Authorization", attacker.bearer()))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, victim.userId()))
                .isNull();

        // The victim's own session is untouched.
        mvc.perform(get("/api/v1/me").header("Authorization", victim.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasPassword").value(false));
    }
}
