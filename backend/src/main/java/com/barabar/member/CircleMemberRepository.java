package com.barabar.member;

import com.barabar.member.CircleMember.Role;
import com.barabar.member.CircleMember.Status;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CircleMemberRepository extends JpaRepository<CircleMember, Long> {

    /** A member is always looked up together with its circle, so an id from another circle finds nothing. */
    Optional<CircleMember> findByIdAndCircleId(Long id, Long circleId);

    Optional<CircleMember> findByCircleIdAndUserId(Long circleId, Long userId);

    Optional<CircleMember> findByCircleIdAndUserIdAndStatus(Long circleId, Long userId, Status status);

    List<CircleMember> findByCircleIdOrderByIdAsc(Long circleId);

    List<CircleMember> findByCircleIdIn(Collection<Long> circleIds);

    List<CircleMember> findByCircleIdInAndStatusOrderByIdAsc(Collection<Long> circleIds, Status status);

    List<CircleMember> findByUserIdAndStatus(Long userId, Status status);

    /** Every row a person has ever had, in any circle and any state. */
    List<CircleMember> findByUserId(Long userId);

    /**
     * Rows in a circle whose account has since been deleted. Such a row stays, so the ledger
     * keeps adding up, but it is no longer a person who can sign in.
     */
    @Query("select m.id from CircleMember m, User u where m.circleId = :circleId and u.id = m.userId"
            + " and u.status = com.barabar.user.User.Status.DELETED")
    Set<Long> idsWithDeletedAccount(@Param("circleId") Long circleId);

    /** Active members who can sign in, longest-standing first, leaving one member out. */
    @Query("select m from CircleMember m, User u where m.circleId = :circleId and u.id = m.userId"
            + " and m.status = com.barabar.member.CircleMember.Status.ACTIVE"
            + " and u.status = com.barabar.user.User.Status.ACTIVE and m.id <> :excludeId"
            + " order by m.joinedAt asc, m.id asc")
    List<CircleMember> accountHoldersExcept(@Param("circleId") Long circleId, @Param("excludeId") Long excludeId);

    long countByCircleIdAndStatus(Long circleId, Status status);

    long countByCircleIdAndStatusAndRoleAndUserIdIsNotNull(Long circleId, Status status, Role role);

    @Query("select count(m) > 0 from CircleMember m where m.circleId = :circleId"
            + " and m.status = com.barabar.member.CircleMember.Status.ACTIVE"
            + " and lower(m.displayName) = lower(:name) and (:excludeId is null or m.id <> :excludeId)")
    boolean activeNameTaken(
            @Param("circleId") Long circleId, @Param("name") String name, @Param("excludeId") Long excludeId);
}
