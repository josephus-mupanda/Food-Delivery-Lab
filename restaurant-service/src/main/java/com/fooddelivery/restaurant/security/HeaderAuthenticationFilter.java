package com.fooddelivery.restaurant.security;

import com.fooddelivery.restaurant.model.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * The API Gateway checks the JWT and forwards the logged-in user in three headers.
 * This filter turns those headers back into an {@link AuthenticatedUser}, so the controllers can keep
 * using {@code @AuthenticationPrincipal} and {@code @PreAuthorize} exactly like in the monolith.
 * No header means an anonymous request.
 */
@Component
public class HeaderAuthenticationFilter extends OncePerRequestFilter {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USERNAME_HEADER = "X-User-Name";
    public static final String ROLE_HEADER = "X-User-Role";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String userId = request.getHeader(USER_ID_HEADER);
        String role = request.getHeader(ROLE_HEADER);

        if (userId != null && role != null) {
            try {
                AuthenticatedUser user = new AuthenticatedUser(
                        Long.valueOf(userId), request.getHeader(USERNAME_HEADER), Role.valueOf(role));
                var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
                var authentication = new UsernamePasswordAuthenticationToken(user, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (IllegalArgumentException invalidHeader) {
                // Bad id or unknown role: the request simply stays anonymous.
            }
        }
        chain.doFilter(request, response);
    }
}
