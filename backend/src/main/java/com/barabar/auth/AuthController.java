package com.barabar.auth;

import com.barabar.auth.AuthDtos.ConfigResponse;
import com.barabar.auth.AuthDtos.ForgotPasswordRequest;
import com.barabar.auth.AuthDtos.GoogleRequest;
import com.barabar.auth.AuthDtos.LoginRequest;
import com.barabar.auth.AuthDtos.RegisterRequest;
import com.barabar.auth.AuthDtos.ResetPasswordRequest;
import com.barabar.auth.AuthDtos.SignInResponse;
import com.barabar.auth.AuthDtos.TokenRequest;
import com.barabar.auth.AuthService.Session;
import com.barabar.config.AppProperties;
import com.barabar.security.AuthUser;
import com.barabar.security.OriginGuard;
import com.barabar.security.ClientAddress;
import com.barabar.security.RateLimiter;
import com.barabar.security.RateLimiter.Rule;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    public static final String REFRESH_COOKIE = RefreshCookies.NAME;

    private final AuthService auth;
    private final RateLimiter limiter;
    private final ClientAddress clientAddress;
    private final OriginGuard originGuard;
    private final AppProperties properties;
    private final RefreshCookies cookies;

    public AuthController(
            AuthService auth,
            RateLimiter limiter,
            ClientAddress clientAddress,
            OriginGuard originGuard,
            AppProperties properties,
            RefreshCookies cookies) {
        this.cookies = cookies;
        this.clientAddress = clientAddress;
        this.auth = auth;
        this.limiter = limiter;
        this.originGuard = originGuard;
        this.properties = properties;
    }

    @PostMapping("/auth/register")
    public ResponseEntity<SignInResponse> register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        limiter.check(Rule.REGISTER_PER_IP, clientAddress.of(request));
        return signedIn(HttpStatus.CREATED, auth.register(body.name(), body.email(), body.password()));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<SignInResponse> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        limiter.check(Rule.LOGIN_PER_IP, clientAddress.of(request));
        limiter.check(Rule.LOGIN_PER_EMAIL, AuthService.normalizeEmail(body.email()));
        return signedIn(HttpStatus.OK, auth.login(body.email(), body.password()));
    }

    @PostMapping("/auth/google")
    public ResponseEntity<SignInResponse> google(@Valid @RequestBody GoogleRequest body, HttpServletRequest request) {
        limiter.check(Rule.LOGIN_PER_IP, clientAddress.of(request));
        return signedIn(HttpStatus.OK, auth.google(body.credential()));
    }

    @PostMapping("/auth/refresh")
    public ResponseEntity<SignInResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken, HttpServletRequest request) {
        originGuard.check(request);
        return signedIn(HttpStatus.OK, auth.refresh(refreshToken));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken, HttpServletRequest request) {
        originGuard.check(request);
        auth.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.cleared().toString())
                .build();
    }

    @PostMapping("/auth/verify-email")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody TokenRequest body) {
        auth.verifyEmail(body.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/resend-verification")
    public ResponseEntity<Void> resendVerification(@AuthenticationPrincipal AuthUser caller, HttpServletRequest request) {
        limiter.check(Rule.RESEND_VERIFICATION_PER_IP, clientAddress.of(request));
        auth.resendVerification(caller.id());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/auth/forgot-password")
    public ResponseEntity<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest body, HttpServletRequest request) {
        limiter.check(Rule.FORGOT_PASSWORD_PER_IP, clientAddress.of(request));
        auth.forgotPassword(body.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/auth/reset-password")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest body) {
        auth.resetPassword(body.token(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    /** Public settings the web app needs before anyone is signed in. */
    @GetMapping("/config")
    public ConfigResponse config() {
        return new ConfigResponse(auth.googleEnabled() ? properties.auth().googleClientId().trim() : null);
    }

    private ResponseEntity<SignInResponse> signedIn(HttpStatus status, Session session) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookies.holding(session.refreshToken()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(session.body());
    }
}
