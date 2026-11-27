package com.barabar.expense;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ExpenseRepository extends JpaRepository<Expense, Long>, JpaSpecificationExecutor<Expense> {

    /** An expense is always looked up together with its circle, so an id from another circle finds nothing. */
    Optional<Expense> findByIdAndCircleId(Long id, Long circleId);

    Optional<Expense> findByCircleIdAndIdempotencyKey(Long circleId, String idempotencyKey);
}
