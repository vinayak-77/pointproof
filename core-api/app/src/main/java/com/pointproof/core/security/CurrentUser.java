package com.pointproof.core.security;

import com.pointproof.core.support.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** The signed-in user's id, set by {@link TokenAuthFilter} from the access token (F3). */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static long id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Long id) {
            return id;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "sign in again", List.of());
    }
}
