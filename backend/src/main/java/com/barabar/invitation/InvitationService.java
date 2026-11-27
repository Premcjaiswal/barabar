package com.barabar.invitation;

import com.barabar.activity.ActivityLog;
import com.barabar.activity.ActivityService;
import com.barabar.circle.Circle;
import com.barabar.circle.CircleAccess;
import com.barabar.circle.CircleAccess.Access;
import com.barabar.circle.CircleRepository;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.config.AppProperties;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMember.Status;
import com.barabar.member.CircleMemberRepository;
import com.barabar.member.MemberLedger;
import com.barabar.security.SecureTokens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invite links (docs/ARCHITECTURE.md section 6.4). A link is a 256-bit random token that is
 * stored only as a hash, works once, lasts seven days and can be revoked. It is delivered in
 * the URL fragment and travels to the server only in request bodies, never in a path.
 */
@Service
public class InvitationService {

    static final Duration TTL = Duration.ofDays(7);

    public record CreatedInvitation(String inviteUrl, Instant expiresAt) {
    }

    public record InvitationPreview(String circleName, String invitedName, String invitedBy, int memberCount) {
    }

    public record Accepted(long circleId) {
    }

    private final InvitationRepository invitations;
    private final CircleRepository circles;
    private final CircleMemberRepository members;
    private final CircleAccess access;
    private final MemberLedger ledger;
    private final ActivityService activity;
    private final Clock clock;
    private final String appOrigin;

    public InvitationService(
            InvitationRepository invitations,
            CircleRepository circles,
            CircleMemberRepository members,
            CircleAccess access,
            MemberLedger ledger,
            ActivityService activity,
            Clock clock,
            AppProperties properties) {
        this.invitations = invitations;
        this.circles = circles;
        this.members = members;
        this.access = access;
        this.ledger = ledger;
        this.activity = activity;
        this.clock = clock;
        this.appOrigin = properties.appOrigin();
    }

    /** Creates the link for one placeholder, replacing any earlier link for them. */
    @Transactional
    public CreatedInvitation create(long circleId, long memberId, long userId) {
        Access a = access.requireLocked(circleId, userId);
        CircleMember target = placeholder(circleId, memberId);
        Instant now = clock.instant();
        invitations.revokeOutstanding(target.getId(), now);

        String raw = SecureTokens.generate();
        Instant expiresAt = now.plus(TTL);
        invitations.save(new Invitation(
                circleId, target.getId(), SecureTokens.hash(raw), a.member().getId(), expiresAt, now));
        return new CreatedInvitation(appOrigin + "/join#t=" + raw, expiresAt);
    }

    @Transactional
    public void revoke(long circleId, long memberId, long userId) {
        access.requireLocked(circleId, userId);
        CircleMember target = members.findByIdAndCircleId(memberId, circleId).orElseThrow(ApiException::notFound);
        invitations.revokeOutstanding(target.getId(), clock.instant());
    }

    /** What an invited person sees before joining. Public: possession of the link is the credential. */
    @Transactional(readOnly = true)
    public InvitationPreview preview(String rawToken) {
        Invitation invitation = invitations.findByTokenHash(SecureTokens.hash(rawToken))
                .filter(i -> i.isUsableAt(clock.instant()))
                .orElseThrow(InvitationService::unusable);
        Circle circle = circles.findByIdAndDeletedAtIsNull(invitation.getCircleId())
                .orElseThrow(InvitationService::unusable);
        CircleMember invited = claimable(invitation).orElseThrow(InvitationService::unusable);
        String invitedBy = members.findById(invitation.getCreatedByMemberId())
                .map(CircleMember::getDisplayName).orElse("Someone");
        int memberCount = (int) members.countByCircleIdAndStatus(circle.getId(), Status.ACTIVE);
        return new InvitationPreview(circle.getName(), invited.getDisplayName(), invitedBy, memberCount);
    }

    /** The signed-in user claims the placeholder the link was made for. */
    @Transactional
    public Accepted accept(String rawToken, long userId) {
        Instant now = clock.instant();
        Invitation invitation = invitations.findByTokenHashForUpdate(SecureTokens.hash(rawToken))
                .filter(i -> i.isUsableAt(now))
                .orElseThrow(InvitationService::unusable);
        long circleId = invitation.getCircleId();
        circles.findLiveForUpdate(circleId).orElseThrow(InvitationService::unusable);
        CircleMember placeholder = claimable(invitation).orElseThrow(InvitationService::unusable);

        Optional<CircleMember> earlier = members.findByCircleIdAndUserId(circleId, userId);
        if (earlier.filter(CircleMember::isActive).isPresent()) {
            throw new ApiException(ErrorCode.ALREADY_MEMBER, "You're already in this circle.");
        }

        CircleMember joined;
        if (earlier.isEmpty()) {
            placeholder.linkUser(userId, now);
            invitation.accept(userId, now);
            joined = placeholder;
        } else if (ledger.isReferenced(placeholder)) {
            // They were here before, and the placeholder already carries expenses. Keep both
            // histories: the old row stays as a departed member, and they continue as the placeholder.
            earlier.get().unlinkUser();
            members.saveAndFlush(earlier.get());
            placeholder.linkUser(userId, now);
            invitation.accept(userId, now);
            joined = placeholder;
        } else {
            // They were here before and the placeholder is empty: bring their old row back instead.
            invitations.deleteAllForMember(placeholder.getId());
            members.deleteById(placeholder.getId());
            members.flush();
            joined = members.findByCircleIdAndUserId(circleId, userId).orElseThrow();
            joined.reactivate(now);
        }

        activity.record(
                circleId, joined, ActivityLog.Type.MEMBER_JOINED, ActivityLog.EntityType.MEMBER, joined.getId(),
                Map.of("name", joined.getDisplayName()));
        return new Accepted(circleId);
    }

    // ---- Helpers ----

    /** The invited member, if it is still an unclaimed, active placeholder. */
    private Optional<CircleMember> claimable(Invitation invitation) {
        return members.findByIdAndCircleId(invitation.getMemberId(), invitation.getCircleId())
                .filter(m -> m.isActive() && !m.hasAccount());
    }

    private CircleMember placeholder(long circleId, long memberId) {
        CircleMember target = members.findByIdAndCircleId(memberId, circleId).filter(CircleMember::isActive)
                .orElseThrow(ApiException::notFound);
        if (target.hasAccount()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "They have already joined, so they don't need a link.");
        }
        return target;
    }

    private static ApiException unusable() {
        return new ApiException(
                ErrorCode.INVITATION_UNUSABLE, "This invite link has expired, was already used, or was cancelled.");
    }
}
