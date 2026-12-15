package com.pointproof.core.review;

import java.time.OffsetDateTime;

/** A purchase with the reward a person worked out from the terms; publish runs it through the engine (F2 D7). */
public record GoldenExample(long id, long cardId, String name, String purchase, String state, long expectedUnits,
        String sourceNote, String createdBy, OffsetDateTime createdAt) {
}
