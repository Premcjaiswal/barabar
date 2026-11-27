package com.barabar.security;

/** The authenticated caller, taken from a verified access token. Inject with {@code @AuthenticationPrincipal}. */
public record AuthUser(long id) {
}
