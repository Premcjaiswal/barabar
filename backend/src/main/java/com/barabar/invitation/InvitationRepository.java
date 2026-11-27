package com.barabar.invitation;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvitationRepository extends JpaRepository<Invitation, Long> {

    Optional<Invitation> findByTokenHash(String tokenHash);

    /** Locks the row so one link cannot be accepted by two people at the same moment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invitation i where i.tokenHash = :hash")
    Optional<Invitation> findByTokenHashForUpdate(@Param("hash") String hash);

    /** Ids of the members in a circle who currently have a link that still works. */
    @Query("select i.memberId from Invitation i where i.circleId = :circleId"
            + " and i.acceptedAt is null and i.revokedAt is null and i.expiresAt > :now")
    Set<Long> memberIdsWithUsableInvitation(@Param("circleId") Long circleId, @Param("now") Instant now);

    /** Retires every outstanding link for one member. Returns how many were retired. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Invitation i set i.revokedAt = :now"
            + " where i.memberId = :memberId and i.acceptedAt is null and i.revokedAt is null")
    int revokeOutstanding(@Param("memberId") Long memberId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Invitation i where i.memberId = :memberId")
    void deleteAllForMember(@Param("memberId") Long memberId);
}
