package com.barabar.balance;

import com.barabar.balance.BalanceService.BalancesResponse;
import com.barabar.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A circle's balances (docs/API_SPECIFICATION.md section 7). */
@RestController
public class BalanceController {

    private final BalanceService balances;

    public BalanceController(BalanceService balances) {
        this.balances = balances;
    }

    @GetMapping("/api/v1/circles/{circleId}/balances")
    public BalancesResponse balances(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestParam(required = false) String mode) {
        return balances.balances(circleId, caller.id(), mode);
    }
}
