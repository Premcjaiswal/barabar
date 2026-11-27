package com.barabar.recurring;

import com.barabar.circle.CircleDtos.ItemsResponse;
import com.barabar.recurring.RecurringService.RecurringRequest;
import com.barabar.recurring.RecurringService.RecurringResponse;
import com.barabar.security.AuthUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Repeating expenses within a circle (docs/API_SPECIFICATION.md section 8). */
@RestController
@RequestMapping("/api/v1/circles/{circleId}/recurring")
public class RecurringController {

    private final RecurringService recurring;

    public RecurringController(RecurringService recurring) {
        this.recurring = recurring;
    }

    @GetMapping
    public ItemsResponse<RecurringResponse> list(@AuthenticationPrincipal AuthUser caller, @PathVariable long circleId) {
        return new ItemsResponse<>(recurring.list(circleId, caller.id()));
    }

    @PostMapping
    public ResponseEntity<RecurringResponse> create(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @Valid @RequestBody RecurringRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(recurring.create(circleId, caller.id(), body));
    }

    @PutMapping("/{recurringId}")
    public RecurringResponse update(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @PathVariable long recurringId,
            @Valid @RequestBody RecurringRequest body) {
        return recurring.update(circleId, recurringId, caller.id(), body);
    }

    @PostMapping("/{recurringId}/pause")
    public RecurringResponse pause(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long recurringId) {
        return recurring.pause(circleId, recurringId, caller.id());
    }

    @PostMapping("/{recurringId}/resume")
    public RecurringResponse resume(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long recurringId) {
        return recurring.resume(circleId, recurringId, caller.id());
    }

    @DeleteMapping("/{recurringId}")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthUser caller, @PathVariable long circleId, @PathVariable long recurringId) {
        recurring.delete(circleId, recurringId, caller.id());
        return ResponseEntity.noContent().build();
    }
}
