package com.barabar.security;

import com.barabar.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads {@code Authorization: Bearer <token>}. A valid token authenticates the request;
 * a missing or invalid one, one for an account that has since been deleted, or one issued
 * before the account's sessions were ended, leaves it anonymous, and the access rules then
 * decide (401 where needed).
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String PREFIX = "Bearer ";

    private final JwtService jwt;
    private final UserRepository users;

    public JwtAuthFilter(JwtService jwt, UserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(PREFIX)) {
            // A token would otherwise outlive a deleted account, a password change or a reset by
            // up to its lifetime. So the account is looked up too: it must still be open, and
            // its session counter must be the one the token was issued with.
            jwt.verify(header.substring(PREFIX.length()).trim()).filter(this::stillCurrent).ifPresent(token -> {
                var authentication =
                        new UsernamePasswordAuthenticationToken(new AuthUser(token.userId()), null, List.of());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        chain.doFilter(request, response);
    }

    private boolean stillCurrent(JwtService.AccessToken token) {
        return users.findSessionEpochOfActive(token.userId())
                .filter(epoch -> epoch == token.sessionEpoch())
                .isPresent();
    }
}
