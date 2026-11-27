package com.barabar.user;

import com.barabar.auth.AuthService;
import com.barabar.auth.RefreshCookies;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.security.AuthUser;
import com.barabar.security.RateLimiter;
import com.barabar.security.RateLimiter.Rule;
import com.barabar.user.AccountService.DeletionPreview;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in person's own account (docs/API_SPECIFICATION.md section 3). */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    /** Either field may be left out; what is left out is not changed. */
    public record UpdateProfileRequest(@Size(max = 200) String name, @Size(max = 40) String phone) {
    }

    public record ChangePasswordRequest(
            @Size(max = 200) String currentPassword,
            @NotBlank(message = "Choose a password.") @Size(max = 200) String newPassword) {
    }

    public record DeleteAccountRequest(@Size(max = 200) String password, @Size(max = 20) String confirm) {
    }

    private final UserRepository users;
    private final AccountService accounts;
    private final AuthService auth;
    private final RefreshCookies cookies;
    private final RateLimiter limiter;

    public MeController(
            UserRepository users, AccountService accounts, AuthService auth, RefreshCookies cookies, RateLimiter limiter) {
        this.users = users;
        this.accounts = accounts;
        this.auth = auth;
        this.cookies = cookies;
        this.limiter = limiter;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public UserResponse me(@AuthenticationPrincipal AuthUser caller) {
        return users.findById(caller.id())
                .filter(User::isActive)
                .map(UserResponse::from)
                // A valid token for an account that no longer exists: treat as signed out.
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED, "Please sign in again."));
    }

    @PatchMapping
    public UserResponse update(@AuthenticationPrincipal AuthUser caller, @Valid @RequestBody UpdateProfileRequest body) {
        return accounts.updateProfile(caller.id(), body.name(), body.phone());
    }

    /**
     * Changes or sets the password. Every session is ended, and this browser is given a new
     * refresh cookie so the person stays signed in here.
     */
    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal AuthUser caller, @Valid @RequestBody ChangePasswordRequest body) {
        limiter.check(Rule.PASSWORD_CHECK_PER_USER, Long.toString(caller.id()));
        String refreshToken = auth.changePassword(caller.id(), body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.holding(refreshToken).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    @GetMapping("/deletion-preview")
    public DeletionPreview deletionPreview(@AuthenticationPrincipal AuthUser caller) {
        return accounts.deletionPreview(caller.id());
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal AuthUser caller, @Valid @RequestBody DeleteAccountRequest body) {
        limiter.check(Rule.PASSWORD_CHECK_PER_USER, Long.toString(caller.id()));
        accounts.delete(caller.id(), body.password(), body.confirm());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.cleared().toString())
                .build();
    }
}
