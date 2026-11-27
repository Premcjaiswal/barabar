package com.barabar.settlement;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.common.paging.PageResponse;
import com.barabar.config.ClockConfig;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.barabar.settlement.SettlementDtos.SettlementRequest;
import com.barabar.settlement.SettlementDtos.SettlementResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recording and removing settlements. Like every other change to a circle's ledger, each
 * write locks the circle first and saves its activity entry in the same transaction.
 */
@Service
public class SettlementService {

    public record Created(SettlementResponse settlement, boolean replayed) {
    }

    private static final LocalDate EARLIEST_DATE = LocalDate.of(2000, 1, 1);
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("settledOn"), Sort.Order.desc("id"));
    private static final int MAX_PAGE_SIZE = 100;

    private final SettlementRepository settlements;
    private final CircleMemberRepository members;
    private final CircleAccess access;
    private final ActivityService activity;
    private final Clock clock;

    public SettlementService(
            SettlementRepository settlements,
            CircleMemberRepository members,
            CircleAccess access,
            ActivityService activity,
            Clock clock) {
        this.settlements = settlements;
        this.members = members;
        this.access = access;
        this.activity = activity;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<SettlementResponse> list(long circleId, long userId, int page, int size) {
        Access a = access.require(circleId, userId);
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), NEWEST_FIRST);
        Map<Long, String> names = memberNames(circleId);
        return PageResponse.from(
                settlements.findByCircleIdAndDeletedAtIsNull(circleId, pageable), s -> response(s, names, a));
    }

    /**
     * @param idempotencyKey a client-generated UUID. Sending the same key again in this circle
     *                       returns the settlement the first request recorded instead of a second one.
     */
    @Transactional
    public Created create(long circleId, long userId, String idempotencyKey, SettlementRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED, "Send an Idempotency-Key header with this request.");
        }
        if (!UUID.matcher(idempotencyKey).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The Idempotency-Key header must be a UUID.");
        }
        // Locked before looking for an earlier request with this key, so two identical
        // requests arriving together cannot both conclude "not seen yet".
        Access a = access.requireLocked(circleId, userId);
        Optional<Settlement> earlier = settlements.findByCircleIdAndIdempotencyKey(circleId, idempotencyKey.toLowerCase());
        if (earlier.isPresent()) {
            return new Created(response(earlier.get(), memberNames(circleId), a), true);
        }

        // Looked up by id AND circle: a member of another circle is indistinguishable from no member.
        // Someone who has left may still be named, so that a balance they left behind can be cleared.
        CircleMember from = members.findByIdAndCircleId(request.fromMemberId(), circleId)
                .orElseThrow(() -> ApiException.invalidField("fromMemberId", "Choose someone in this circle as the payer."));
        CircleMember to = members.findByIdAndCircleId(request.toMemberId(), circleId)
                .orElseThrow(() -> ApiException.invalidField("toMemberId", "Choose someone in this circle to be paid."));
        if (from.getId().equals(to.getId())) {
            throw ApiException.invalidField("toMemberId", "Choose two different people.");
        }
        Long you = a.member().getId();
        if (!a.isAdmin() && !you.equals(from.getId()) && !you.equals(to.getId())) {
            // Only an admin may record a payment between two other people.
            throw ApiException.forbidden();
        }
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE));
        // One day of slack, as for expenses, for someone whose clock is ahead of the server's.
        if (request.settledOn().isAfter(today.plusDays(1))) {
            throw ApiException.invalidField("settledOn", "The date can't be in the future.");
        }
        if (request.settledOn().isBefore(EARLIEST_DATE)) {
            throw ApiException.invalidField("settledOn", "Choose a date from the year 2000 onwards.");
        }

        Settlement settlement = settlements.saveAndFlush(new Settlement(
                circleId, from.getId(), to.getId(), request.amountMinor(), request.settledOn(), request.note(), you,
                idempotencyKey.toLowerCase(), clock.instant()));
        Map<Long, String> names = memberNames(circleId);
        log(a, settlement, names, ActivityLog.Type.SETTLEMENT_RECORDED);
        return new Created(response(settlement, names, a), false);
    }

    /** Soft delete: the payment leaves balances and the list but can be restored. */
    @Transactional
    public void delete(long circleId, long settlementId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        Settlement settlement = settlements.findByIdAndCircleId(settlementId, circleId)
                .filter(s -> !s.isDeleted())
                .orElseThrow(ApiException::notFound);
        requireCreatorOrAdmin(a, settlement);
        settlement.softDelete(clock.instant());
        log(a, settlement, memberNames(circleId), ActivityLog.Type.SETTLEMENT_DELETED);
    }

    @Transactional
    public SettlementResponse restore(long circleId, long settlementId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        Settlement settlement = settlements.findByIdAndCircleId(settlementId, circleId)
                .filter(Settlement::isDeleted)
                .orElseThrow(ApiException::notFound);
        requireCreatorOrAdmin(a, settlement);
        settlement.restore();
        Map<Long, String> names = memberNames(circleId);
        log(a, settlement, names, ActivityLog.Type.SETTLEMENT_RESTORED);
        return response(settlement, names, a);
    }

    // ---- Helpers ----

    private static void requireCreatorOrAdmin(Access a, Settlement settlement) {
        if (!canDelete(a, settlement)) {
            throw ApiException.forbidden();
        }
    }

    private static boolean canDelete(Access a, Settlement settlement) {
        return a.isAdmin() || settlement.getCreatedByMemberId().equals(a.member().getId());
    }

    private void log(Access a, Settlement settlement, Map<Long, String> names, ActivityLog.Type type) {
        activity.record(
                settlement.getCircleId(), a.member(), type, ActivityLog.EntityType.SETTLEMENT, settlement.getId(),
                Map.of(
                        "from", names.getOrDefault(settlement.getFromMemberId(), "Someone"),
                        "to", names.getOrDefault(settlement.getToMemberId(), "Someone"),
                        "amountMinor", settlement.getAmountMinor()));
    }

    /** Names of everyone who has ever been in the circle, so departed members still show by name. */
    private Map<Long, String> memberNames(long circleId) {
        return members.findByCircleIdOrderByIdAsc(circleId).stream()
                .collect(Collectors.toMap(CircleMember::getId, CircleMember::getDisplayName, (x, y) -> x));
    }

    private static SettlementResponse response(Settlement settlement, Map<Long, String> names, Access a) {
        Function<Long, MemberBrief> brief = id -> new MemberBrief(id, names.getOrDefault(id, "Someone"));
        return new SettlementResponse(
                settlement.getId(),
                settlement.getCircleId(),
                brief.apply(settlement.getFromMemberId()),
                brief.apply(settlement.getToMemberId()),
                settlement.getAmountMinor(),
                settlement.getSettledOn(),
                settlement.getNote(),
                brief.apply(settlement.getCreatedByMemberId()),
                canDelete(a, settlement),
                settlement.getCreatedAt());
    }
}
