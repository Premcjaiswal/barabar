package com.barabar.overview;

import com.barabar.overview.OverviewService.Overview;
import com.barabar.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OverviewController {

    private final OverviewService overview;

    public OverviewController(OverviewService overview) {
        this.overview = overview;
    }

    @GetMapping("/api/v1/overview")
    public Overview overview(@AuthenticationPrincipal AuthUser caller) {
        return overview.forUser(caller.id());
    }
}
