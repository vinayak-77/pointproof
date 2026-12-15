package com.pointproof.core.card;

import java.time.OffsetDateTime;

public record CardSource(long id, long cardId, String url, String kindHint, OffsetDateTime addedAt, OffsetDateTime removedAt) {
}
