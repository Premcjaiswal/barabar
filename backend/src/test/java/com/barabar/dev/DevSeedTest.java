package com.barabar.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.circle.CircleService;
import com.barabar.expense.ExpenseService;
import com.barabar.invitation.InvitationService;
import com.barabar.member.MemberService;
import com.barabar.settlement.SettlementService;
import com.barabar.support.IntegrationTest;
import com.barabar.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

/** The development sample data. The seed bean only exists under the "dev" profile, so the test builds it itself. */
class DevSeedTest extends IntegrationTest {

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private CircleService circles;

    @Autowired
    private MemberService members;

    @Autowired
    private InvitationService invitations;

    @Autowired
    private ExpenseService expenses;

    @Autowired
    private SettlementService settlements;

    @Autowired
    private com.barabar.recurring.RecurringService recurring;

    private DevSeed seed(boolean enabled) {
        return new DevSeed(users, passwords, circles, members, invitations, expenses, settlements, recurring, clock, enabled);
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    @Test
    void seedsAWorldThatCanBeLoggedIntoAndWhoseBooksBalance() throws Exception {
        seed(true).run(null);

        assertThat(count("SELECT COUNT(*) FROM users WHERE email_verified_at IS NOT NULL")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM circles")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM circle_members WHERE user_id IS NULL")).isEqualTo(2);
        assertThat(count("SELECT COUNT(DISTINCT split_type) FROM expenses")).isEqualTo(4);
        assertThat(count("SELECT COUNT(*) FROM settlements")).isEqualTo(1);
        // Two repeating expenses; the one that starts today has already produced its first expense.
        assertThat(count("SELECT COUNT(*) FROM recurring_expenses WHERE status = 'ACTIVE'")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM expenses WHERE recurring_id IS NOT NULL")).isEqualTo(1);
        // Every expense's shares add up to its amount.
        assertThat(count("SELECT COUNT(*) FROM expenses e WHERE e.amount_minor <>"
                        + " (SELECT SUM(s.share_minor) FROM expense_splits s WHERE s.expense_id = e.id)"))
                .isZero();

        Signed asha = login("asha@barabar.localhost", DevSeed.PASSWORD);
        as(asha, get("/api/v1/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.circles", hasSize(2)))
                .andExpect(jsonPath("$.recentExpenses", hasSize(5)));
        as(asha, get("/api/v1/activity")).andExpect(jsonPath("$.items[0].type").exists());
        Signed meera = login("meera@barabar.localhost", DevSeed.PASSWORD);
        as(meera, get("/api/v1/circles")).andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void doesNothingWhenThereIsAlreadyDataOrWhenSwitchedOff() throws Exception {
        seed(false).run(null);
        assertThat(count("SELECT COUNT(*) FROM users")).isZero();

        register("Someone Real", "real@example.com");
        seed(true).run(null);
        assertThat(count("SELECT COUNT(*) FROM users")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM circles")).isZero();
    }
}
