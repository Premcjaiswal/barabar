package com.barabar.user;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.Circle;
import com.barabar.circle.CircleRepository;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMember.Role;
import com.barabar.member.CircleMember.Status;
import com.barabar.member.CircleMemberRepository;
import com.barabar.member.MemberLedger;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A person's own account: their profile, and closing the account for good.
 *
 * Closing follows docs/PROJECT_PLAN.md section 3.6. Everything personal is erased, but the
 * person's rows in their circles stay, renamed "Deleted user", so that nobody else's balance
 * changes. A circle they were the only admin of passes to its longest-standing member who
 * has an account, or is deleted when there is no such member.
 */
@Service
public class AccountService {

    /** E.164: a plus sign, then 7 to 15 digits, the first of them not zero. */
    private static final Pattern PHONE = Pattern.compile("\\+[1-9]\\d{6,14}");

    /** How often closing is tried again when the person joined another circle while it was running. */
    private static final int ATTEMPTS = 3;

    public record Outstanding(long circleId, String circleName, long yourNetMinor) {
    }

    public record CircleRef(long id, String name) {
    }

    public record AdminTransfer(long circleId, String circleName, String newAdminName) {
    }

    /** What closing the account would do, for the person to read before they confirm. */
    public record DeletionPreview(
            List<Outstanding> outstanding, List<CircleRef> circlesToBeDeleted, List<AdminTransfer> adminTransfers) {
    }

    /**
     * What happens to a circle's admin role when a member goes.
     *
     * @param heir          the member who becomes admin, if the role passes on
     * @param circleDeleted true when nobody is left who could run the circle
     */
    private record Succession(CircleMember heir, boolean circleDeleted) {

        static final Succession NOT_NEEDED = new Succession(null, false);
    }

    private final UserRepository users;
    private final CircleRepository circles;
    private final CircleMemberRepository members;
    private final MemberLedger ledger;
    private final ActivityService activity;
    private final PasswordEncoder passwords;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public AccountService(
            UserRepository users,
            CircleRepository circles,
            CircleMemberRepository members,
            MemberLedger ledger,
            ActivityService activity,
            PasswordEncoder passwords,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.users = users;
        this.circles = circles;
        this.members = members;
        this.ledger = ledger;
        this.activity = activity;
        this.passwords = passwords;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // ---- Profile ----

    /**
     * Changes the name, the phone number, or both. A field left out stays as it is; an empty
     * phone number removes it. The name used inside each circle is separate and is not touched.
     */
    @Transactional
    public UserResponse updateProfile(long userId, String name, String phone) {
        User user = users.findForUpdate(userId).filter(User::isActive).orElseThrow(AccountService::signedOut);
        Instant now = clock.instant();
        if (name != null) {
            String trimmed = name.trim();
            if (trimmed.isEmpty()) {
                throw ApiException.invalidField("name", "Enter your name.");
            }
            if (trimmed.length() > 80) {
                throw ApiException.invalidField("name", "Use 80 characters or fewer.");
            }
            user.rename(trimmed, now);
        }
        if (phone != null) {
            // People type numbers with spaces and dashes; those carry no meaning.
            String compact = phone.replaceAll("[\\s()-]", "");
            if (compact.isEmpty()) {
                user.setPhone(null, now);
            } else if (PHONE.matcher(compact).matches()) {
                user.setPhone(compact, now);
            } else {
                throw ApiException.invalidField(
                        "phone", "Enter the number with its country code, like +919876543210.");
            }
        }
        return UserResponse.from(user);
    }

    // ---- Closing the account ----

    @Transactional(readOnly = true)
    public DeletionPreview deletionPreview(long userId) {
        List<CircleMember> mine = members.findByUserIdAndStatus(userId, Status.ACTIVE);
        Map<Long, Circle> live = circles
                .findByIdInAndDeletedAtIsNull(mine.stream().map(CircleMember::getCircleId).toList())
                .stream()
                .collect(Collectors.toMap(Circle::getId, Function.identity()));

        List<Outstanding> outstanding = new ArrayList<>();
        List<CircleRef> toBeDeleted = new ArrayList<>();
        List<AdminTransfer> transfers = new ArrayList<>();
        mine.stream().sorted(Comparator.comparing(CircleMember::getCircleId)).forEach(member -> {
            Circle circle = live.get(member.getCircleId());
            if (circle == null) {
                return;
            }
            long net = ledger.netBalanceMinor(member);
            if (net != 0) {
                outstanding.add(new Outstanding(circle.getId(), circle.getName(), net));
            }
            Succession succession = successionFor(member);
            if (succession.circleDeleted()) {
                toBeDeleted.add(new CircleRef(circle.getId(), circle.getName()));
            } else if (succession.heir() != null) {
                transfers.add(new AdminTransfer(circle.getId(), circle.getName(), succession.heir().getDisplayName()));
            }
        });
        return new DeletionPreview(outstanding, toBeDeleted, transfers);
    }

    /**
     * Closes the account. The password (where the account has one) and the typed word are
     * the person's confirmation that they mean it.
     */
    public void delete(long userId, String password, String confirm) {
        if (!"DELETE".equals(confirm)) {
            throw ApiException.invalidField("confirm", "Type DELETE in capitals to confirm.");
        }
        // Checked before any lock is taken: comparing a password is slow on purpose.
        User user = users.findById(userId).filter(User::isActive).orElseThrow(AccountService::signedOut);
        if (user.hasPassword()) {
            if (password == null || password.isEmpty()) {
                throw ApiException.invalidField("password", "Enter your password.");
            }
            if (!passwords.matches(password, user.getPasswordHash())) {
                throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "That password isn't right.");
            }
        }

        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            // Read in a transaction of its own, so the one that does the work can begin with its locks.
            List<Long> circleIds = members.findByUserId(userId).stream()
                    .map(CircleMember::getCircleId).distinct().sorted().toList();
            if (Boolean.TRUE.equals(transaction.execute(status -> close(userId, circleIds)))) {
                return;
            }
        }
        throw new ApiException(
                ErrorCode.CONFLICT_STALE_VERSION, "Your circles changed while we were closing the account. Please try again.");
    }

    /**
     * Does the work, in one transaction. Returns false, having changed nothing, when the
     * person turns out to be in a circle that was not locked.
     */
    private boolean close(long userId, List<Long> circleIds) {
        // The locks come first: MySQL fixes what a transaction can see at its first ordinary
        // read, so reading before locking could act on balances that are already out of date.
        // Circles are locked in id order, like everywhere else one at a time, so two people
        // closing accounts at the same moment cannot block each other for ever.
        Map<Long, Circle> live = new LinkedHashMap<>();
        for (Long circleId : circleIds) {
            circles.findLiveForUpdate(circleId).ifPresent(circle -> live.put(circleId, circle));
        }
        Optional<User> found = users.findForUpdate(userId).filter(User::isActive);
        if (found.isEmpty()) {
            // Another request closed the account while this one waited.
            return true;
        }
        List<CircleMember> rows = members.findByUserId(userId);
        if (rows.stream().anyMatch(row -> !circleIds.contains(row.getCircleId()))) {
            return false;
        }

        Instant now = clock.instant();
        for (CircleMember row : rows) {
            Circle circle = live.get(row.getCircleId());
            if (circle != null && row.isActive()) {
                leave(circle, row, now);
            }
            row.rename(User.DELETED_NAME);
            forgetNameInTimeline(row.getId());
        }
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM auth_tokens WHERE user_id = ?", userId);
        found.get().anonymise(now);
        return true;
    }

    /** Takes the person out of the running of one circle they are active in. */
    private void leave(Circle circle, CircleMember mine, Instant now) {
        long circleId = circle.getId();
        long net = ledger.netBalanceMinor(mine);
        Succession succession = successionFor(mine);
        if (succession.circleDeleted()) {
            circle.softDelete(now);
        } else if (succession.heir() != null) {
            succession.heir().changeRole(Role.ADMIN);
            activity.record(
                    circleId, null, ActivityLog.Type.MEMBER_ROLE_CHANGED, ActivityLog.EntityType.MEMBER,
                    succession.heir().getId(),
                    Map.of("name", succession.heir().getDisplayName(), "role", Role.ADMIN.name()));
        }
        // A repeating expense cannot go on charging someone who is no longer there to agree to it.
        ledger.pauseRecurringFor(mine);
        if (net == 0) {
            mine.depart(Status.LEFT, now);
        } else {
            // Still owed or owing: the row stays in the circle so the others can settle with it,
            // and an admin removes it once it is square.
            mine.changeRole(Role.MEMBER);
        }
        if (!succession.circleDeleted()) {
            activity.record(
                    circleId, null, ActivityLog.Type.ACCOUNT_DELETED, ActivityLog.EntityType.MEMBER, mine.getId(),
                    Map.of("settled", net == 0));
        }
    }

    /** Who runs the circle once this member is gone. Only matters when they are its last admin. */
    private Succession successionFor(CircleMember mine) {
        long circleId = mine.getCircleId();
        if (!mine.isAdmin()
                || members.countByCircleIdAndStatusAndRoleAndUserIdIsNotNull(circleId, Status.ACTIVE, Role.ADMIN) > 1) {
            return Succession.NOT_NEEDED;
        }
        List<CircleMember> candidates = members.accountHoldersExcept(circleId, mine.getId());
        return candidates.isEmpty() ? new Succession(null, true) : new Succession(candidates.get(0), false);
    }

    /**
     * The timeline keeps a copy of names as they were when things happened. Those copies
     * are personal data too, so the person's name is replaced in them.
     */
    private void forgetNameInTimeline(long memberId) {
        String gone = User.DELETED_NAME;
        // JSON_REPLACE changes only keys that are there, so each kind of entry keeps its shape.
        jdbc.update(
                "UPDATE activity_logs SET details = JSON_REPLACE(details, '$.name', ?, '$.from', ?, '$.to', ?)"
                        + " WHERE entity_type = 'MEMBER' AND entity_id = ?",
                gone, gone, gone, memberId);
        jdbc.update(
                "UPDATE activity_logs a JOIN settlements s ON s.id = a.entity_id"
                        + " SET a.details = JSON_REPLACE(a.details, '$.from', ?)"
                        + " WHERE a.entity_type = 'SETTLEMENT' AND s.from_member_id = ?",
                gone, memberId);
        jdbc.update(
                "UPDATE activity_logs a JOIN settlements s ON s.id = a.entity_id"
                        + " SET a.details = JSON_REPLACE(a.details, '$.to', ?)"
                        + " WHERE a.entity_type = 'SETTLEMENT' AND s.to_member_id = ?",
                gone, memberId);
    }

    private static ApiException signedOut() {
        return new ApiException(ErrorCode.UNAUTHENTICATED, "Please sign in again.");
    }
}
