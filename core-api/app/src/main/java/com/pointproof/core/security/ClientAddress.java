package com.pointproof.core.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The address of the person behind a request. The web app's server calls core-api for every browser request, so
 * the TCP peer is the web server; the web server sends the browser's address in {@code X-Client-Ip}. That header is
 * trusted only together with the web token (ROLE_WEB): anyone else could write any value in it.
 */
public final class ClientAddress {

    public static final String HEADER = "X-Client-Ip";

    private ClientAddress() {
    }

    public static String of(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean fromWeb = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_WEB".equals(a.getAuthority()));
        String forwarded = request.getHeader(HEADER);
        if (fromWeb && forwarded != null && !forwarded.isBlank() && forwarded.length() <= 64) {
            return forwarded.trim();
        }
        return request.getRemoteAddr();
    }
}
