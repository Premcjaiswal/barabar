package com.barabar.activity.feed;

import com.barabar.activity.feed.ActivityFeedService.ActivityPage;
import com.barabar.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The activity timeline (docs/API_SPECIFICATION.md section 9). */
@RestController
public class ActivityController {

    private final ActivityFeedService feed;

    public ActivityController(ActivityFeedService feed) {
        this.feed = feed;
    }

    @GetMapping("/api/v1/activity")
    public ActivityPage all(
            @AuthenticationPrincipal AuthUser caller,
            @RequestParam(required = false) Long before,
            @RequestParam(required = false) Integer limit) {
        return feed.forUser(caller.id(), before, limit);
    }

    @GetMapping("/api/v1/circles/{circleId}/activity")
    public ActivityPage circle(
            @AuthenticationPrincipal AuthUser caller,
            @PathVariable long circleId,
            @RequestParam(required = false) Long before,
            @RequestParam(required = false) Integer limit) {
        return feed.forCircle(circleId, caller.id(), before, limit);
    }
}
