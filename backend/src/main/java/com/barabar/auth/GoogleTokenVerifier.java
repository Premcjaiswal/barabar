package com.barabar.auth;

import java.util.Optional;

/**
 * Checks a Google ID token and extracts who it is for. Behind an interface so the rest of
 * the application, and every test, works without Google.
 */
public interface GoogleTokenVerifier {

    record GoogleProfile(String subject, String email, boolean emailVerified, String name) {
    }

    /** The profile when the token is genuine, meant for this application and unexpired; otherwise empty. */
    Optional<GoogleProfile> verify(String idToken);
}
