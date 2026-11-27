package com.barabar.invitation;

import com.barabar.invitation.InvitationService.Accepted;
import com.barabar.invitation.InvitationService.InvitationPreview;
import com.barabar.security.AuthUser;
import com.barabar.security.ClientAddress;
import com.barabar.security.RateLimiter;
import com.barabar.security.RateLimiter.Rule;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Using an invite link. Both endpoints take the token in the request body, never in the
 * path or query string, so it cannot end up in access logs or browser history.
 */
@RestController
@RequestMapping("/api/v1/invitations")
public class InvitationController {

    public record TokenBody(@NotBlank @Size(max = 200) String token) {
    }

    private final InvitationService invitations;
    private final RateLimiter limiter;
    private final ClientAddress clientAddress;

    public InvitationController(InvitationService invitations, RateLimiter limiter, ClientAddress clientAddress) {
        this.clientAddress = clientAddress;
        this.invitations = invitations;
        this.limiter = limiter;
    }

    /** Public. */
    @PostMapping("/preview")
    public InvitationPreview preview(@Valid @RequestBody TokenBody body, HttpServletRequest request) {
        limiter.check(Rule.INVITE_PREVIEW_PER_IP, clientAddress.of(request));
        return invitations.preview(body.token());
    }

    @PostMapping("/accept")
    public Accepted accept(@AuthenticationPrincipal AuthUser caller, @Valid @RequestBody TokenBody body) {
        limiter.check(Rule.INVITE_ACCEPT_PER_USER, Long.toString(caller.id()));
        return invitations.accept(body.token(), caller.id());
    }
}
