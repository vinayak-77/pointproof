package com.pointproof.core.account;

import java.time.OffsetDateTime;

public record AppUser(long id, String email, OffsetDateTime createdAt, OffsetDateTime lastSignInAt,
        OffsetDateTime deletedAt) {

    public boolean active() {
        return deletedAt == null;
    }
}
