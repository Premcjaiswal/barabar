package com.barabar.expense;

import com.barabar.common.paging.PageResponse;
import com.barabar.expense.ExpenseDtos.ExpenseRequest;
import com.barabar.expense.ExpenseDtos.ExpenseResponse;
import com.barabar.expense.ExpenseService.Created;
import com.barabar.expense.ExpenseService.ExpenseFilter;
import com.barabar.security.AuthUser;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Expenses within a circle (docs/API_SPECIFICATION.md section 6). */
@RestController
@RequestMapping("/api/v1/circles/{circleId}/expenses")
public class ExpenseController {

    private final ExpenseService expenses;

    public ExpenseController(ExpenseService expenses) {
        this.expenses = expenses;
    }

    @GetMapping
    public PageResponse<ExpenseResponse> list(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Expense.Category category,
            @RequestParam(required = false) Long paidByMemberId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return expenses.list(
                circleId, caller.id(), page, size, new ExpenseFilter(q, category, paidByMemberId, from, to, includeDeleted));
    }

    @PostMapping
    public ResponseEntity<ExpenseResponse> create(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExpenseRequest body) {
        Created created = expenses.create(circleId, caller.id(), idempotencyKey, body);
        // 201 the first time; 200 when the same key is sent again and nothing new was made.
        return ResponseEntity.status(created.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(created.expense());
    }

    @GetMapping("/{expenseId}")
    public ExpenseResponse get(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long expenseId) {
        return expenses.get(circleId, expenseId, caller.id());
    }

    @PutMapping("/{expenseId}")
    public ExpenseResponse update(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @PathVariable long expenseId,
            @Valid @RequestBody ExpenseRequest body) {
        return expenses.update(circleId, expenseId, caller.id(), body);
    }

    @DeleteMapping("/{expenseId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long expenseId) {
        expenses.delete(circleId, expenseId, caller.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{expenseId}/restore")
    public ExpenseResponse restore(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long expenseId) {
        return expenses.restore(circleId, expenseId, caller.id());
    }
}
