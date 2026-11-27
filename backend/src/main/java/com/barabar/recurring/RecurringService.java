package com.barabar.recurring;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.circle.CircleRepository;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.common.error.FieldErrorDetail;
import com.barabar.config.ClockConfig;
import com.barabar.expense.Expense.Category;
import com.barabar.expense.ExpenseDtos.ExpenseRequest;
import com.barabar.expense.ExpenseDtos.ParticipantRequest;
import com.barabar.expense.ExpenseService;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.barabar.recurring.RecurringExpense.Frequency;
import com.barabar.recurring.RecurringExpense.Status;
import com.barabar.split.SplitEngine;
import com.barabar.split.SplitEngine.Participant;
import com.barabar.split.SplitEngine.SplitException;
import com.barabar.split.SplitEngine.SplitType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repeating expenses: the templates people manage, and the creation of the expenses that
 * fall due (docs/ARCHITECTURE.md section 5.8). As with every change to a circle's ledger,
 * each write locks the circle first.
 */
@Service
public class RecurringService {

    /** The expense fields without a date, plus the schedule. The same body creates and replaces a template. */
    public record RecurringRequest(
            @NotBlank(message = "Say what it is for.") @Size(max = 120, message = "Use 120 characters or fewer.")
                    String description,
            @NotNull(message = "Enter an amount.")
                    @Min(value = 1, message = "Enter an amount above ₹0.")
                    @Max(value = 10_000_000_000L, message = "That amount is too large.")
                    Long amountMinor,
            @NotNull(message = "Choose who pays.") Long paidByMemberId,
            @NotNull(message = "Choose a category.") Category category,
            @Size(max = 500, message = "Use 500 characters or fewer.") String note,
            @NotNull(message = "Choose how to split it.") SplitType splitType,
            @NotEmpty(message = "Choose at least one person to split with.")
                    @Size(max = 50, message = "An expense can be split among at most 50 people.")
                    @Valid
                    List<ParticipantRequest> participants,
            @NotNull(message = "Choose how often it repeats.") Frequency frequency,
            /** Required when creating. Ignored when replacing: a schedule that has started keeps its dates. */
            LocalDate startDate,
            LocalDate endDate,
            /** Required when replacing; ignored when creating. */
            Integer version) {

        public RecurringRequest {
            description = description == null ? null : description.trim();
            note = note == null || note.isBlank() ? null : note.trim();
        }
    }

    public record ParticipantResponse(long memberId, String displayName, Long value) {
    }

    public record RecurringResponse(
            long id,
            long circleId,
            String description,
            long amountMinor,
            MemberBrief paidBy,
            Category category,
            String note,
            SplitType splitType,
            List<ParticipantResponse> participants,
            Frequency frequency,
            LocalDate startDate,
            LocalDate endDate,
            /** The date of the next expense it will create. Meaningful while the status is ACTIVE. */
            LocalDate nextRunDate,
            Status status,
            /** True when the system paused it because someone in it has left the circle. */
            boolean needsAttention,
            MemberBrief createdBy,
            boolean canEdit,
            int version) {
    }

    /** At most this many missed occurrences are created in one go; the rest follow on the next run. */
    static final int MAX_CATCH_UP = 120;

    private final RecurringExpenseRepository templates;
    private final RecurringSplitRepository splits;
    private final CircleMemberRepository members;
    private final CircleRepository circles;
    private final CircleAccess access;
    private final ExpenseService expenses;
    private final ActivityService activity;
    private final Clock clock;

    public RecurringService(
            RecurringExpenseRepository templates,
            RecurringSplitRepository splits,
            CircleMemberRepository members,
            CircleRepository circles,
            CircleAccess access,
            ExpenseService expenses,
            ActivityService activity,
            Clock clock) {
        this.templates = templates;
        this.splits = splits;
        this.members = members;
        this.circles = circles;
        this.access = access;
        this.expenses = expenses;
        this.activity = activity;
        this.clock = clock;
    }

    // ---- What people do ----

    @Transactional(readOnly = true)
    public List<RecurringResponse> list(long circleId, long userId) {
        Access a = access.require(circleId, userId);
        List<RecurringExpense> found = templates.findByCircleIdOrderByIdDesc(circleId);
        Map<Long, List<RecurringSplit>> splitsByTemplate = splits
                .findByRecurringIdInOrderByIdAsc(found.stream().map(RecurringExpense::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(RecurringSplit::getRecurringId));
        Map<Long, String> names = memberNames(circleId);
        return found.stream()
                .map(t -> response(t, splitsByTemplate.getOrDefault(t.getId(), List.of()), names, a))
                .toList();
    }

    @Transactional
    public RecurringResponse create(long circleId, long userId, RecurringRequest request) {
        Access a = access.requireLocked(circleId, userId);
        LocalDate today = today();
        if (request.startDate() == null) {
            throw ApiException.invalidField("startDate", "Choose when it starts.");
        }
        if (request.startDate().isBefore(today)) {
            throw ApiException.invalidField("startDate", "A repeating expense starts today or later.");
        }
        Instant now = clock.instant();
        RecurringExpense template = new RecurringExpense(circleId, a.member().getId(), request.startDate(), now);
        apply(template, request, now);
        log(a.member(), template, ActivityLog.Type.RECURRING_CREATED);
        // If it starts today, today's expense exists as soon as the template does.
        createDue(template, today);
        return response(template, a);
    }

    @Transactional
    public RecurringResponse update(long circleId, long recurringId, long userId, RecurringRequest request) {
        Access a = access.requireLocked(circleId, userId);
        RecurringExpense template = editable(circleId, recurringId, a);
        if (request.version() == null) {
            throw ApiException.invalidField("version", "Send the version you loaded.");
        }
        if (request.version() != template.getVersion()) {
            throw new ApiException(
                    ErrorCode.CONFLICT_STALE_VERSION,
                    "This repeating expense was changed by someone else. Reload and try again.");
        }
        Instant now = clock.instant();
        apply(template, request, now);
        // Everyone in it is in the circle again, or apply() would have refused: nothing left to attend to.
        template.clearAttention();
        if (template.getStatus() != Status.PAUSED) {
            if (template.getStatus() == Status.ENDED) {
                // Brought back by a later end date: it carries on from today, without filling in the gap.
                template.skipTo(today(), now);
            }
            // A new end date can finish a schedule or bring a finished one back.
            if (template.isPastEnd()) {
                template.end(now);
            } else {
                template.activate(now);
            }
        }
        templates.saveAndFlush(template);
        log(a.member(), template, ActivityLog.Type.RECURRING_UPDATED);
        return response(template, a);
    }

    @Transactional
    public RecurringResponse pause(long circleId, long recurringId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        RecurringExpense template = editable(circleId, recurringId, a);
        if (template.getStatus() == Status.ACTIVE) {
            template.pause(false, clock.instant());
            templates.saveAndFlush(template);
            log(a.member(), template, ActivityLog.Type.RECURRING_PAUSED);
        }
        return response(template, a);
    }

    /** Starts it again from the next occurrence on or after today. Occurrences missed while paused are not created. */
    @Transactional
    public RecurringResponse resume(long circleId, long recurringId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        RecurringExpense template = editable(circleId, recurringId, a);
        if (template.getStatus() != Status.PAUSED) {
            return response(template, a);
        }
        if (firstMissing(template).isPresent()) {
            throw splitInvalid("Someone in this repeating expense has left the circle. Edit it before resuming.");
        }
        LocalDate today = today();
        Instant now = clock.instant();
        template.skipTo(today, now);
        if (template.isPastEnd()) {
            template.end(now);
            templates.saveAndFlush(template);
            log(null, template, ActivityLog.Type.RECURRING_ENDED);
            return response(template, a);
        }
        template.activate(now);
        templates.saveAndFlush(template);
        log(a.member(), template, ActivityLog.Type.RECURRING_RESUMED);
        createDue(template, today);
        return response(template, a);
    }

    /** Removes the template. The expenses it already created stay, as ordinary expenses. */
    @Transactional
    public void delete(long circleId, long recurringId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        RecurringExpense template = editable(circleId, recurringId, a);
        log(a.member(), template, ActivityLog.Type.RECURRING_DELETED);
        splits.deleteAllForTemplate(template.getId());
        templates.delete(template);
        templates.flush();
    }

    // ---- What the daily job does ----

    /** A template with an occurrence due, and the circle it belongs to. */
    public record Due(long recurringId, long circleId) {
    }

    /** The templates with an occurrence due on or before today. */
    @Transactional(readOnly = true)
    public List<Due> due() {
        return templates.findDue(today()).stream()
                .map(row -> new Due(((Number) row[0]).longValue(), ((Number) row[1]).longValue()))
                .toList();
    }

    /**
     * Creates whatever one template owes, in a transaction of its own. Safe to call at any
     * time, any number of times, from any number of instances: the circle lock makes the
     * calls take turns, and a call that finds nothing due does nothing.
     *
     * The lock must be the first thing this transaction reads. MySQL fixes what a transaction
     * can see at its first ordinary read; taking the lock first means everything read
     * afterwards includes whatever the previous holder of the lock just saved.
     *
     * @return how many expenses were created
     */
    @Transactional
    public int processDue(Due due) {
        if (circles.findLiveForUpdate(due.circleId()).isEmpty()) {
            // The circle has been deleted since the template was listed.
            return 0;
        }
        return templates.findById(due.recurringId())
                .filter(t -> t.getStatus() == Status.ACTIVE)
                .map(t -> createDue(t, today()))
                .orElse(0);
    }

    /** The loop from ARCHITECTURE.md 5.8. The caller holds the circle lock. */
    private int createDue(RecurringExpense template, LocalDate today) {
        if (template.getStatus() != Status.ACTIVE) {
            return 0;
        }
        Instant now = clock.instant();
        int created = 0;
        while (!template.getNextRunDate().isAfter(today) && !template.isPastEnd() && created < MAX_CATCH_UP) {
            Optional<Long> missing = firstMissing(template);
            if (missing.isPresent()) {
                // Do not guess a new split: stop, flag it, and let a person decide.
                template.pause(true, now);
                templates.saveAndFlush(template);
                log(null, template, ActivityLog.Type.RECURRING_NEEDS_ATTENTION);
                return created;
            }
            expenses.createOccurrence(
                    template.getCircleId(), template.getCreatedByMemberId(), template.getId(),
                    asExpense(template, template.getNextRunDate()));
            template.advance(now);
            created++;
        }
        if (template.isPastEnd()) {
            template.end(now);
            log(null, template, ActivityLog.Type.RECURRING_ENDED);
        }
        templates.saveAndFlush(template);
        return created;
    }

    // ---- The one place a template's contents are validated and saved ----

    private void apply(RecurringExpense template, RecurringRequest request, Instant now) {
        long circleId = template.getCircleId();
        if (request.endDate() != null && request.endDate().isBefore(template.getStartDate())) {
            throw ApiException.invalidField("endDate", "The end date can't be before the start date.");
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
        List<SplitEngine.Share> shares;
        try {
            // Run the split now, so a template that could never produce a valid expense is refused up front.
            shares = SplitEngine.split(
                    request.amountMinor(), request.splitType(),
                    request.participants().stream().map(p -> new Participant(p.memberId(), p.value())).toList());
        } catch (SplitException e) {
            throw splitInvalid(e.getMessage());
        }

        template.setDetails(
                request.description(), request.amountMinor(), request.paidByMemberId(), request.category(),
                request.note(), request.splitType(), request.frequency(), request.endDate(), now);
        templates.saveAndFlush(template);
        splits.deleteAllForTemplate(template.getId());
        // Stored as the engine would store them: someone given nothing is not part of the split.
        Map<Long, Long> entered = request.participants().stream()
                .collect(Collectors.toMap(ParticipantRequest::memberId, p -> Optional.ofNullable(p.value()), (x, y) -> x))
                .entrySet().stream()
                .filter(e -> e.getValue().isPresent())
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().get()));
        splits.saveAll(shares.stream()
                .map(s -> new RecurringSplit(template, s.memberId(), entered.get(s.memberId())))
                .toList());
        splits.flush();
    }

    // ---- Helpers ----

    private RecurringExpense editable(long circleId, long recurringId, Access a) {
        RecurringExpense template =
                templates.findByIdAndCircleId(recurringId, circleId).orElseThrow(ApiException::notFound);
        if (!canEdit(a.member(), template)) {
            throw ApiException.forbidden();
        }
        return template;
    }

    private static boolean canEdit(CircleMember you, RecurringExpense template) {
        return you.isAdmin() || template.getCreatedByMemberId().equals(you.getId());
    }

    /** The first person in the template (payer first) who is no longer an active member, if any. */
    private Optional<Long> firstMissing(RecurringExpense template) {
        long circleId = template.getCircleId();
        if (!isActive(circleId, template.getPaidByMemberId())) {
            return Optional.of(template.getPaidByMemberId());
        }
        return splits.findByRecurringIdOrderByIdAsc(template.getId()).stream()
                .map(RecurringSplit::getMemberId)
                .filter(id -> !isActive(circleId, id))
                .findFirst();
    }

    private ExpenseRequest asExpense(RecurringExpense template, LocalDate date) {
        return new ExpenseRequest(
                template.getDescription(), template.getAmountMinor(), template.getPaidByMemberId(),
                template.getCategory(), date, template.getNote(), template.getSplitType(),
                splits.findByRecurringIdOrderByIdAsc(template.getId()).stream()
                        .map(s -> new ParticipantRequest(s.getMemberId(), s.getSplitValue()))
                        .toList(),
                null);
    }

    private boolean isActive(long circleId, Long memberId) {
        return memberId != null
                && members.findByIdAndCircleId(memberId, circleId).filter(CircleMember::isActive).isPresent();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
    }

    private static ApiException splitInvalid(String message) {
        return new ApiException(ErrorCode.SPLIT_INVALID, message, List.of(new FieldErrorDetail("participants", message)));
    }

    /** @param actor the member who did it, or null when the system did */
    private void log(CircleMember actor, RecurringExpense template, ActivityLog.Type type) {
        activity.record(
                template.getCircleId(), actor, type, ActivityLog.EntityType.RECURRING, template.getId(),
                Map.of(
                        "description", template.getDescription(),
                        "amountMinor", template.getAmountMinor(),
                        "frequency", template.getFrequency().name()));
    }

    private Map<Long, String> memberNames(long circleId) {
        return members.findByCircleIdOrderByIdAsc(circleId).stream()
                .collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName, (x, y) -> x));
    }

    private RecurringResponse response(RecurringExpense template, Access a) {
        return response(
                template, splits.findByRecurringIdOrderByIdAsc(template.getId()), memberNames(template.getCircleId()), a);
    }

    private static RecurringResponse response(
            RecurringExpense t, List<RecurringSplit> templateSplits, Map<Long, String> names, Access a) {
        Function<Long, MemberBrief> brief = id -> new MemberBrief(id, names.getOrDefault(id, "Someone"));
        return new RecurringResponse(
                t.getId(),
                t.getCircleId(),
                t.getDescription(),
                t.getAmountMinor(),
                brief.apply(t.getPaidByMemberId()),
                t.getCategory(),
                t.getNote(),
                t.getSplitType(),
                templateSplits.stream()
                        .map(s -> new ParticipantResponse(
                                s.getMemberId(), names.getOrDefault(s.getMemberId(), "Someone"), s.getSplitValue()))
                        .toList(),
                t.getFrequency(),
                t.getStartDate(),
                t.getEndDate(),
                t.getNextRunDate(),
                t.getStatus(),
                t.isNeedsAttention(),
                brief.apply(t.getCreatedByMemberId()),
                canEdit(a.member(), t),
                t.getVersion());
    }
}
