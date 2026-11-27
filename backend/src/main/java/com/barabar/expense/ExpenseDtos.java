package com.barabar.expense;

import com.barabar.circle.CircleDtos.MemberBrief;
import com.barabar.split.SplitEngine.SplitType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Request and response bodies for expenses (docs/API_SPECIFICATION.md sections 1.6 and 6). */
public final class ExpenseDtos {

    private ExpenseDtos() {
    }

    public record ParticipantRequest(@NotNull(message = "Choose a person.") Long memberId, Long value) {
    }

    /**
     * The same body creates and replaces an expense. There is no field for a person's share:
     * the server always computes shares itself from these inputs.
     */
    public record ExpenseRequest(
            @NotBlank(message = "Say what it was for.") @Size(max = 120, message = "Use 120 characters or fewer.")
                    String description,
            @NotNull(message = "Enter an amount.")
                    @Min(value = 1, message = "Enter an amount above ₹0.")
                    @Max(value = 10_000_000_000L, message = "That amount is too large.")
                    Long amountMinor,
            @NotNull(message = "Choose who paid.") Long paidByMemberId,
            @NotNull(message = "Choose a category.") Expense.Category category,
            @NotNull(message = "Choose a date.") LocalDate expenseDate,
            @Size(max = 500, message = "Use 500 characters or fewer.") String note,
            @NotNull(message = "Choose how to split it.") SplitType splitType,
            @NotEmpty(message = "Choose at least one person to split with.")
                    @Size(max = 50, message = "An expense can be split among at most 50 people.")
                    @Valid
                    List<ParticipantRequest> participants,
            /** Required when replacing an expense; ignored when creating one. */
            Integer version) {

        public ExpenseRequest {
            description = description == null ? null : description.trim();
            note = note == null || note.isBlank() ? null : note.trim();
        }
    }

    public record SplitResponse(long memberId, String displayName, long shareMinor, Long splitValue) {
    }

    public record ExpenseResponse(
            long id,
            long circleId,
            /** So a list that spans circles can say where each expense belongs. */
            String circleName,
            String description,
            long amountMinor,
            MemberBrief paidBy,
            Expense.Category category,
            LocalDate expenseDate,
            String note,
            SplitType splitType,
            /** The repeating expense that created this one, or null. */
            Long recurringId,
            List<SplitResponse> splits,
            /** The caller's own share, 0 when they are not part of the split. */
            long yourShareMinor,
            /** What the caller lent (positive) or borrowed (negative) through this expense. */
            long yourNetMinor,
            MemberBrief createdBy,
            boolean canEdit,
            int version,
            Instant createdAt,
            Instant updatedAt,
            Instant deletedAt) {
    }
}
