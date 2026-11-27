package com.barabar.circle;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.CircleDetail;
import com.barabar.circle.CircleDtos.CircleSummary;
import com.barabar.circle.CircleDtos.CreateCircleRequest;
import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.circle.CircleDtos.MemberResponse;
import com.barabar.circle.CircleDtos.UpdateCircleRequest;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.invitation.InvitationRepository;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import com.barabar.member.MemberLedger;
import com.barabar.user.User;
import com.barabar.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CircleService {

    private final CircleRepository circles;
    private final CircleMemberRepository members;
    private final InvitationRepository invitations;
    private final UserRepository users;
    private final CircleAccess access;
    private final MemberLedger ledger;
    private final ActivityService activity;
    private final Clock clock;

    public CircleService(
            CircleRepository circles,
            CircleMemberRepository members,
            InvitationRepository invitations,
            UserRepository users,
            CircleAccess access,
            MemberLedger ledger,
            ActivityService activity,
            Clock clock) {
        this.circles = circles;
        this.members = members;
        this.invitations = invitations;
        this.users = users;
        this.access = access;
        this.ledger = ledger;
        this.activity = activity;
        this.clock = clock;
    }

    /** Every live circle the caller is an active member of, newest first. */
    @Transactional(readOnly = true)
    public List<CircleSummary> listFor(long userId) {
        Map<Long, CircleMember> mine = members.findByUserIdAndStatus(userId, CircleMember.Status.ACTIVE).stream()
                .collect(Collectors.toMap(CircleMember::getCircleId, Function.identity()));
        if (mine.isEmpty()) {
            return List.of();
        }
        List<Circle> live = circles.findByIdInAndDeletedAtIsNull(mine.keySet());
        Map<Long, List<CircleMember>> membersByCircle = members
                .findByCircleIdInAndStatusOrderByIdAsc(
                        live.stream().map(Circle::getId).toList(), CircleMember.Status.ACTIVE)
                .stream()
                .collect(Collectors.groupingBy(CircleMember::getCircleId));
        return live.stream()
                .sorted(Comparator.comparing(Circle::getId).reversed())
                .map(circle -> summary(circle, mine.get(circle.getId()), membersByCircle.get(circle.getId())))
                .toList();
    }

    @Transactional
    public CircleSummary create(long userId, CreateCircleRequest request) {
        requireKnownIcon(request.icon());
        User user = users.findById(userId).filter(User::isActive).orElseThrow(ApiException::notFound);
        Instant now = clock.instant();
        Circle circle = circles.save(
                new Circle(request.name(), emptyToNull(request.description()), request.icon(), userId, now));
        CircleMember founder = members.save(CircleMember.founder(circle.getId(), userId, user.getName(), now));
        activity.record(
                circle.getId(), founder, ActivityLog.Type.CIRCLE_CREATED, ActivityLog.EntityType.CIRCLE,
                circle.getId(), Map.of("name", circle.getName()));
        return summary(circle, founder, List.of(founder));
    }

    @Transactional(readOnly = true)
    public CircleDetail get(long circleId, long userId) {
        return detail(access.require(circleId, userId), userId);
    }

    @Transactional
    public CircleDetail update(long circleId, long userId, UpdateCircleRequest request) {
        Access a = access.requireLocked(circleId, userId);
        a.requireAdmin();
        Circle circle = a.circle();
        if (request.version() != circle.getVersion()) {
            throw new ApiException(
                    ErrorCode.CONFLICT_STALE_VERSION, "This circle was changed by someone else. Reload and try again.");
        }
        if (request.icon() != null) {
            requireKnownIcon(request.icon());
        }
        circle.update(
                request.name() != null ? request.name() : circle.getName(),
                request.description() != null ? emptyToNull(request.description()) : circle.getDescription(),
                request.icon() != null ? request.icon() : circle.getIcon(),
                request.simplifyDebts() != null ? request.simplifyDebts() : circle.isSimplifyDebts(),
                clock.instant());
        // Flush so the response carries the new version number.
        circles.saveAndFlush(circle);
        activity.record(
                circleId, a.member(), ActivityLog.Type.CIRCLE_UPDATED, ActivityLog.EntityType.CIRCLE, circleId,
                Map.of("name", circle.getName()));
        return detail(a, userId);
    }

    /** Soft delete. The circle disappears for everyone at once; a later job purges it for good. */
    @Transactional
    public void delete(long circleId, long userId, String confirmName) {
        Access a = access.requireLocked(circleId, userId);
        a.requireAdmin();
        if (!a.circle().getName().equals(confirmName == null ? null : confirmName.trim())) {
            throw ApiException.invalidField("confirmName", "That doesn't match the circle's name.");
        }
        a.circle().softDelete(clock.instant());
    }

    // ---- Mapping ----

    private CircleSummary summary(Circle circle, CircleMember you, List<CircleMember> activeMembers) {
        return new CircleSummary(
                circle.getId(),
                circle.getName(),
                circle.getDescription(),
                circle.getIcon(),
                circle.getCurrency(),
                circle.isSimplifyDebts(),
                activeMembers.size(),
                activeMembers.stream().map(m -> new MemberBrief(m.getId(), m.getDisplayName())).toList(),
                ledger.netBalanceMinor(you),
                you.getRole(),
                circle.getVersion());
    }

    private CircleDetail detail(Access a, long userId) {
        Circle circle = a.circle();
        List<CircleMember> all = members.findByCircleIdOrderByIdAsc(circle.getId());
        Set<Long> pending = invitations.memberIdsWithUsableInvitation(circle.getId(), clock.instant());
        Set<Long> gone = members.idsWithDeletedAccount(circle.getId());
        return new CircleDetail(
                circle.getId(),
                circle.getName(),
                circle.getDescription(),
                circle.getIcon(),
                circle.getCurrency(),
                circle.isSimplifyDebts(),
                (int) all.stream().filter(CircleMember::isActive).count(),
                all.stream().map(m -> MemberResponse.from(
                        m, userId, pending.contains(m.getId()), gone.contains(m.getId()))).toList(),
                ledger.netBalanceMinor(a.member()),
                a.member().getRole(),
                a.member().getId(),
                circle.getVersion());
    }

    private static void requireKnownIcon(String icon) {
        if (!Circle.ICONS.contains(icon)) {
            throw ApiException.invalidField("icon", "Choose one of the available icons.");
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
