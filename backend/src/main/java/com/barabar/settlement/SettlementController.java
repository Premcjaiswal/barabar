package com.barabar.settlement;

import com.barabar.common.paging.PageResponse;
import com.barabar.security.AuthUser;
import com.barabar.settlement.SettlementDtos.SettlementRequest;
import com.barabar.settlement.SettlementDtos.SettlementResponse;
import com.barabar.settlement.SettlementService.Created;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Settlements within a circle (docs/API_SPECIFICATION.md section 7). */
@RestController
@RequestMapping("/api/v1/circles/{circleId}/settlements")
public class SettlementController {

    private final SettlementService settlements;

    public SettlementController(SettlementService settlements) {
        this.settlements = settlements;
    }

    @GetMapping
    public PageResponse<SettlementResponse> list(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return settlements.list(circleId, caller.id(), page, size);
    }

    @PostMapping
    public ResponseEntity<SettlementResponse> create(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SettlementRequest body) {
        Created created = settlements.create(circleId, caller.id(), idempotencyKey, body);
        // 201 the first time; 200 when the same key is sent again and nothing new was made.
        return ResponseEntity.status(created.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(created.settlement());
    }

    @DeleteMapping("/{settlementId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long settlementId) {
        settlements.delete(circleId, settlementId, caller.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{settlementId}/restore")
    public SettlementResponse restore(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long settlementId) {
        return settlements.restore(circleId, settlementId, caller.id());
    }
}
