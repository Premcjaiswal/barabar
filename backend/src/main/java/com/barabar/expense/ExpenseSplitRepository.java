package com.barabar.expense;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExpenseSplitRepository extends JpaRepository<ExpenseSplit, Long> {

    List<ExpenseSplit> findByExpenseIdOrderByIdAsc(Long expenseId);

    List<ExpenseSplit> findByExpenseIdInOrderByIdAsc(Collection<Long> expenseIds);

    @Modifying(flushAutomatically = true)
    @Query("delete from ExpenseSplit s where s.expenseId = :expenseId")
    void deleteAllForExpense(@Param("expenseId") Long expenseId);
}
