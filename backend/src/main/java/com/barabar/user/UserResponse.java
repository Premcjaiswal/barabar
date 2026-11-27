package com.barabar.user;

import java.time.Instant;

/** The signed-in user's own profile (docs/API_SPECIFICATION.md section 1.6). Never returned for other people. */
public record UserResponse(
        long id,
        String name,
        String email,
        boolean emailVerified,
        String phone,
        boolean hasPassword,
        boolean googleLinked,
        Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.isEmailVerified(),
                user.getPhone(),
                user.hasPassword(),
                user.getGoogleSub() != null,
                user.getCreatedAt());
    }
}
