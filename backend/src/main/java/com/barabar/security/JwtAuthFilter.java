package com.barabar.security;

import com.barabar.user.User;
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
 * a missing or invalid one, or one for an account that has since been deleted, leaves it
 * anonymous, and the access rules then decide (401 where needed).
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
            // A token outlives the account it was issued for by up to its lifetime, so the
            // account is checked too: deleting an account ends its access at once.
            jwt.verify(header.substring(PREFIX.length()).trim()).filter(this::accountIsOpen).ifPresent(userId -> {
                var authentication =
                        new UsernamePasswordAuthenticationToken(new AuthUser(userId), null, List.of());
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        chain.doFilter(request, response);
    }

    private boolean accountIsOpen(Long userId) {
        return users.existsByIdAndStatus(userId, User.Status.ACTIVE);
    }
}
