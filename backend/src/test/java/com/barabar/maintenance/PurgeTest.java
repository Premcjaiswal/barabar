package com.barabar.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The nightly purges, against MySQL: what is erased, when, and what is left alone. */
class PurgeTest extends IntegrationTest {

    private static final List<String> CIRCLE_TABLES = List.of(
            "activity_logs", "invitations", "recurring_expense_splits", "recurring_expenses", "expense_splits",
            "expenses", "settlements", "circle_members");

    @Autowired
    private PurgeJob job;

    @Autowired
    private PurgeService purge;

    private Signed asha;
    private Signed rohit;

    @BeforeEach
    void people() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Shah", "rohit@example.com");
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private int rows(String table, long circleId) {
        return count("SELECT COUNT(*) FROM " + table + " WHERE circle_id = ?", circleId);
    }

    private MockHttpServletRequestBuilder withKey(MockHttpServletRequestBuilder request) {
        return request.header("Idempotency-Key", UUID.randomUUID().toString());
    }

    /**
     * A circle with a row in every table a circle can own: two people with accounts, one
     * without, an open and an accepted invitation, a live and a deleted expense, a settlement,
     * a repeating expense that has produced an expense, and the activity all that wrote.
     */
    private long busyCircle(String name) throws Exception {
        long circle = createCircle(asha, name);
        long ashaM = jdbc.queryForObject(
                "SELECT id FROM circle_members WHERE circle_id = ? AND user_id = ?", Long.class, circle, asha.userId());
        long rohitM = join(asha, circle, rohit, "Rohit");
        long meeraM = addPerson(asha, circle, "Meera");
        inviteToken(asha, circle, meeraM);

        String expense = json(
                "{'description':'Dinner','amountMinor':90000,'paidByMemberId':%d,'category':'FOOD',"
                        + "'expenseDate':'2026-11-25','splitType':'EQUAL',"
                        + "'participants':[{'memberId':%d},{'memberId':%d},{'memberId':%d}]}",
                ashaM, ashaM, rohitM, meeraM);
        String base = "/api/v1/circles/" + circle;
        as(asha, withKey(postJson(base + "/expenses", expense))).andExpect(status().isCreated());
        long second = idOf(as(rohit, withKey(postJson(base + "/expenses", expense)))
                .andExpect(status().isCreated()).andReturn());
        as(rohit, delete(base + "/expenses/" + second)).andExpect(status().isNoContent());
        as(rohit, withKey(postJson(base + "/settlements", json(
                        "{'fromMemberId':%d,'toMemberId':%d,'amountMinor':30000,'settledOn':'2026-11-25'}", rohitM, ashaM))))
                .andExpect(status().isCreated());
        as(asha, postJson(base + "/recurring", json(
                        "{'description':'Rent','amountMinor':3000000,'paidByMemberId':%d,'category':'HOME',"
                                + "'splitType':'EQUAL','participants':[{'memberId':%d},{'memberId':%d}],"
                                + "'frequency':'MONTHLY','startDate':'2026-11-25'}",
                        ashaM, ashaM, rohitM)))
                .andExpect(status().isCreated());

        for (String table : CIRCLE_TABLES) {
            assertThat(rows(table, circle)).as(table).isPositive();
        }
        assertThat(count("SELECT COUNT(*) FROM expenses WHERE circle_id = ? AND recurring_id IS NOT NULL", circle))
                .isEqualTo(1);
        return circle;
    }

    private void deleteCircle(long circle, String name) throws Exception {
        as(asha, delete("/api/v1/circles/" + circle)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'confirmName':'%s'}", name)))
                .andExpect(status().isNoContent());
    }

    @Test
    void aDeletedCircleIsKeptForThirtyDaysAndThenErasedWithEverythingInIt() throws Exception {
        long gone = busyCircle("Goa 2026");
        long kept = busyCircle("Flat 4B");
        deleteCircle(gone, "Goa 2026");

        clock.advance(Duration.ofDays(30).minusMinutes(1));
        job.run();
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ?", gone)).isEqualTo(1);
        for (String table : CIRCLE_TABLES) {
            assertThat(rows(table, gone)).as(table).isPositive();
        }

        clock.advance(Duration.ofMinutes(2));
        job.run();
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ?", gone)).isZero();
        for (String table : CIRCLE_TABLES) {
            assertThat(rows(table, gone)).as(table).isZero();
        }

        // The other circle, and the people themselves, are untouched.
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ? AND deleted_at IS NULL", kept)).isEqualTo(1);
        for (String table : CIRCLE_TABLES) {
            assertThat(rows(table, kept)).as(table).isPositive();
        }
        assertThat(count("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE'")).isEqualTo(2);

        Signed again = login("asha@example.com", PASSWORD);
        as(again, get("/api/v1/circles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].name").value("Flat 4B"));
        as(again, get("/api/v1/circles/" + kept + "/balances")).andExpect(status().isOk());
    }

    @Test
    void aLiveCircleIsNeverErasedHoweverOldItIs() throws Exception {
        long circle = busyCircle("Goa 2026");
        clock.advance(Duration.ofDays(400));

        job.run();

        assertThat(purge.circlesDue()).isEmpty();
        assertThat(purge.purgeCircle(circle)).isFalse();
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ?", circle)).isEqualTo(1);
        assertThat(rows("expenses", circle)).isEqualTo(3);
    }

    @Test
    void aCircleDeletedBecauseItsOnlyAdminClosedTheirAccountIsErasedTheSameWay() throws Exception {
        long circle = createCircle(asha, "Solo");
        addPerson(asha, circle, "Meera");
        as(asha, delete("/api/v1/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'password':'%s','confirm':'DELETE'}", PASSWORD)))
                .andExpect(status().isNoContent());
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ? AND deleted_at IS NOT NULL", circle)).isEqualTo(1);

        clock.advance(Duration.ofDays(31));
        job.run();

        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ?", circle)).isZero();
        assertThat(rows("circle_members", circle)).isZero();
        // The anonymised account row stays: it holds nothing personal.
        assertThat(jdbc.queryForObject("SELECT name FROM users WHERE id = ?", String.class, asha.userId()))
                .isEqualTo("Deleted user");
    }

    @Test
    void tokensAndInvitationsAreErasedThirtyDaysAfterTheyExpireAndNotBefore() throws Exception {
        long circle = createCircle(asha, "Goa 2026");
        long meeraM = addPerson(asha, circle, "Meera");
        inviteToken(asha, circle, meeraM);
        mvc.perform(postJson("/api/v1/auth/forgot-password", json("{'email':'asha@example.com'}")));
        assertThat(count("SELECT COUNT(*) FROM refresh_tokens")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM auth_tokens")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM invitations")).isEqualTo(1);

        // One of each expired 29 days ago, the rest 31 days ago.
        jdbc.update("UPDATE refresh_tokens SET expires_at = ? WHERE user_id = ?", ago(31), asha.userId());
        jdbc.update("UPDATE refresh_tokens SET expires_at = ? WHERE user_id = ?", ago(29), rohit.userId());
        jdbc.update("UPDATE auth_tokens SET expires_at = ? WHERE user_id = ?", ago(31), asha.userId());
        jdbc.update("UPDATE auth_tokens SET expires_at = ? WHERE user_id = ?", ago(29), rohit.userId());
        jdbc.update("UPDATE invitations SET expires_at = ?", ago(29));

        job.run();
        assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ?", asha.userId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = ?", rohit.userId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM auth_tokens WHERE user_id = ?", asha.userId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM auth_tokens WHERE user_id = ?", rohit.userId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM invitations")).isEqualTo(1);

        jdbc.update("UPDATE invitations SET expires_at = ?", ago(31));
        job.run();
        assertThat(count("SELECT COUNT(*) FROM invitations")).isZero();
        // The person the invitation was for is still in the circle.
        assertThat(count("SELECT COUNT(*) FROM circle_members WHERE id = ?", meeraM)).isEqualTo(1);
    }

    @Test
    void runningItAgainAndAgainChangesNothingMore() throws Exception {
        long gone = busyCircle("Goa 2026");
        deleteCircle(gone, "Goa 2026");
        clock.advance(Duration.ofDays(31));

        job.run();
        int users = count("SELECT COUNT(*) FROM users");
        job.run();
        job.run();

        assertThat(count("SELECT COUNT(*) FROM circles")).isZero();
        assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(users);
    }

    @Test
    void twoRunsAtTheSameMomentEraseACircleOnceWithoutAnError() throws Exception {
        long gone = busyCircle("Goa 2026");
        deleteCircle(gone, "Goa 2026");
        clock.advance(Duration.ofDays(31));

        List<Boolean> results = inParallel(4, () -> purge.purgeCircle(gone));

        assertThat(results).containsExactlyInAnyOrder(true, false, false, false);
        assertThat(count("SELECT COUNT(*) FROM circles WHERE id = ?", gone)).isZero();
    }

    private java.time.LocalDateTime ago(int days) {
        return java.time.LocalDateTime.ofInstant(clock.instant().minus(Duration.ofDays(days)), java.time.ZoneOffset.UTC);
    }
}
