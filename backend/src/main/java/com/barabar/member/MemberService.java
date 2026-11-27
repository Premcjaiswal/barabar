package com.barabar.member;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleDtos.MemberResponse;
import com.barabar.circle.CircleDtos.UpdateMemberRequest;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.invitation.InvitationRepository;
import com.barabar.member.CircleMember.Role;
import com.barabar.member.CircleMember.Status;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who is in a circle and what they may do. The permission table is in docs/PROJECT_PLAN.md section 4. */
@Service
public class MemberService {

    public static final int MAX_ACTIVE_MEMBERS = 50;

    private final CircleMemberRepository members;
    private final InvitationRepository invitations;
    private final CircleAccess access;
    private final MemberLedger ledger;
    private final ActivityService activity;
    private final Clock clock;

    public MemberService(
            CircleMemberRepository members,
            InvitationRepository invitations,
            CircleAccess access,
            MemberLedger ledger,
            ActivityService activity,
            Clock clock) {
        this.members = members;
        this.invitations = invitations;
        this.access = access;
        this.ledger = ledger;
        this.activity = activity;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> list(long circleId, long userId) {
        access.require(circleId, userId);
        Set<Long> pending = invitations.memberIdsWithUsableInvitation(circleId, clock.instant());
        Set<Long> gone = members.idsWithDeletedAccount(circleId);
        return members.findByCircleIdOrderByIdAsc(circleId).stream()
                .map(m -> MemberResponse.from(m, userId, pending.contains(m.getId()), gone.contains(m.getId())))
                .toList();
    }

    /** Adds a person by name. They can be included in expenses at once and claim the spot later. */
    @Transactional
    public MemberResponse addPlaceholder(long circleId, long userId, String displayName) {
        Access a = access.requireLocked(circleId, userId);
        if (members.countByCircleIdAndStatus(circleId, Status.ACTIVE) >= MAX_ACTIVE_MEMBERS) {
            throw new ApiException(
                    ErrorCode.MEMBER_LIMIT_REACHED, "A circle can have at most " + MAX_ACTIVE_MEMBERS + " people.");
        }
        requireFreeName(circleId, displayName, null);
        CircleMember added = members.save(CircleMember.placeholder(circleId, displayName, clock.instant()));
        activity.record(
                circleId, a.member(), ActivityLog.Type.MEMBER_ADDED, ActivityLog.EntityType.MEMBER, added.getId(),
                Map.of("name", displayName));
        return MemberResponse.from(added, userId, false, false);
    }

    @Transactional
    public MemberResponse update(long circleId, long memberId, long userId, UpdateMemberRequest request) {
        Access a = access.requireLocked(circleId, userId);
        CircleMember target = activeMember(circleId, memberId);
        boolean self = target.getId().equals(a.member().getId());
        boolean accountDeleted = members.idsWithDeletedAccount(circleId).contains(memberId);

        if (request.displayName() != null && !request.displayName().equals(target.getDisplayName())) {
            if (!self && !a.isAdmin()) {
                throw ApiException.forbidden();
            }
            requireFreeName(circleId, request.displayName(), target.getId());
            String before = target.getDisplayName();
            target.rename(request.displayName());
            activity.record(
                    circleId, a.member(), ActivityLog.Type.MEMBER_RENAMED, ActivityLog.EntityType.MEMBER,
                    target.getId(), Map.of("from", before, "to", request.displayName()));
        }

        if (request.role() != null && request.role() != target.getRole()) {
            a.requireAdmin();
            if (request.role() == Role.ADMIN && (!target.hasAccount() || accountDeleted)) {
                throw ApiException.invalidField("role", "Only someone who has joined can be an admin.");
            }
            if (request.role() == Role.MEMBER) {
                requireAnotherAdmin(circleId, target);
            }
            target.changeRole(request.role());
            activity.record(
                    circleId, a.member(), ActivityLog.Type.MEMBER_ROLE_CHANGED, ActivityLog.EntityType.MEMBER,
                    target.getId(), Map.of("name", target.getDisplayName(), "role", request.role().name()));
        }

        boolean pending = invitations.memberIdsWithUsableInvitation(circleId, clock.instant()).contains(memberId);
        return MemberResponse.from(target, userId, pending, accountDeleted);
    }

    /** Leaving (the caller removes themself) or removal by an admin. Both need a settled balance. */
    @Transactional
    public void remove(long circleId, long memberId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        CircleMember target = activeMember(circleId, memberId);
        boolean self = target.getId().equals(a.member().getId());
        if (!self) {
            a.requireAdmin();
        }
        if (ledger.netBalanceMinor(target) != 0) {
            throw new ApiException(
                    ErrorCode.BALANCE_NOT_ZERO,
                    self ? "Settle up before you leave." : "They need to be settled up before they can be removed.");
        }
        requireAnotherAdmin(circleId, target);

        Instant now = clock.instant();
        String name = target.getDisplayName();
        if (!target.hasAccount() && !ledger.isReferenced(target)) {
            // An unclaimed placeholder that nothing refers to leaves no history worth keeping.
            invitations.deleteAllForMember(target.getId());
            members.delete(target);
            members.flush();
            activity.record(
                    circleId, a.member(), ActivityLog.Type.MEMBER_REMOVED, ActivityLog.EntityType.MEMBER, memberId,
                    Map.of("name", name));
            return;
        }
        invitations.revokeOutstanding(target.getId(), now);
        // Repeating expenses that include them cannot run any more; they are paused and flagged.
        ledger.pauseRecurringFor(target);
        // The bulk update above cleared the persistence context; load the row again before changing it.
        CircleMember fresh = activeMember(circleId, memberId);
        fresh.depart(self ? Status.LEFT : Status.REMOVED, now);
        activity.record(
                circleId, self ? fresh : a.member(),
                self ? ActivityLog.Type.MEMBER_LEFT : ActivityLog.Type.MEMBER_REMOVED,
                ActivityLog.EntityType.MEMBER, memberId, Map.of("name", name));
    }

    // ---- Rules ----

    private CircleMember activeMember(long circleId, long memberId) {
        return members.findByIdAndCircleId(memberId, circleId).filter(CircleMember::isActive)
                .orElseThrow(ApiException::notFound);
    }

    private void requireFreeName(long circleId, String name, Long excludeMemberId) {
        if (members.activeNameTaken(circleId, name, excludeMemberId)) {
            throw ApiException.invalidField("displayName", "Someone in this circle already has that name.");
        }
    }

    /** A circle must keep at least one admin who has an account. */
    private void requireAnotherAdmin(long circleId, CircleMember leavingOrDemoted) {
        if (!leavingOrDemoted.isAdmin() || !leavingOrDemoted.hasAccount()) {
            return;
        }
        long admins = members.countByCircleIdAndStatusAndRoleAndUserIdIsNotNull(circleId, Status.ACTIVE, Role.ADMIN);
        if (admins <= 1) {
            throw new ApiException(
                    ErrorCode.LAST_ADMIN, "A circle needs an admin. Make someone else an admin first, or delete the circle.");
        }
    }
}
