package com.pointproof.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import com.pointproof.core.account.AccessTokens;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns a bearer token into a role: the admin token gives ROLE_ADMIN, the service token ROLE_SERVICE, the web
 * app's server token ROLE_WEB (F4). Any other bearer token is tried as a user's access token: ROLE_USER (F3).
 * Tokens are compared in constant time, and a blank configured token never matches.
 */
public class TokenAuthFilter extends OncePerRequestFilter {

    private final byte[] adminToken;
    private final byte[] serviceToken;
    private final byte[] webToken;

    private final AccessTokens userTokens;

    public TokenAuthFilter(SecurityProperties properties, AccessTokens userTokens) {
        this.userTokens = userTokens;
        this.adminToken = bytes(properties.adminToken());
        this.serviceToken = bytes(properties.serviceToken());
        this.webToken = bytes(properties.webToken());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            byte[] presented = bytes(header.substring("Bearer ".length()).trim());
            String role = null;
            if (matches(presented, adminToken)) {
                role = "ROLE_ADMIN";
            } else if (matches(presented, serviceToken)) {
                role = "ROLE_SERVICE";
            } else if (matches(presented, webToken)) {
                role = "ROLE_WEB";
            }
            if (role != null) {
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                        role.substring(5).toLowerCase(), null, List.of(new SimpleGrantedAuthority(role)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } else {
                // Not a static token: a signed-in user's access token (F3). The principal is the user id.
                String token = header.substring("Bearer ".length()).trim();
                userTokens.userId(token).ifPresent(id -> SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(id, null,
                                List.of(new SimpleGrantedAuthority("ROLE_USER")))));
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean matches(byte[] presented, byte[] expected) {
        return expected.length > 0 && MessageDigest.isEqual(presented, expected);
    }

    private static byte[] bytes(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
    }
}
