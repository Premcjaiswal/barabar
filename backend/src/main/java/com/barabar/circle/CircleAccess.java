package com.barabar.circle;

import com.barabar.common.error.ApiException;
import com.barabar.member.CircleMember;
import com.barabar.member.CircleMemberRepository;
import org.springframework.stereotype.Component;

/**
 * The single gate to everything inside a circle. Every circle-scoped service method starts
 * here, so "who may see or change this circle" is decided in exactly one place.
 *
 * A caller who is not an active member gets 404, the same answer as for a circle that does
 * not exist, so the API never confirms that a circle is there.
 */
@Component
public class CircleAccess {

    /** A caller's standing in a circle: the circle itself and their own member row. */
    public record Access(Circle circle, CircleMember member) {

        public boolean isAdmin() {
            return member.isAdmin();
        }

        /** 403 for a member who is not an admin. */
        public void requireAdmin() {
            if (!isAdmin()) {
                throw ApiException.forbidden();
            }
        }
    }

    private final CircleRepository circles;
    private final CircleMemberRepository members;

    public CircleAccess(CircleRepository circles, CircleMemberRepository members) {
        this.circles = circles;
        this.members = members;
    }

    /** For reads. */
    public Access require(long circleId, long userId) {
        Circle circle = circles.findByIdAndDeletedAtIsNull(circleId).orElseThrow(ApiException::notFound);
        return new Access(circle, activeMember(circleId, userId));
    }

    /**
     * For changes to membership or the ledger. Locks the circle row first, so two such
     * changes in one circle run one after the other (docs/ARCHITECTURE.md section 5.9).
     * Must be called inside a transaction.
     */
    public Access requireLocked(long circleId, long userId) {
        Circle circle = circles.findLiveForUpdate(circleId).orElseThrow(ApiException::notFound);
        return new Access(circle, activeMember(circleId, userId));
    }

    private CircleMember activeMember(long circleId, long userId) {
        return members.findByCircleIdAndUserIdAndStatus(circleId, userId, CircleMember.Status.ACTIVE)
                .orElseThrow(ApiException::notFound);
    }
}
