package com.barabar.circle;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CircleRepository extends JpaRepository<Circle, Long> {

    Optional<Circle> findByIdAndDeletedAtIsNull(Long id);

    List<Circle> findByIdInAndDeletedAtIsNull(Collection<Long> ids);

    /**
     * Takes a row lock on the circle. Every operation that changes who is in a circle, or
     * (from Phase 4) its ledger, starts with this, so such changes happen one at a time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Circle c where c.id = :id and c.deletedAt is null")
    Optional<Circle> findLiveForUpdate(@Param("id") Long id);
}
