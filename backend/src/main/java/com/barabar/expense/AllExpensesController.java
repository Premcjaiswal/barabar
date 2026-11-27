package com.barabar.expense;

import com.barabar.common.paging.PageResponse;
import com.barabar.expense.ExpenseDtos.ExpenseResponse;
import com.barabar.expense.ExpenseService.ExpenseFilter;
import com.barabar.security.AuthUser;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Expenses across all of the caller's circles (docs/API_SPECIFICATION.md section 6). */
@RestController
public class AllExpensesController {

    private final ExpenseService expenses;

    public AllExpensesController(ExpenseService expenses) {
        this.expenses = expenses;
    }

    @GetMapping("/api/v1/expenses")
    public PageResponse<ExpenseResponse> list(
            @AuthenticationPrincipal AuthUser caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Expense.Category category,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return expenses.listAcrossCircles(
                caller.id(), page, size, new ExpenseFilter(q, category, null, from, to, includeDeleted));
    }
}
