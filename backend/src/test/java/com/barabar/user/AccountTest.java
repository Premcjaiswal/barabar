package com.barabar.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.auth.AuthController;
import com.barabar.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** A person's own account: profile, password and closing it for good, against MySQL. */
class AccountTest extends IntegrationTest {

    private static final String ME = "/api/v1/me";
    private static final String ASHA_EMAIL = "asha@example.com";

    private Signed asha;

    @BeforeEach
    void asha() throws Exception {
        asha = register("Asha Rao", ASHA_EMAIL);
    }

    private MockHttpServletRequestBuilder patchJson(String path, String body) {
        return patch(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder deleteJson(String path, String body) {
        return delete(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder closing(String password) {
        return deleteJson(ME, json("{'password':'%s','confirm':'DELETE'}", password));
    }

    private void close(Signed who) throws Exception {
        as(who, closing(PASSWORD)).andExpect(status().isNoContent());
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String column(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private long memberOf(long circleId, Signed who) {
        return jdbc.queryForObject(
                "SELECT id FROM circle_members WHERE circle_id = ? AND user_id = ?", Long.class, circleId, who.userId());
    }

    private MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder request) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString());
    }

    /** An expense one person paid, split equally among the people listed. */
    private void spend(Signed who, long circleId, long payer, long amount, long... among) throws Exception {
        StringBuilder people = new StringBuilder();
        for (long id : among) {
            people.append(people.isEmpty() ? "" : ",").append("{'memberId':").append(id).append("}");
        }
        as(who, withKey(postJson("/api/v1/circles/" + circleId + "/expenses", json(
                        "{'description':'Shared cost','amountMinor':%d,'paidByMemberId':%d,'category':'FOOD',"
                                + "'expenseDate':'2026-11-25','splitType':'EQUAL','participants':[%s]}",
                        amount, payer, people))))
                .andExpect(status().isCreated());
    }

    private void settle(Signed who, long circleId, long from, long to, long amount) throws Exception {
        as(who, withKey(postJson("/api/v1/circles/" + circleId + "/settlements", json(
                        "{'fromMemberId':%d,'toMemberId':%d,'amountMinor':%d,'settledOn':'2026-11-25'}", from, to, amount))))
                .andExpect(status().isCreated());
    }

    private long net(Signed viewer, long circleId, long memberId) throws Exception {
        String body = as(viewer, get("/api/v1/circles/" + circleId + "/balances"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Number> found = JsonPath.read(body, "$.members[?(@.memberId == " + memberId + ")].netMinor");
        return found.isEmpty() ? 0 : found.get(0).longValue();
    }

    @Nested
    class Profile {

        @Test
        void changesTheNameAndThePhoneNumberAndLeavesOutFieldsAlone() throws Exception {
            as(asha, patchJson(ME, json("{'name':'  Asha R. Rao ','phone':'+91 98765-43210'}")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Asha R. Rao"))
                    .andExpect(jsonPath("$.phone").value("+919876543210"))
                    .andExpect(jsonPath("$.email").value(ASHA_EMAIL));

            as(asha, patchJson(ME, json("{'name':'Asha'}")))
                    .andExpect(jsonPath("$.name").value("Asha"))
                    .andExpect(jsonPath("$.phone").value("+919876543210"));
            as(asha, patchJson(ME, json("{'phone':''}")))
                    .andExpect(jsonPath("$.name").value("Asha"))
                    .andExpect(jsonPath("$.phone").doesNotExist());
            as(asha, get(ME)).andExpect(jsonPath("$.name").value("Asha"));
        }

        @ParameterizedTest
        @CsvSource({
            "name, '   '",
            "phone, 9876543210",
            "phone, +0123456789",
            "phone, +91abc",
            "phone, +1234567890123456",
        })
        void refusesABlankNameOrAPhoneNumberWithoutItsCountryCode(String field, String value) throws Exception {
            as(asha, patchJson(ME, json("{'%s':'%s'}", field, value)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value(field));
            as(asha, get(ME)).andExpect(jsonPath("$.name").value("Asha Rao")).andExpect(jsonPath("$.phone").doesNotExist());
        }

        @Test
        void refusesANameLongerThanEightyCharacters() throws Exception {
            as(asha, patchJson(ME, json("{'name':'%s'}", "a".repeat(81))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
            as(asha, patchJson(ME, json("{'name':'%s'}", "a".repeat(80)))).andExpect(status().isOk());
        }

        @Test
        void theNameUsedInsideACircleIsNotChanged() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            as(asha, patchJson(ME, json("{'name':'Asha Kumar'}"))).andExpect(status().isOk());
            assertThat(column("SELECT display_name FROM circle_members WHERE circle_id = ?", circle)).isEqualTo("Asha Rao");
        }

        @Test
        void needsASignedInUserAndOnlyEverTouchesTheCallersOwnAccount() throws Exception {
            mvc.perform(patchJson(ME, json("{'name':'Nobody'}"))).andExpect(status().isUnauthorized());
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            as(rohit, patchJson(ME, json("{'name':'Rohit V'}"))).andExpect(status().isOk());
            as(asha, get(ME)).andExpect(jsonPath("$.name").value("Asha Rao"));
        }
    }

    @Nested
    class Password {

        private static final String NEW = "a brand new passphrase";

        private MockHttpServletRequestBuilder change(String current, String next) {
            return postJson(ME + "/password", json("{'currentPassword':'%s','newPassword':'%s'}", current, next));
        }

        @Test
        void changingItEndsEveryOtherSessionAndKeepsThisBrowserSignedIn() throws Exception {
            Signed phone = login(ASHA_EMAIL, PASSWORD);

            MvcResult result = as(asha, change(PASSWORD, NEW)).andExpect(status().isNoContent()).andReturn();

            Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
            assertThat(cookie).isNotNull();
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
            assertThat(result.getResponse().getHeader("Set-Cookie")).contains("SameSite=Strict");
            // The old sessions are gone, on this device and the other one.
            mvc.perform(cookiePost("/api/v1/auth/refresh", asha.refreshToken())).andExpect(status().isUnauthorized());
            mvc.perform(cookiePost("/api/v1/auth/refresh", phone.refreshToken())).andExpect(status().isUnauthorized());
            // The new cookie carries this browser on.
            mvc.perform(cookiePost("/api/v1/auth/refresh", cookie.getValue())).andExpect(status().isOk());
            mvc.perform(postJson("/api/v1/auth/login", json("{'email':'%s','password':'%s'}", ASHA_EMAIL, PASSWORD)))
                    .andExpect(status().isUnauthorized());
            login(ASHA_EMAIL, NEW);
        }

        @Test
        void aWrongOrMissingCurrentPasswordChangesNothing() throws Exception {
            as(asha, change("not my password", NEW))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
            as(asha, postJson(ME + "/password", json("{'newPassword':'%s'}", NEW)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

            login(ASHA_EMAIL, PASSWORD);
            mvc.perform(cookiePost("/api/v1/auth/refresh", asha.refreshToken())).andExpect(status().isOk());
        }

        @ParameterizedTest
        @CsvSource({"short", "password123", "correct horse battery"})
        void refusesAWeakPasswordOrTheSameOneAgain(String next) throws Exception {
            as(asha, change(PASSWORD, next))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("newPassword"));
            login(ASHA_EMAIL, PASSWORD);
        }

        @Test
        void anAccountThatSignsInWithGoogleCanSetItsFirstPasswordWithoutACurrentOne() throws Exception {
            jdbc.update("UPDATE users SET password_hash = NULL, google_sub = 'g-123' WHERE id = ?", asha.userId());
            as(asha, get(ME)).andExpect(jsonPath("$.hasPassword").value(false));

            as(asha, postJson(ME + "/password", json("{'newPassword':'%s'}", NEW))).andExpect(status().isNoContent());

            // The token that made the change has ended with every other one; signing in shows the result.
            as(asha, get(ME)).andExpect(status().isUnauthorized());
            as(login(ASHA_EMAIL, NEW), get(ME)).andExpect(jsonPath("$.hasPassword").value(true));
        }

        @Test
        void aResetLinkRequestedEarlierStopsWorking() throws Exception {
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", ASHA_EMAIL)));
            String token = mailer.lastToken();

            as(asha, change(PASSWORD, NEW)).andExpect(status().isNoContent());

            mvc.perform(postJson(
                            "/api/v1/auth/reset-password",
                            json("{'token':'%s','newPassword':'yet another passphrase'}", token)))
                    .andExpect(status().isGone());
            login(ASHA_EMAIL, NEW);
        }

        @Test
        void guessingTheCurrentPasswordIsLimitedToFiveTriesAMinute() throws Exception {
            for (int i = 0; i < 5; i++) {
                as(asha, change("guess number " + i, NEW)).andExpect(status().isUnauthorized());
            }
            as(asha, change(PASSWORD, NEW))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
            // The limit is per account, so it does not hold anyone else up.
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            as(rohit, change(PASSWORD, NEW)).andExpect(status().isNoContent());
        }

        @Test
        void needsASignedInUser() throws Exception {
            mvc.perform(change(PASSWORD, NEW)).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    class ClosingTheAccount {

        @Test
        void needsTheTypedWordAndThePasswordAndChangesNothingWithoutThem() throws Exception {
            as(asha, deleteJson(ME, json("{'password':'%s','confirm':'delete'}", PASSWORD)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("confirm"));
            as(asha, deleteJson(ME, json("{'password':'%s'}", PASSWORD)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("confirm"));
            as(asha, deleteJson(ME, json("{'confirm':'DELETE'}")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
            as(asha, closing("not my password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
            mvc.perform(closing(PASSWORD)).andExpect(status().isUnauthorized());

            as(asha, get(ME)).andExpect(status().isOk()).andExpect(jsonPath("$.email").value(ASHA_EMAIL));
            login(ASHA_EMAIL, PASSWORD);
        }

        @Test
        void afterwardsNothingSignsInAndEverySessionIsOver() throws Exception {
            Signed phone = login(ASHA_EMAIL, PASSWORD);
            long circle = createCircle(asha, "Goa 2026");

            MvcResult result = as(asha, closing(PASSWORD)).andExpect(status().isNoContent()).andReturn();

            Cookie cookie = result.getResponse().getCookie(AuthController.REFRESH_COOKIE);
            assertThat(cookie).isNotNull();
            assertThat(cookie.getValue()).isEmpty();
            assertThat(cookie.getMaxAge()).isZero();
            mvc.perform(postJson("/api/v1/auth/login", json("{'email':'%s','password':'%s'}", ASHA_EMAIL, PASSWORD)))
                    .andExpect(status().isUnauthorized());
            mvc.perform(cookiePost("/api/v1/auth/refresh", asha.refreshToken())).andExpect(status().isUnauthorized());
            mvc.perform(cookiePost("/api/v1/auth/refresh", phone.refreshToken())).andExpect(status().isUnauthorized());
            // An access token that has not yet expired is refused everywhere, at once.
            for (Signed session : List.of(asha, phone)) {
                as(session, get(ME)).andExpect(status().isUnauthorized());
                as(session, get("/api/v1/circles")).andExpect(status().isUnauthorized());
                as(session, get("/api/v1/circles/" + circle)).andExpect(status().isUnauthorized());
                as(session, get("/api/v1/me/export.csv")).andExpect(status().isUnauthorized());
                as(session, postJson("/api/v1/circles", json("{'name':'New','icon':'sun'}")))
                        .andExpect(status().isUnauthorized());
            }
            // A password reset cannot bring the account back.
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", ASHA_EMAIL)))
                    .andExpect(status().isAccepted());
            assertThat(mailer.sent()).hasSize(1); // only the verification email from registering
        }

        @Test
        void erasesEverythingPersonalFromTheDatabase() throws Exception {
            as(asha, patchJson(ME, json("{'phone':'+919876543210'}"))).andExpect(status().isOk());
            jdbc.update("UPDATE users SET google_sub = 'g-123', email_verified_at = UTC_TIMESTAMP(6) WHERE id = ?", asha.userId());
            mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'%s'}", ASHA_EMAIL)));
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long circle = createCircle(rohit, "Flat 4B");
            long ashaM = join(rohit, circle, asha, "Asha Rao");
            long rohitM = memberOf(circle, rohit);
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + ashaM, json("{'displayName':'Asha R'}")))
                    .andExpect(status().isOk());
            spend(asha, circle, ashaM, 10000, ashaM, rohitM);
            settle(rohit, circle, rohitM, ashaM, 2000);
            settle(asha, circle, ashaM, rohitM, 500);

            close(asha);

            Map<String, Object> row = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", asha.userId());
            assertThat(row.get("name")).isEqualTo("Deleted user");
            assertThat(row.get("email")).isEqualTo("deleted-" + asha.userId() + "@invalid");
            assertThat(row.get("password_hash")).isNull();
            assertThat(row.get("google_sub")).isNull();
            assertThat(row.get("phone")).isNull();
            assertThat(row.get("email_verified_at")).isNull();
            assertThat(row.get("status")).isEqualTo("DELETED");
            assertThat(row.get("deleted_at")).isNotNull();
            assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ?", asha.userId())).isZero();
            assertThat(count("SELECT COUNT(*) FROM auth_tokens WHERE user_id = ?", asha.userId())).isZero();
            assertThat(column("SELECT display_name FROM circle_members WHERE id = ?", ashaM)).isEqualTo("Deleted user");

            // Nothing anywhere still holds her name, address or number: every text and JSON column is searched.
            List<Map<String, Object>> columns = jdbc.queryForList(
                    "SELECT table_name AS t, column_name AS c FROM information_schema.columns"
                            + " WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'"
                            // Token hashes are random characters, which could spell anything by chance.
                            + " AND column_name NOT LIKE '%hash%'"
                            + " AND data_type IN ('varchar', 'char', 'text', 'json', 'longtext', 'mediumtext')");
            assertThat(columns).hasSizeGreaterThan(10);
            for (Map<String, Object> col : columns) {
                for (String trace : List.of("asha", "9876543210", "g-123")) {
                    assertThat(count(
                                    "SELECT COUNT(*) FROM `" + col.get("t") + "` WHERE LOWER(CAST(`" + col.get("c")
                                            + "` AS CHAR)) LIKE ?",
                                    "%" + trace + "%"))
                            .as("%s.%s still contains '%s'", col.get("t"), col.get("c"), trace)
                            .isZero();
                }
            }
            // The timeline still tells what happened, without the name.
            as(rohit, get("/api/v1/circles/" + circle + "/activity"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[?(@.type == 'ACCOUNT_DELETED')]").isNotEmpty())
                    .andExpect(jsonPath("$.items[?(@.type == 'SETTLEMENT_RECORDED')].details.from")
                            .value(org.hamcrest.Matchers.containsInAnyOrder("Rohit Verma", "Deleted user")));
        }

        @Test
        void theSameEmailAddressCanRegisterAgainAsANewPerson() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            close(asha);

            Signed again = register("Asha Rao", ASHA_EMAIL);

            assertThat(again.userId()).isNotEqualTo(asha.userId());
            as(again, get("/api/v1/circles")).andExpect(jsonPath("$.items").isEmpty());
            as(again, get("/api/v1/circles/" + circle)).andExpect(status().isNotFound());
        }

        @Test
        void nobodyElsesBalanceChanges() throws Exception {
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long circle = createCircle(rohit, "Goa 2026");
            long rohitM = memberOf(circle, rohit);
            long ashaM = join(rohit, circle, asha, "Asha");
            long meeraM = addPerson(rohit, circle, "Meera");
            spend(asha, circle, ashaM, 30000, ashaM, rohitM, meeraM);
            spend(rohit, circle, rohitM, 9000, ashaM, meeraM);
            String before = as(rohit, get("/api/v1/circles/" + circle + "/balances")).andReturn().getResponse().getContentAsString();
            assertThat(net(rohit, circle, ashaM)).isEqualTo(15500);

            close(asha);

            String after = as(rohit, get("/api/v1/circles/" + circle + "/balances")).andReturn().getResponse().getContentAsString();
            assertThat(after).isEqualTo(before.replace("\"Asha\"", "\"Deleted user\""));
            assertThat(net(rohit, circle, ashaM)).isEqualTo(15500);
            assertThat(net(rohit, circle, rohitM)).isEqualTo(-1000);
            assertThat(net(rohit, circle, meeraM)).isEqualTo(-14500);
            as(rohit, get("/api/v1/circles/" + circle + "/expenses"))
                    .andExpect(jsonPath("$.totalItems").value(2));
        }

        @Test
        void aMemberWhoIsNotSquareStaysInTheCircleAsDeletedUserUntilSettledAndRemoved() throws Exception {
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long circle = createCircle(rohit, "Goa 2026");
            long rohitM = memberOf(circle, rohit);
            long ashaM = join(rohit, circle, asha, "Asha");
            spend(rohit, circle, rohitM, 10000, ashaM, rohitM);
            String member = "/api/v1/circles/" + circle + "/members/" + ashaM;

            close(asha);

            as(rohit, get("/api/v1/circles/" + circle))
                    .andExpect(jsonPath("$.memberCount").value(2))
                    .andExpect(jsonPath("$.members[1].displayName").value("Deleted user"))
                    .andExpect(jsonPath("$.members[1].status").value("ACTIVE"))
                    .andExpect(jsonPath("$.members[1].role").value("MEMBER"))
                    .andExpect(jsonPath("$.members[1].hasAccount").value(false))
                    .andExpect(jsonPath("$.members[1].accountDeleted").value(true))
                    .andExpect(jsonPath("$.members[0].accountDeleted").value(false));
            as(rohit, get("/api/v1/circles/" + circle + "/members"))
                    .andExpect(jsonPath("$.items[1].accountDeleted").value(true));
            // Nobody can take the row over, and it cannot run the circle.
            as(rohit, post(member + "/invitation")).andExpect(status().isBadRequest());
            as(rohit, patchJson(member, json("{'role':'ADMIN'}")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("role"));
            as(rohit, delete(member)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BALANCE_NOT_ZERO"));

            // The others record that they were paid back, then tidy the row away.
            settle(rohit, circle, ashaM, rohitM, 5000);
            as(rohit, delete(member)).andExpect(status().isNoContent());
            as(rohit, get("/api/v1/circles/" + circle)).andExpect(jsonPath("$.memberCount").value(1));
        }

        @Test
        void aMemberWhoIsSquareLeavesTheirCircles() throws Exception {
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long circle = createCircle(rohit, "Goa 2026");
            long ashaM = join(rohit, circle, asha, "Asha");

            close(asha);

            as(rohit, get("/api/v1/circles/" + circle))
                    .andExpect(jsonPath("$.memberCount").value(1))
                    .andExpect(jsonPath("$.members[1].displayName").value("Deleted user"))
                    .andExpect(jsonPath("$.members[1].status").value("LEFT"))
                    .andExpect(jsonPath("$.members[1].accountDeleted").value(true));
            assertThat(column("SELECT status FROM circle_members WHERE id = ?", ashaM)).isEqualTo("LEFT");
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE circle_id = ? AND type = 'ACCOUNT_DELETED'", circle))
                    .isEqualTo(1);
        }

        @Test
        void rowsInCirclesTheyLeftEarlierAndInDeletedCirclesAreRenamedToo() throws Exception {
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long left = createCircle(rohit, "Old flat");
            long leftM = join(rohit, left, asha, "Asha in the old flat");
            as(asha, delete("/api/v1/circles/" + left + "/members/" + leftM)).andExpect(status().isNoContent());
            long binned = createCircle(rohit, "Cancelled trip");
            long binnedM = join(rohit, binned, asha, "Asha on the trip");
            as(rohit, deleteJson("/api/v1/circles/" + binned, json("{'confirmName':'Cancelled trip'}")))
                    .andExpect(status().isNoContent());

            close(asha);

            assertThat(column("SELECT display_name FROM circle_members WHERE id = ?", leftM)).isEqualTo("Deleted user");
            assertThat(column("SELECT display_name FROM circle_members WHERE id = ?", binnedM)).isEqualTo("Deleted user");
            assertThat(column("SELECT status FROM circle_members WHERE id = ?", leftM)).isEqualTo("LEFT");
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE LOWER(CAST(details AS CHAR)) LIKE '%asha%'")).isZero();
        }

        @Test
        void repeatingExpensesTheyWereInArePausedAndFlagged() throws Exception {
            Signed rohit = register("Rohit Verma", "rohit@example.com");
            long circle = createCircle(rohit, "Flat 4B");
            long rohitM = memberOf(circle, rohit);
            long ashaM = join(rohit, circle, asha, "Asha");
            as(rohit, postJson("/api/v1/circles/" + circle + "/recurring", json(
                            "{'description':'Rent','amountMinor':3000000,'paidByMemberId':%d,'category':'HOME',"
                                    + "'splitType':'EQUAL','participants':[{'memberId':%d},{'memberId':%d}],"
                                    + "'frequency':'MONTHLY','startDate':'2026-12-01','endDate':null}",
                            rohitM, rohitM, ashaM)))
                    .andExpect(status().isCreated());

            close(asha);

            Map<String, Object> rent = jdbc.queryForMap("SELECT status, needs_attention FROM recurring_expenses");
            assertThat(rent.get("status")).isEqualTo("PAUSED");
            assertThat(rent.get("needs_attention")).isEqualTo(true);
        }

        @Test
        void anAccountWithoutAPasswordNeedsOnlyTheTypedWord() throws Exception {
            jdbc.update("UPDATE users SET password_hash = NULL, google_sub = 'g-123' WHERE id = ?", asha.userId());

            as(asha, deleteJson(ME, json("{'confirm':'DELETE'}"))).andExpect(status().isNoContent());

            assertThat(column("SELECT status FROM users WHERE id = ?", asha.userId())).isEqualTo("DELETED");
        }

        @Test
        void guessingThePasswordHereIsRateLimitedToo() throws Exception {
            for (int i = 0; i < 5; i++) {
                as(asha, closing("guess number " + i)).andExpect(status().isUnauthorized());
            }
            as(asha, closing(PASSWORD)).andExpect(status().isTooManyRequests());
            assertThat(column("SELECT status FROM users WHERE id = ?", asha.userId())).isEqualTo("ACTIVE");
        }
    }

    @Nested
    class TheirCircles {

        private Signed rohit;
        private Signed meera;

        @BeforeEach
        void others() throws Exception {
            rohit = register("Rohit Verma", "rohit@example.com");
            meera = register("Meera Iyer", "meera@example.com");
        }

        @Test
        void theLastAdminsRolePassesToTheLongestStandingMemberWithAnAccount() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            long kabirM = addPerson(asha, circle, "Kabir"); // earliest, but has no account
            clock.advance(Duration.ofMinutes(5));
            long meeraM = join(asha, circle, meera, "Meera");
            clock.advance(Duration.ofMinutes(5));
            long rohitM = join(asha, circle, rohit, "Rohit");

            as(asha, get(ME + "/deletion-preview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outstanding").isEmpty())
                    .andExpect(jsonPath("$.circlesToBeDeleted").isEmpty())
                    .andExpect(jsonPath("$.adminTransfers.length()").value(1))
                    .andExpect(jsonPath("$.adminTransfers[0].circleId").value(circle))
                    .andExpect(jsonPath("$.adminTransfers[0].circleName").value("Goa 2026"))
                    .andExpect(jsonPath("$.adminTransfers[0].newAdminName").value("Meera"));

            close(asha);

            assertThat(column("SELECT role FROM circle_members WHERE id = ?", meeraM)).isEqualTo("ADMIN");
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", rohitM)).isEqualTo("MEMBER");
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", kabirM)).isEqualTo("MEMBER");
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", memberOf(circle, asha))).isEqualTo("MEMBER");
            as(meera, get("/api/v1/circles/" + circle)).andExpect(jsonPath("$.yourRole").value("ADMIN"));
            // The new admin can really run it.
            as(meera, patchJson("/api/v1/circles/" + circle + "/members/" + rohitM, json("{'role':'ADMIN'}")))
                    .andExpect(status().isOk());
            as(meera, get("/api/v1/circles/" + circle + "/activity"))
                    .andExpect(jsonPath("$.items[?(@.type == 'MEMBER_ROLE_CHANGED' && @.actor == null)].details.name")
                            .value(org.hamcrest.Matchers.contains("Meera")));
        }

        @Test
        void aCircleWithAnotherAdminSimplyCarriesOn() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            long rohitM = join(asha, circle, rohit, "Rohit");
            long meeraM = join(asha, circle, meera, "Meera");
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + meeraM, json("{'role':'ADMIN'}")))
                    .andExpect(status().isOk());

            as(asha, get(ME + "/deletion-preview"))
                    .andExpect(jsonPath("$.adminTransfers").isEmpty())
                    .andExpect(jsonPath("$.circlesToBeDeleted").isEmpty());
            close(asha);

            assertThat(column("SELECT role FROM circle_members WHERE id = ?", rohitM)).isEqualTo("MEMBER");
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", meeraM)).isEqualTo("ADMIN");
            assertThat(count("SELECT COUNT(*) FROM activity_logs WHERE circle_id = ? AND type = 'MEMBER_ROLE_CHANGED'"
                    + " AND actor_member_id IS NULL", circle)).isZero();
        }

        @Test
        void aCircleWithNobodyLeftWhoCanSignInIsDeleted() throws Exception {
            long alone = createCircle(asha, "Just me");
            long withNames = createCircle(asha, "Family");
            long ashaM = memberOf(withNames, asha);
            long ammaM = addPerson(asha, withNames, "Amma");
            spend(asha, withNames, ashaM, 5000, ashaM, ammaM);
            long shared = createCircle(asha, "Shared");
            join(asha, shared, rohit, "Rohit");

            as(asha, get(ME + "/deletion-preview"))
                    .andExpect(jsonPath("$.circlesToBeDeleted.length()").value(2))
                    .andExpect(jsonPath("$.circlesToBeDeleted[0].id").value(alone))
                    .andExpect(jsonPath("$.circlesToBeDeleted[0].name").value("Just me"))
                    .andExpect(jsonPath("$.circlesToBeDeleted[1].name").value("Family"))
                    .andExpect(jsonPath("$.outstanding.length()").value(1))
                    .andExpect(jsonPath("$.outstanding[0].circleName").value("Family"))
                    .andExpect(jsonPath("$.outstanding[0].yourNetMinor").value(2500))
                    .andExpect(jsonPath("$.adminTransfers[0].circleName").value("Shared"))
                    .andExpect(jsonPath("$.adminTransfers[0].newAdminName").value("Rohit"));

            close(asha);

            assertThat(count("SELECT COUNT(*) FROM circles WHERE id IN (?, ?) AND deleted_at IS NOT NULL", alone, withNames))
                    .isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ? AND deleted_at IS NULL", shared)).isEqualTo(1);
            as(rohit, get("/api/v1/circles")).andExpect(jsonPath("$.items.length()").value(1));
        }

        @Test
        void anotherDeletedAccountIsNotChosenToRunACircle() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            long ashaM = memberOf(circle, asha);
            long meeraM = join(asha, circle, meera, "Meera");
            clock.advance(Duration.ofMinutes(5));
            long rohitM = join(asha, circle, rohit, "Rohit");
            // Meera owes, so her row stays active when she closes her account.
            spend(asha, circle, ashaM, 9000, ashaM, meeraM, rohitM);
            close(meera);
            assertThat(column("SELECT status FROM circle_members WHERE id = ?", meeraM)).isEqualTo("ACTIVE");

            as(asha, get(ME + "/deletion-preview")).andExpect(jsonPath("$.adminTransfers[0].newAdminName").value("Rohit"));
            close(asha);

            assertThat(column("SELECT role FROM circle_members WHERE id = ?", rohitM)).isEqualTo("ADMIN");
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", meeraM)).isEqualTo("MEMBER");
        }

        @Test
        void thePreviewShowsOnlyTheCallersOwnCirclesAndChangesNothing() throws Exception {
            long theirs = createCircle(rohit, "Rohit only");
            join(rohit, theirs, meera, "Meera");
            long mine = createCircle(asha, "Goa 2026");
            long ashaM = memberOf(mine, asha);
            long rohitM = join(asha, mine, rohit, "Rohit");
            spend(rohit, mine, rohitM, 8000, ashaM, rohitM);

            String preview = as(asha, get(ME + "/deletion-preview")).andReturn().getResponse().getContentAsString();

            assertThat(preview).doesNotContain("Rohit only");
            assertThat(JsonPath.<Integer>read(preview, "$.outstanding[0].yourNetMinor")).isEqualTo(-4000);
            mvc.perform(get(ME + "/deletion-preview")).andExpect(status().isUnauthorized());
            as(asha, get(ME)).andExpect(status().isOk());
            assertThat(column("SELECT role FROM circle_members WHERE id = ?", ashaM)).isEqualTo("ADMIN");
        }

        @Test
        void twoMembersOfTheSameCirclesClosingAtTheSameMomentBothSucceed() throws Exception {
            long first = createCircle(asha, "First");
            join(asha, first, rohit, "Rohit");
            long second = createCircle(rohit, "Second");
            join(rohit, second, asha, "Asha");

            List<Callable<Integer>> both = List.of(
                    () -> as(asha, closing(PASSWORD)).andReturn().getResponse().getStatus(),
                    () -> as(rohit, closing(PASSWORD)).andReturn().getResponse().getStatus());
            assertThat(inParallel(both)).containsExactly(204, 204);

            assertThat(count("SELECT COUNT(*) FROM users WHERE status = 'DELETED'")).isEqualTo(2);
            // Whoever went second was the last person able to sign in, so both circles are gone.
            assertThat(count("SELECT COUNT(*) FROM circles WHERE id IN (?, ?) AND deleted_at IS NOT NULL", first, second))
                    .isEqualTo(2);
            assertThat(count("SELECT COUNT(*) FROM circle_members WHERE display_name <> 'Deleted user'")).isZero();
        }

        @Test
        void closingWhileSomeoneAddsAnExpenseLeavesTheLedgerAddingUp() throws Exception {
            long circle = createCircle(rohit, "Goa 2026");
            long rohitM = memberOf(circle, rohit);
            long ashaM = join(rohit, circle, asha, "Asha");

            List<Callable<Integer>> both = List.of(
                    () -> as(asha, closing(PASSWORD)).andReturn().getResponse().getStatus(),
                    () -> as(rohit, withKey(postJson("/api/v1/circles/" + circle + "/expenses", json(
                                    "{'description':'Dinner','amountMinor':10000,'paidByMemberId':%d,'category':'FOOD',"
                                            + "'expenseDate':'2026-11-25','splitType':'EQUAL',"
                                            + "'participants':[{'memberId':%d},{'memberId':%d}]}",
                                    rohitM, rohitM, ashaM))))
                            .andReturn().getResponse().getStatus());
            List<Integer> statuses = inParallel(both);

            assertThat(statuses.get(0)).isEqualTo(204);
            String status = column("SELECT status FROM circle_members WHERE id = ?", ashaM);
            if (statuses.get(1) == 201) {
                // The expense went in first, so she owed when the account closed and her row stays.
                assertThat(status).isEqualTo("ACTIVE");
                assertThat(net(rohit, circle, ashaM)).isEqualTo(-5000);
            } else {
                // The account closed first, so she had left and could not be included.
                assertThat(statuses.get(1)).isEqualTo(400);
                assertThat(status).isEqualTo("LEFT");
                assertThat(count("SELECT COUNT(*) FROM expenses")).isZero();
            }
            assertThat(net(rohit, circle, ashaM) + net(rohit, circle, rohitM)).isZero();
        }
    }
}
