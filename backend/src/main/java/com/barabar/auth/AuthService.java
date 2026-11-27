package com.barabar.auth;

import com.barabar.auth.AuthDtos.SignInResponse;
import com.barabar.auth.GoogleTokenVerifier.GoogleProfile;
import com.barabar.common.error.ApiException;
import com.barabar.common.error.ErrorCode;
import com.barabar.config.AppProperties;
import com.barabar.security.JwtService;
import com.barabar.security.SecureTokens;
import com.barabar.user.User;
import com.barabar.user.UserRepository;
import com.barabar.user.UserResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Every authentication rule lives here. See docs/ARCHITECTURE.md section 6.1. */
@Service
public class AuthService {

    static final Duration VERIFY_TTL = Duration.ofHours(24);
    static final Duration RESET_TTL = Duration.ofMinutes(30);

    /**
     * Two tabs can present the same refresh token within moments of each other. Inside this
     * window a just-rotated token is refused without treating it as theft.
     */
    static final Duration ROTATION_GRACE = Duration.ofSeconds(10);

    /** A session: what the client receives, plus the raw refresh token for the cookie. */
    public record Session(SignInResponse body, String refreshToken) {
    }

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final AuthTokenRepository authTokens;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final ObjectProvider<GoogleTokenVerifier> google;
    private final Duration refreshTtl;
    /** Compared against when the email is unknown, so both cases take the same time. */
    private final String dummyHash;

    public AuthService(
            UserRepository users,
            RefreshTokenRepository refreshTokens,
            AuthTokenRepository authTokens,
            PasswordEncoder passwords,
            JwtService jwt,
            Clock clock,
            ApplicationEventPublisher events,
            ObjectProvider<GoogleTokenVerifier> google,
            AppProperties properties) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.authTokens = authTokens;
        this.passwords = passwords;
        this.jwt = jwt;
        this.clock = clock;
        this.events = events;
        this.google = google;
        this.refreshTtl = properties.auth().refreshTokenTtl();
        this.dummyHash = passwords.encode(SecureTokens.generate());
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    // ---- Registration and sign-in ----

    @Transactional
    public Session register(String name, String rawEmail, String password) {
        String email = normalizeEmail(rawEmail);
        PasswordPolicy.check(password, "password");
        if (users.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_TAKEN, "An account with this email already exists. Try logging in.");
        }
        Instant now = clock.instant();
        User user = new User(name.trim(), email, now);
        user.setPasswordHash(passwords.encode(password), now);
        users.save(user);
        sendVerification(user, now);
        return startSession(user, now);
    }

    @Transactional
    public Session login(String rawEmail, String password) {
        Optional<User> found = users.findByEmail(normalizeEmail(rawEmail)).filter(User::isActive);
        // Always run one hash comparison so a missing account is not faster than a wrong password.
        String hash = found.map(User::getPasswordHash).orElse(null);
        boolean matches = passwords.matches(password, hash != null ? hash : dummyHash);
        if (found.isEmpty() || hash == null || !matches) {
            throw invalidCredentials();
        }
        return startSession(found.get(), clock.instant());
    }

    public boolean googleEnabled() {
        return google.getIfAvailable() != null;
    }

    @Transactional
    public Session google(String credential) {
        GoogleTokenVerifier verifier = google.getIfAvailable();
        if (verifier == null) {
            throw new ApiException(ErrorCode.GOOGLE_SIGN_IN_DISABLED, "Google sign-in is not available.");
        }
        GoogleProfile profile = verifier.verify(credential)
                .filter(p -> p.emailVerified() && p.email() != null && p.subject() != null)
                .orElseThrow(() ->
                        new ApiException(ErrorCode.INVALID_CREDENTIALS, "Google sign-in didn't work. Please try again."));
        Instant now = clock.instant();
        String email = normalizeEmail(profile.email());

        Optional<User> bySubject = users.findByGoogleSub(profile.subject());
        if (bySubject.isPresent()) {
            return startSession(requireActive(bySubject.get()), now);
        }

        Optional<User> byEmail = users.findByEmail(email);
        if (byEmail.isPresent()) {
            User user = requireActive(byEmail.get());
            if (!user.isEmailVerified()) {
                // Someone registered this address without proving they own it. Google has now
                // proved who does, so the unproven password must not keep working.
                // Whoever registered it may still hold an access token: that ends here too.
                user.clearPassword(now);
                user.endAllSessions(now);
                refreshTokens.revokeAllForUser(user.getId(), now);
            }
            user.linkGoogle(profile.subject(), now);
            user.markEmailVerified(now);
            return startSession(user, now);
        }

        String name = profile.name() != null && !profile.name().isBlank()
                ? profile.name().trim()
                : email.substring(0, email.indexOf('@'));
        User user = new User(name.length() > 80 ? name.substring(0, 80) : name, email, now);
        user.linkGoogle(profile.subject(), now);
        user.markEmailVerified(now);
        users.save(user);
        return startSession(user, now);
    }

    // ---- Sessions ----

    /**
     * Exchanges a refresh token for a new session and retires the old token.
     * Presenting an already-retired token means it was copied, so the whole chain is revoked.
     * That revocation must be saved even though the request fails, hence noRollbackFor.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw refreshInvalid();
        }
        Instant now = clock.instant();
        RefreshToken token = refreshTokens
                .findByTokenHashForUpdate(SecureTokens.hash(rawRefreshToken))
                .orElseThrow(AuthService::refreshInvalid);

        if (token.isRevoked()) {
            if (token.getRevokedAt().plus(ROTATION_GRACE).isBefore(now)) {
                refreshTokens.revokeFamily(token.getFamilyId(), now);
            }
            throw refreshInvalid();
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw refreshInvalid();
        }
        User user = users.findById(token.getUserId()).filter(User::isActive).orElseThrow(AuthService::refreshInvalid);

        token.revoke(now);
        return issue(user, token.getFamilyId(), now);
    }

    /** Ends the session the cookie belongs to. Silently does nothing for an unknown token. */
    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens
                .findByTokenHash(SecureTokens.hash(rawRefreshToken))
                .ifPresent(token -> refreshTokens.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    // ---- Email verification ----

    @Transactional
    public void verifyEmail(String rawToken) {
        Instant now = clock.instant();
        AuthToken token = consume(rawToken, AuthToken.Type.EMAIL_VERIFY, now);
        users.findById(token.getUserId()).filter(User::isActive).ifPresent(user -> user.markEmailVerified(now));
    }

    @Transactional
    public void resendVerification(long userId) {
        Instant now = clock.instant();
        users.findById(userId).filter(User::isActive).filter(u -> !u.isEmailVerified()).ifPresent(user -> {
            authTokens.invalidateOutstanding(user.getId(), AuthToken.Type.EMAIL_VERIFY, now);
            sendVerification(user, now);
        });
    }

    // ---- Password reset ----

    /** Never reveals whether the address belongs to an account. */
    @Transactional
    public void forgotPassword(String rawEmail) {
        Instant now = clock.instant();
        users.findByEmail(normalizeEmail(rawEmail)).filter(User::isActive).ifPresent(user -> {
            authTokens.invalidateOutstanding(user.getId(), AuthToken.Type.PASSWORD_RESET, now);
            String raw = newAuthToken(user, AuthToken.Type.PASSWORD_RESET, RESET_TTL, now);
            events.publishEvent(new AuthMail.ResetPassword(user.getEmail(), user.getName(), raw));
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        // Check the password first so a rejected password does not burn the single-use link.
        PasswordPolicy.check(newPassword, "newPassword");
        Instant now = clock.instant();
        AuthToken token = consume(rawToken, AuthToken.Type.PASSWORD_RESET, now);
        User user = users.findById(token.getUserId()).filter(User::isActive).orElseThrow(AuthService::tokenUnusable);
        user.setPasswordHash(passwords.encode(newPassword), now);
        // Following the emailed link proves control of the inbox.
        user.markEmailVerified(now);
        // Sign out everywhere, at once: whoever knew the old password loses access.
        user.endAllSessions(now);
        refreshTokens.revokeAllForUser(user.getId(), now);
    }

    /**
     * Changes the password of a signed-in account, or sets the first one on an account that
     * signs in with Google. Every existing session is ended, since whoever knew the old
     * password must lose access; the caller's own browser gets the new refresh token returned here.
     */
    @Transactional
    public String changePassword(long userId, String currentPassword, String newPassword) {
        PasswordPolicy.check(newPassword, "newPassword");
        Instant now = clock.instant();
        User user = users.findForUpdate(userId).filter(User::isActive).orElseThrow(AuthService::signedOut);
        if (user.hasPassword()) {
            if (currentPassword == null || !passwords.matches(currentPassword, user.getPasswordHash())) {
                throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Your current password isn't right.");
            }
            if (currentPassword.equals(newPassword)) {
                throw ApiException.invalidField("newPassword", "Choose a password different from your current one.");
            }
        }
        user.setPasswordHash(passwords.encode(newPassword), now);
        // A reset link requested before the change must not be able to undo it.
        authTokens.invalidateOutstanding(userId, AuthToken.Type.PASSWORD_RESET, now);
        user.endAllSessions(now);
        refreshTokens.revokeAllForUser(userId, now);
        return startSession(user, now).refreshToken();
    }

    // ---- Helpers ----

    private Session startSession(User user, Instant now) {
        return issue(user, UUID.randomUUID().toString(), now);
    }

    private Session issue(User user, String familyId, Instant now) {
        String rawRefresh = SecureTokens.generate();
        refreshTokens.save(
                new RefreshToken(user.getId(), SecureTokens.hash(rawRefresh), familyId, now.plus(refreshTtl), now));
        SignInResponse body =
                new SignInResponse(jwt.issue(user.getId(), user.getSessionEpoch()), jwt.ttl().toSeconds(), UserResponse.from(user));
        return new Session(body, rawRefresh);
    }

    private void sendVerification(User user, Instant now) {
        String raw = newAuthToken(user, AuthToken.Type.EMAIL_VERIFY, VERIFY_TTL, now);
        events.publishEvent(new AuthMail.VerifyEmail(user.getEmail(), user.getName(), raw));
    }

    private String newAuthToken(User user, AuthToken.Type type, Duration ttl, Instant now) {
        String raw = SecureTokens.generate();
        authTokens.save(new AuthToken(user.getId(), type, SecureTokens.hash(raw), now.plus(ttl), now));
        return raw;
    }

    private AuthToken consume(String rawToken, AuthToken.Type type, Instant now) {
        AuthToken token = authTokens
                .findForUpdate(SecureTokens.hash(rawToken), type)
                .filter(t -> t.isUsableAt(now))
                .orElseThrow(AuthService::tokenUnusable);
        token.markUsed(now);
        return token;
    }

    private static User requireActive(User user) {
        if (!user.isActive()) {
            throw invalidCredentials();
        }
        return user;
    }

    private static ApiException invalidCredentials() {
        return new ApiException(ErrorCode.INVALID_CREDENTIALS, "That email and password don't match.");
    }

    private static ApiException signedOut() {
        return new ApiException(ErrorCode.UNAUTHENTICATED, "Please sign in again.");
    }

    private static ApiException refreshInvalid() {
        return new ApiException(ErrorCode.REFRESH_INVALID, "Your session has ended. Please log in again.");
    }

    private static ApiException tokenUnusable() {
        return new ApiException(ErrorCode.TOKEN_UNUSABLE, "This link has expired or was already used.");
    }
}
