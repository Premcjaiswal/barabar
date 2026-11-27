package com.barabar.auth;

import com.barabar.user.UserResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request and response bodies for /api/v1/auth (docs/API_SPECIFICATION.md section 2). */
public final class AuthDtos {

    private AuthDtos() {
    }

    /** People paste addresses with stray spaces; those are never meaningful. Passwords are left untouched. */
    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    public record RegisterRequest(
            @NotBlank(message = "Enter your name.") @Size(max = 80, message = "Use 80 characters or fewer.")
                    String name,
            @NotBlank(message = "Enter your email address.")
                    @Email(message = "Enter a valid email address.")
                    @Size(max = 254, message = "That email address is too long.")
                    String email,
            @NotBlank(message = "Choose a password.") String password) {

        public RegisterRequest {
            name = trim(name);
            email = trim(email);
        }
    }

    public record LoginRequest(
            @NotBlank(message = "Enter your email address.") @Size(max = 254) String email,
            @NotBlank(message = "Enter your password.") @Size(max = 200) String password) {

        public LoginRequest {
            email = trim(email);
        }
    }

    public record GoogleRequest(@NotBlank @Size(max = 4096) String credential) {
    }

    public record TokenRequest(@NotBlank @Size(max = 200) String token) {
    }

    public record ForgotPasswordRequest(
            @NotBlank(message = "Enter your email address.")
                    @Email(message = "Enter a valid email address.")
                    @Size(max = 254)
                    String email) {

        public ForgotPasswordRequest {
            email = trim(email);
        }
    }

    public record ResetPasswordRequest(
            @NotBlank @Size(max = 200) String token,
            @NotBlank(message = "Choose a password.") String newPassword) {
    }

    /** What every successful sign-in returns. The refresh token travels separately, in a cookie. */
    public record SignInResponse(String accessToken, long expiresIn, UserResponse user) {
    }

    public record ConfigResponse(String googleClientId) {
    }
}
