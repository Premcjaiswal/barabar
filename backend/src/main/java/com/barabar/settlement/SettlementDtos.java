package com.barabar.settlement;

import com.barabar.circle.CircleDtos.MemberBrief;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;

/** Request and response bodies for settlements (docs/API_SPECIFICATION.md section 7). */
public final class SettlementDtos {

    private SettlementDtos() {
    }

    public record SettlementRequest(
            @NotNull(message = "Choose who paid.") Long fromMemberId,
            @NotNull(message = "Choose who was paid.") Long toMemberId,
            @NotNull(message = "Enter an amount.")
                    @Min(value = 1, message = "Enter an amount above ₹0.")
                    @Max(value = 10_000_000_000L, message = "That amount is too large.")
                    Long amountMinor,
            @NotNull(message = "Choose a date.") LocalDate settledOn,
            @Size(max = 200, message = "Use 200 characters or fewer.") String note) {

        public SettlementRequest {
            note = note == null || note.isBlank() ? null : note.trim();
        }
    }

    public record SettlementResponse(
            long id,
            long circleId,
            MemberBrief from,
            MemberBrief to,
            long amountMinor,
            LocalDate settledOn,
            String note,
            MemberBrief createdBy,
            boolean canDelete,
            Instant createdAt) {
    }
}
