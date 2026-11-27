package com.barabar.expense;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.Circle;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.circle.CircleRepository;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.common.error.FieldErrorDetail;
import com.barabar.common.paging.PageResponse;
import com.barabar.config.ClockConfig;
import com.barabar.expense.ExpenseDtos.ExpenseRequest;
import com.barabar.expense.ExpenseDtos.ExpenseResponse;
import com.barabar.expense.ExpenseDtos.ParticipantRequest;
import com.barabar.expense.ExpenseDtos.SplitResponse;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.barabar.split.SplitEngine;
import com.barabar.split.SplitEngine.Participant;
import com.barabar.split.SplitEngine.Share;
import com.barabar.split.SplitEngine.SplitException;
import java.time.Clock;
import java.time.Instant;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording, changing and removing expenses. Every write locks the circle first, so writes
 * in one circle happen one at a time, and saves the expense, its shares and its activity
 * entry in a single transaction (docs/ARCHITECTURE.md section 5.9).
 */
@Service
public class ExpenseService {

    public record Created(ExpenseResponse expense, boolean replayed) {
    }

    /** What a list request may narrow by. A field left null does not filter. */
    public record ExpenseFilter(
            String q, Expense.Category category, Long paidByMemberId, LocalDate from, LocalDate to, boolean includeDeleted) {

        public static final int MAX_QUERY_LENGTH = 60;

        public ExpenseFilter {
            q = q == null || q.isBlank() ? null : q.trim();
        }

        public static ExpenseFilter none(boolean includeDeleted) {
            return new ExpenseFilter(null, null, null, null, null, includeDeleted);
        }

        void validate() {
            if (q != null && q.length() > MAX_QUERY_LENGTH) {
                throw ApiException.invalidField("q", "Search for 60 characters or fewer.");
            }
            if (from != null && to != null && to.isBefore(from)) {
                throw ApiException.invalidField("to", "The end date can't be before the start date.");
            }
        }
    }

    private static final LocalDate EARLIEST_DATE = LocalDate.of(2000, 1, 1);
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("id"));
    private static final int MAX_PAGE_SIZE = 100;

    private final ExpenseRepository expenses;
    private final ExpenseSplitRepository splits;
    private final CircleMemberRepository members;
    private final CircleRepository circles;
    private final CircleAccess access;
    private final ActivityService activity;
    private final Clock clock;

    public ExpenseService(
            ExpenseRepository expenses,
            ExpenseSplitRepository splits,
            CircleMemberRepository members,
            CircleRepository circles,
            CircleAccess access,
            ActivityService activity,
            Clock clock) {
        this.expenses = expenses;
        this.splits = splits;
        this.members = members;
        this.circles = circles;
        this.access = access;
        this.activity = activity;
        this.clock = clock;
    }

    // ---- Reading ----

    /** One circle's expenses, newest first. */
    @Transactional(readOnly = true)
    public PageResponse<ExpenseResponse> list(long circleId, long userId, int page, int size, ExpenseFilter filter) {
        Access a = access.require(circleId, userId);
        filter.validate();
        return search(
                List.of(circleId), filter, page, size,
                Map.of(circleId, a.member()), Map.of(circleId, a.circle().getName()));
    }

    /** Expenses across every circle the caller is in, newest first. A payer filter makes no sense here and is ignored. */
    @Transactional(readOnly = true)
    public PageResponse<ExpenseResponse> listAcrossCircles(long userId, int page, int size, ExpenseFilter filter) {
        filter.validate();
        // Membership decides visibility: only circles the caller is an active member of, and not deleted ones.
        Map<Long, CircleMember> mine = members.findByUserIdAndStatus(userId, CircleMember.Status.ACTIVE).stream()
                .collect(Collectors.toMap(CircleMember::getCircleId, Function.identity()));
        Map<Long, String> circleNames = circles.findByIdInAndDeletedAtIsNull(mine.keySet()).stream()
                .collect(Collectors.toMap(Circle::getId, Circle::getName));
        return search(
                circleNames.keySet(),
                new ExpenseFilter(filter.q(), filter.category(), null, filter.from(), filter.to(), filter.includeDeleted()),
                page, size, mine, circleNames);
    }

    private PageResponse<ExpenseResponse> search(
            Collection<Long> circleIds,
            ExpenseFilter filter,
            int page,
            int size,
            Map<Long, CircleMember> you,
            Map<Long, String> circleNames) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), NEWEST_FIRST);
        if (circleIds.isEmpty()) {
            return PageResponse.from(Page.<Expense>empty(pageable), e -> null);
        }
        Page<Expense> found = expenses.findAll(matching(circleIds, filter), pageable);

        // Member ids are unique across circles, so one map of names serves a page that spans several.
        Map<Long, String> names = members.findByCircleIdIn(circleIds).stream()
                .collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName, (x, y) -> x));
        Map<Long, List<ExpenseSplit>> splitsByExpense = splits
                .findByExpenseIdInOrderByIdAsc(found.getContent().stream().map(Expense::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(ExpenseSplit::getExpenseId));
        return PageResponse.from(
                found,
                e -> response(
                        e, splitsByExpense.getOrDefault(e.getId(), List.of()), names, you.get(e.getCircleId()),
                        circleNames.get(e.getCircleId())));
    }

    private static Specification<Expense> matching(Collection<Long> circleIds, ExpenseFilter filter) {
        return (expense, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(expense.get("circleId").in(circleIds));
            if (!filter.includeDeleted()) {
                all.add(cb.isNull(expense.get("deletedAt")));
            }
            if (filter.q() != null) {
                // The text is matched literally: the pattern characters in it are escaped.
                String literal = filter.q().toLowerCase().replace("!", "!!").replace("%", "!%").replace("_", "!_");
                all.add(cb.like(cb.lower(expense.get("description")), "%" + literal + "%", '!'));
            }
            if (filter.category() != null) {
                all.add(cb.equal(expense.get("category"), filter.category()));
            }
            if (filter.paidByMemberId() != null) {
                all.add(cb.equal(expense.get("paidByMemberId"), filter.paidByMemberId()));
            }
            if (filter.from() != null) {
                all.add(cb.greaterThanOrEqualTo(expense.get("expenseDate"), filter.from()));
            }
            if (filter.to() != null) {
                all.add(cb.lessThanOrEqualTo(expense.get("expenseDate"), filter.to()));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(long circleId, long expenseId, long userId) {
        Access a = access.require(circleId, userId);
        Expense expense = expenses.findByIdAndCircleId(expenseId, circleId).orElseThrow(ApiException::notFound);
        return response(expense, a);
    }

    // ---- Writing ----

    /**
     * @param idempotencyKey a client-generated UUID. Sending the same key again in this circle
     *                       returns the expense the first request created instead of a second one.
     */
    @Transactional
    public Created create(long circleId, long userId, String idempotencyKey, ExpenseRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED, "Send an Idempotency-Key header with this request.");
        }
        if (!UUID.matcher(idempotencyKey).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The Idempotency-Key header must be a UUID.");
        }
        // The lock is taken before looking for an earlier request with this key, so two
        // identical requests arriving together cannot both conclude "not seen yet".
        Access a = access.requireLocked(circleId, userId);
        Optional<Expense> earlier = expenses.findByCircleIdAndIdempotencyKey(circleId, idempotencyKey.toLowerCase());
        if (earlier.isPresent()) {
            return new Created(response(earlier.get(), a), true);
        }

        Instant now = clock.instant();
        Expense expense = new Expense(circleId, a.member().getId(), idempotencyKey.toLowerCase(), now);
        apply(expense, request, now);
        log(a, expense, ActivityLog.Type.EXPENSE_ADDED);
        return new Created(response(expense, a), false);
    }

    /**
     * Creates one occurrence of a repeating expense. Called by RecurringService, which already
     * holds the circle's lock; the same validation and split engine apply as for any expense.
     * The activity entry has no actor: the system did it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void createOccurrence(long circleId, long createdByMemberId, long recurringId, ExpenseRequest request) {
        Instant now = clock.instant();
        Expense expense = new Expense(circleId, createdByMemberId, null, now);
        expense.linkToRecurring(recurringId);
        apply(expense, request, now);
        activity.record(
                circleId, null, ActivityLog.Type.EXPENSE_ADDED, ActivityLog.EntityType.EXPENSE, expense.getId(),
                Map.of("description", expense.getDescription(), "amountMinor", expense.getAmountMinor(), "repeating", true));
    }

    @Transactional
    public ExpenseResponse update(long circleId, long expenseId, long userId, ExpenseRequest request) {
        Access a = access.requireLocked(circleId, userId);
        Expense expense = liveExpense(circleId, expenseId);
        requireCreatorOrAdmin(a, expense);
        if (request.version() == null) {
            throw ApiException.invalidField("version", "Send the version you loaded.");
        }
        if (request.version() != expense.getVersion()) {
            throw new ApiException(
                    ErrorCode.CONFLICT_STALE_VERSION, "This expense was changed by someone else. Reload and try again.");
        }
        if (expense.getRecurringId() != null && !request.expenseDate().equals(expense.getExpenseDate())) {
            // Each repeating expense may have one expense per date. Once someone moves this one to
            // another date it stops being "the occurrence for that date" and becomes an ordinary expense.
            expense.detachFromRecurring();
        }
        apply(expense, request, clock.instant());
        log(a, expense, ActivityLog.Type.EXPENSE_UPDATED);
        return response(expense, a);
    }

    /** Soft delete: the expense leaves balances and lists but can be restored. */
    @Transactional
    public void delete(long circleId, long expenseId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        Expense expense = liveExpense(circleId, expenseId);
        requireCreatorOrAdmin(a, expense);
        expense.softDelete(a.member().getId(), clock.instant());
        log(a, expense, ActivityLog.Type.EXPENSE_DELETED);
    }

    @Transactional
    public ExpenseResponse restore(long circleId, long expenseId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        Expense expense = expenses.findByIdAndCircleId(expenseId, circleId)
                .filter(Expense::isDeleted)
                .orElseThrow(ApiException::notFound);
        requireCreatorOrAdmin(a, expense);

        // It returns to the ledger as it was, so everyone in it must still be in the circle.
        List<ExpenseSplit> current = splits.findByExpenseIdOrderByIdAsc(expenseId);
        boolean everyoneStillHere = isActive(circleId, expense.getPaidByMemberId())
                && current.stream().allMatch(s -> isActive(circleId, s.getMemberId()));
        if (!everyoneStillHere) {
            throw splitInvalid("Someone in this expense has left the circle, so it can't be restored as it was.");
        }
        expense.restore(clock.instant());
        expenses.saveAndFlush(expense);
        log(a, expense, ActivityLog.Type.EXPENSE_RESTORED);
        return response(expense, a);
    }

    // ---- The one place an expense's contents are validated and saved ----

    private void apply(Expense expense, ExpenseRequest request, Instant now) {
        long circleId = expense.getCircleId();

        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        if (request.expenseDate().isAfter(today.plusDays(1))) {
            throw ApiException.invalidField("expenseDate", "The date can't be in the future.");
        }
        if (request.expenseDate().isBefore(EARLIEST_DATE)) {
            throw ApiException.invalidField("expenseDate", "Choose a date from the year 2000 onwards.");
        }
        // Looked up by id AND circle: a member of another circle is indistinguishable from no member.
        if (!isActive(circleId, request.paidByMemberId())) {
            throw ApiException.invalidField("paidByMemberId", "Choose someone in this circle as the payer.");
        }
        for (ParticipantRequest p : request.participants()) {
            if (!isActive(circleId, p.memberId())) {
                throw splitInvalid("Everyone in the split must be in this circle.");
            }
        }

        List<Share> shares;
        try {
            shares = SplitEngine.split(
                    request.amountMinor(),
                    request.splitType(),
                    request.participants().stream().map(p -> new Participant(p.memberId(), p.value())).toList());
        } catch (SplitException e) {
            throw splitInvalid(e.getMessage());
        }
        long total = shares.stream().mapToLong(Share::shareMinor).sum();
        if (total != request.amountMinor()) {
            // The engine guarantees this; a ledger is the wrong place to take that on trust.
            throw new IllegalStateException("Split shares sum to " + total + ", expected " + request.amountMinor());
        }

        expense.setDetails(
                request.description(),
                request.amountMinor(),
                request.paidByMemberId(),
                request.category(),
                request.expenseDate(),
                request.note(),
                request.splitType(),
                now);
        // Flush so a new expense has its id, and an edited one its new version, before the shares are written.
        expenses.saveAndFlush(expense);
        splits.deleteAllForExpense(expense.getId());
        splits.saveAll(shares.stream()
                .map(s -> new ExpenseSplit(expense, s.memberId(), s.shareMinor(), s.splitValue()))
                .toList());
        splits.flush();
    }

    // ---- Helpers ----

    private Expense liveExpense(long circleId, long expenseId) {
        return expenses.findByIdAndCircleId(expenseId, circleId)
                .filter(e -> !e.isDeleted())
                .orElseThrow(ApiException::notFound);
    }

    private boolean isActive(long circleId, Long memberId) {
        return memberId != null
                && members.findByIdAndCircleId(memberId, circleId).filter(CircleMember::isActive).isPresent();
    }

    private static void requireCreatorOrAdmin(Access a, Expense expense) {
        if (!canEdit(a.member(), expense)) {
            throw ApiException.forbidden();
        }
    }

    private static boolean canEdit(CircleMember you, Expense expense) {
        return you.isAdmin() || expense.getCreatedByMemberId().equals(you.getId());
    }

    private static ApiException splitInvalid(String message) {
        return new ApiException(ErrorCode.SPLIT_INVALID, message, List.of(new FieldErrorDetail("participants", message)));
    }

    private void log(Access a, Expense expense, ActivityLog.Type type) {
        activity.record(
                expense.getCircleId(), a.member(), type, ActivityLog.EntityType.EXPENSE, expense.getId(),
                Map.of("description", expense.getDescription(), "amountMinor", expense.getAmountMinor()));
    }

    /** Names of everyone who has ever been in the circle, so departed members still show by name. */
    private Map<Long, String> memberNames(long circleId) {
        return members.findByCircleIdOrderByIdAsc(circleId).stream()
                .collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName, (x, y) -> x));
    }

    private ExpenseResponse response(Expense expense, Access a) {
        return response(
                expense, splits.findByExpenseIdOrderByIdAsc(expense.getId()), memberNames(expense.getCircleId()),
                a.member(), a.circle().getName());
    }

    private static ExpenseResponse response(
            Expense expense, List<ExpenseSplit> expenseSplits, Map<Long, String> names, CircleMember you,
            String circleName) {
        long yourMemberId = you.getId();
        long yourShare = expenseSplits.stream()
                .filter(s -> s.getMemberId() == yourMemberId)
                .mapToLong(ExpenseSplit::getShareMinor)
                .sum();
        long yourNet = (expense.getPaidByMemberId() == yourMemberId ? expense.getAmountMinor() : 0) - yourShare;
        Function<Long, MemberBrief> brief = id -> new MemberBrief(id, names.getOrDefault(id, "Someone"));
        return new ExpenseResponse(
                expense.getId(),
                expense.getCircleId(),
                circleName,
                expense.getDescription(),
                expense.getAmountMinor(),
                brief.apply(expense.getPaidByMemberId()),
                expense.getCategory(),
                expense.getExpenseDate(),
                expense.getNote(),
                expense.getSplitType(),
                expense.getRecurringId(),
                expenseSplits.stream()
                        .map(s -> new SplitResponse(
                                s.getMemberId(), names.getOrDefault(s.getMemberId(), "Someone"), s.getShareMinor(),
                                s.getSplitValue()))
                        .toList(),
                yourShare,
                yourNet,
                brief.apply(expense.getCreatedByMemberId()),
                canEdit(you, expense),
                expense.getVersion(),
                expense.getCreatedAt(),
                expense.getUpdatedAt(),
                expense.getDeletedAt());
    }
}
