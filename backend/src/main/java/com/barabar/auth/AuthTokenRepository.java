package com.barabar.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {

    /** Locks the row so a link cannot be used twice by two simultaneous requests. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AuthToken t where t.tokenHash = :hash and t.type = :type")
    Optional<AuthToken> findForUpdate(@Param("hash") String hash, @Param("type") AuthToken.Type type);

    /** Invalidates earlier unused links of one kind, so only the newest email works. */
    @Modifying
    @Query("update AuthToken t set t.usedAt = :now"
            + " where t.userId = :userId and t.type = :type and t.usedAt is null")
    int invalidateOutstanding(
            @Param("userId") Long userId, @Param("type") AuthToken.Type type, @Param("now") Instant now);

    @Modifying
    @Query("delete from AuthToken t where t.userId = :userId")
    int deleteAllForUser(@Param("userId") Long userId);
}
