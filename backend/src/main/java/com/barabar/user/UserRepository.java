package com.barabar.user;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleSub(String googleSub);

    boolean existsByEmail(String email);

    boolean existsByIdAndStatus(Long id, User.Status status);

    /** The session counter of an account that is still open; empty for a closed or unknown one. */
    @Query("select u.sessionEpoch from User u where u.id = :id and u.status = com.barabar.user.User.Status.ACTIVE")
    Optional<Integer> findSessionEpochOfActive(@Param("id") Long id);

    /** Locks the row, so two requests changing or closing one account take turns. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findForUpdate(@Param("id") Long id);
}
