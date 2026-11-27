package com.barabar.recurring;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecurringExpenseRepository extends JpaRepository<RecurringExpense, Long> {

    /** A template is always looked up together with its circle, so an id from another circle finds nothing. */
    Optional<RecurringExpense> findByIdAndCircleId(Long id, Long circleId);

    List<RecurringExpense> findByCircleIdOrderByIdDesc(Long circleId);

    /**
     * What the daily job has to look at, as [template id, circle id] pairs. Only ids, because
     * each template is then loaded and handled in a transaction of its own.
     */
    @Query("select r.id, r.circleId from RecurringExpense r"
            + " where r.status = com.barabar.recurring.RecurringExpense.Status.ACTIVE and r.nextRunDate <= :today"
            + " order by r.id")
    List<Object[]> findDue(@Param("today") LocalDate today);
}
