package com.barabar.dev;

import com.barabar.circle.CircleDtos.CreateCircleRequest;
import com.barabar.circle.CircleService;
import com.barabar.config.ClockConfig;
import com.barabar.expense.Expense.Category;
import com.barabar.expense.ExpenseDtos.ExpenseRequest;
import com.barabar.expense.ExpenseDtos.ParticipantRequest;
import com.barabar.expense.ExpenseService;
import com.barabar.invitation.InvitationService;
import com.barabar.member.MemberService;
import com.barabar.recurring.RecurringExpense.Frequency;
import com.barabar.recurring.RecurringService;
import com.barabar.recurring.RecurringService.RecurringRequest;
import com.barabar.settlement.SettlementDtos.SettlementRequest;
import com.barabar.settlement.SettlementService;
import com.barabar.split.SplitEngine.SplitType;
import com.barabar.user.User;
import com.barabar.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Sample data for local development, so the application can be shown working straight
 * after start-up: three people, two circles with someone who has not joined yet, expenses
 * of every split type, one settlement and two repeating expenses.
 *
 * It runs only under the "dev" profile and only into an empty database, and it goes
 * through the same services as real requests, so everything it creates obeys the same rules.
 * Set SEED_DEMO_DATA=false to start with an empty database instead.
 */
@Component
@Profile("dev")
public class DevSeed implements ApplicationRunner {

    /** For local development only. The accounts exist nowhere else. */
    public static final String PASSWORD = "barabar-demo-2026";

    private static final Logger log = LoggerFactory.getLogger(DevSeed.class);

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final CircleService circles;
    private final MemberService members;
    private final InvitationService invitations;
    private final ExpenseService expenses;
    private final SettlementService settlements;
    private final RecurringService recurring;
    private final Clock clock;
    private final boolean enabled;

    public DevSeed(
            UserRepository users,
            PasswordEncoder passwords,
            CircleService circles,
            MemberService members,
            InvitationService invitations,
            ExpenseService expenses,
            SettlementService settlements,
            RecurringService recurring,
            Clock clock,
            @org.springframework.beans.factory.annotation.Value("${SEED_DEMO_DATA:true}") boolean enabled) {
        this.users = users;
        this.passwords = passwords;
        this.circles = circles;
        this.members = members;
        this.invitations = invitations;
        this.expenses = expenses;
        this.settlements = settlements;
        this.recurring = recurring;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || users.count() > 0) {
            return;
        }
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        long asha = user("Asha Rao", "asha@barabar.localhost");
        long rohit = user("Rohit Verma", "rohit@barabar.localhost");
        long meera = user("Meera Iyer", "meera@barabar.localhost");

        // A trip: Asha runs it, Rohit and Meera have joined, Kabir has only been added by name.
        long goa = circles.create(asha, new CreateCircleRequest("Goa 2026", "Four days by the sea", "sun")).id();
        long ashaInGoa = circles.get(goa, asha).yourMemberId();
        long rohitInGoa = join(goa, asha, rohit, "Rohit");
        long meeraInGoa = join(goa, asha, meera, "Meera");
        long kabirInGoa = members.addPlaceholder(goa, asha, "Kabir").id();

        spend(goa, asha, "Villa for four nights", 18_400_00, ashaInGoa, Category.HOME, today.minusDays(6), SplitType.EQUAL,
                people(ashaInGoa, null, rohitInGoa, null, meeraInGoa, null, kabirInGoa, null));
        spend(goa, rohit, "Seafood dinner at the shack", 4_800_00, rohitInGoa, Category.FOOD, today.minusDays(5), SplitType.EXACT,
                people(ashaInGoa, 1_500_00L, rohitInGoa, 1_300_00L, meeraInGoa, 900_00L, kabirInGoa, 1_100_00L));
        spend(goa, meera, "Scooter hire", 3_600_00, meeraInGoa, Category.TRAVEL, today.minusDays(4), SplitType.PERCENT,
                people(ashaInGoa, 2500L, rohitInGoa, 2500L, meeraInGoa, 5000L));
        spend(goa, asha, "Groceries for the villa", 2_750_50, ashaInGoa, Category.SHOPPING, today.minusDays(3), SplitType.SHARES,
                people(ashaInGoa, 100L, rohitInGoa, 200L, meeraInGoa, 100L, kabirInGoa, 150L));
        settlements.create(
                goa, rohit, UUID.randomUUID().toString(),
                new SettlementRequest(rohitInGoa, ashaInGoa, 2_000_00L, today.minusDays(1), "UPI"));

        // A flat: Rohit runs it, Asha has joined, Neha has only been added by name.
        long flat = circles.create(rohit, new CreateCircleRequest("Flat 4B", "Rent and bills", "home")).id();
        long rohitInFlat = circles.get(flat, rohit).yourMemberId();
        long ashaInFlat = join(flat, rohit, asha, "Asha");
        long nehaInFlat = members.addPlaceholder(flat, rohit, "Neha").id();

        spend(flat, rohit, "Electricity bill", 3_210_00, rohitInFlat, Category.HOME, today.minusDays(8), SplitType.EQUAL,
                people(rohitInFlat, null, ashaInFlat, null, nehaInFlat, null));
        spend(flat, asha, "Broadband", 999_00, ashaInFlat, Category.HOME, today.minusDays(2), SplitType.EQUAL,
                people(rohitInFlat, null, ashaInFlat, null, nehaInFlat, null));
        spend(flat, asha, "Movie night", 1_260_00, ashaInFlat, Category.ENTERTAINMENT, today, SplitType.EQUAL,
                people(rohitInFlat, null, ashaInFlat, null));

        // A repeating expense that starts today, so its first expense is already there, and one that starts later.
        recurring.create(flat, rohit, new RecurringRequest(
                "Rent", 24_000_00L, rohitInFlat, Category.HOME, null, SplitType.EQUAL,
                people(rohitInFlat, null, ashaInFlat, null, nehaInFlat, null), Frequency.MONTHLY, today, null, null));
        recurring.create(flat, asha, new RecurringRequest(
                "Cleaning", 1_500_00L, ashaInFlat, Category.HOME, null, SplitType.EQUAL,
                people(rohitInFlat, null, ashaInFlat, null), Frequency.WEEKLY, today.plusDays(3), null, null));

        log.info("Seeded sample data. Log in as asha@barabar.localhost, rohit@barabar.localhost or"
                + " meera@barabar.localhost; the shared development password is in DevSeed.PASSWORD and the README.");
    }

    private long user(String name, String email) {
        Instant now = clock.instant();
        User user = new User(name, email, now);
        user.setPasswordHash(passwords.encode(PASSWORD), now);
        user.markEmailVerified(now);
        return users.save(user).getId();
    }

    /** Adds someone by name, makes their invite link, and has the real person claim it. */
    private long join(long circleId, long adminUserId, long joinerUserId, String name) {
        long memberId = members.addPlaceholder(circleId, adminUserId, name).id();
        String link = invitations.create(circleId, memberId, adminUserId).inviteUrl();
        invitations.accept(link.substring(link.indexOf("#t=") + 3), joinerUserId);
        return memberId;
    }

    private void spend(
            long circleId, long byUserId, String description, long amountMinor, long paidByMemberId, Category category,
            LocalDate date, SplitType type, List<ParticipantRequest> participants) {
        expenses.create(
                circleId, byUserId, UUID.randomUUID().toString(),
                new ExpenseRequest(description, amountMinor, paidByMemberId, category, date, null, type, participants, null));
    }

    private static List<ParticipantRequest> people(Object... memberIdsAndValues) {
        List<ParticipantRequest> list = new java.util.ArrayList<>();
        for (int i = 0; i < memberIdsAndValues.length; i += 2) {
            list.add(new ParticipantRequest((Long) memberIdsAndValues[i], (Long) memberIdsAndValues[i + 1]));
        }
        return list;
    }
}
