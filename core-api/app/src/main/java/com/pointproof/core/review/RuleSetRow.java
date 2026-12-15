package com.pointproof.core.review;

import java.time.OffsetDateTime;

/** A stored rule set version. {@code rules}, {@code validationErrors} and {@code notStated} are JSON text. */
public record RuleSetRow(long id, long cardId, int version, String status, String rules, int schemaVersion,
        Long createdFromJob, String validationErrors, String notStated, String model, String promptVersion,
        OffsetDateTime createdAt, OffsetDateTime publishedAt, String publishedBy) {
}
