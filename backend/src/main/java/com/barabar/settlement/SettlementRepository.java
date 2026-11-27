package com.barabar.settlement;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

    /** A settlement is always looked up together with its circle, so an id from another circle finds nothing. */
    Optional<Settlement> findByIdAndCircleId(Long id, Long circleId);

    Optional<Settlement> findByCircleIdAndIdempotencyKey(Long circleId, String idempotencyKey);

    Page<Settlement> findByCircleIdAndDeletedAtIsNull(Long circleId, Pageable pageable);
}
