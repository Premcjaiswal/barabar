package com.barabar.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * "Sign out everywhere" means at once. An access token is good for fifteen minutes on its
 * own, so whenever an account's sessions are ended its tokens must stop working too, without
 * waiting to expire.
 */
class SessionEndingTest extends IntegrationTest {

    private static final String EMAIL = "asha@example.com";
    private static final String NEW_PASSWORD = "a brand new passphrase";

    private Signed phone;
    private Signed laptop;

    @BeforeEach
    void twoSessions() throws Exception {
        phone = register("Asha Rao", EMAIL);
        laptop = login(EMAIL, PASSWORD);
    }

    private int statusOf(Signed who) throws Exception {
        return mvc.perform(get("/api/v1/me").header("Authorization", who.bearer())).andReturn().getResponse().getStatus();
    }

    @Test
    void resettingThePasswordEndsEveryAccessTokenAtOnce() throws Exception {
        mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", EMAIL)));
        mvc.perform(postJson(
                        "/api/v1/auth/reset-password",
                        json("{'token':'%s','newPassword':'%s'}", mailer.lastToken(), NEW_PASSWORD)))
                .andExpect(status().isNoContent());

        assertThat(statusOf(phone)).isEqualTo(401);
        assertThat(statusOf(laptop)).isEqualTo(401);
        assertThat(statusOf(login(EMAIL, NEW_PASSWORD))).isEqualTo(200);
    }

    @Test
    void changingThePasswordEndsEveryAccessTokenAndTheNewCookieGivesAWorkingOne() throws Exception {
        MvcResult changed = as(laptop, postJson(
                        "/api/v1/me/password",
                        json("{'currentPassword':'%s','newPassword':'%s'}", PASSWORD, NEW_PASSWORD)))
                .andExpect(status().isNoContent())
                .andReturn();

        // Both old tokens stop, the one that made the change included: the browser that made
        // it carries on through the cookie it was just handed.
        assertThat(statusOf(phone)).isEqualTo(401);
        assertThat(statusOf(laptop)).isEqualTo(401);

        String cookie = changed.getResponse().getCookie(AuthController.REFRESH_COOKIE).getValue();
        Signed renewed = signed(mvc.perform(cookiePost("/api/v1/auth/refresh", cookie))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(statusOf(renewed)).isEqualTo(200);
    }

    @Test
    void anOrdinaryRefreshOrASecondLoginLeavesOtherSessionsWorking() throws Exception {
        Signed renewed = signed(mvc.perform(cookiePost("/api/v1/auth/refresh", laptop.refreshToken()))
                .andExpect(status().isOk())
                .andReturn());
        login(EMAIL, PASSWORD);

        assertThat(statusOf(phone)).isEqualTo(200);
        assertThat(statusOf(laptop)).isEqualTo(200);
        assertThat(statusOf(renewed)).isEqualTo(200);
    }

    @Test
    void aTokenWhoseCounterWasNotIssuedByUsIsRefused() throws Exception {
        // The counter in the database moves on without the token: the token is now stale.
        jdbc.update("UPDATE users SET session_epoch = session_epoch + 1 WHERE id = ?", phone.userId());
        assertThat(statusOf(phone)).isEqualTo(401);
    }
}
