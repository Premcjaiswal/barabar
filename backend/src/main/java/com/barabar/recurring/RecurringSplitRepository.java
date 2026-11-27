package com.barabar.recurring;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecurringSplitRepository extends JpaRepository<RecurringSplit, Long> {

    List<RecurringSplit> findByRecurringIdOrderByIdAsc(Long recurringId);

    List<RecurringSplit> findByRecurringIdInOrderByIdAsc(Collection<Long> recurringIds);

    @Modifying(flushAutomatically = true)
    @Query("delete from RecurringSplit s where s.recurringId = :recurringId")
    void deleteAllForTemplate(@Param("recurringId") Long recurringId);
}
