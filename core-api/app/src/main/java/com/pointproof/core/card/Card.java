package com.pointproof.core.card;

import java.time.OffsetDateTime;

public record Card(long id, String slug, String issuer, String name, String network, String variant, String status,
        OffsetDateTime createdAt) {
}
