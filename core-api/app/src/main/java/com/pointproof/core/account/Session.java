package com.pointproof.core.account;

import java.time.OffsetDateTime;

/** What sign-in and refresh return to the web app's server, which keeps both tokens in httpOnly cookies. */
public record Session(String accessToken, OffsetDateTime accessExpiresAt, String refreshToken,
        OffsetDateTime refreshExpiresAt, Me user) {

    public record Me(long id, String email, OffsetDateTime createdAt) {

        static Me of(AppUser user) {
            return new Me(user.id(), user.email(), user.createdAt());
        }
    }
}
