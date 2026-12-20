package com.pointproof.core.job;

import java.time.OffsetDateTime;

/** A queued unit of slow work. {@code payload} and {@code result} are JSON text. */
public record Job(long id, String type, String idempotencyKey, String status, int attempts, OffsetDateTime nextRunAt,
        String payload, String result, String error, Long refreshId, OffsetDateTime createdAt, OffsetDateTime updatedAt) {

    public static final String FETCH = "terms.fetch";
    public static final String EXTRACT = "terms.extract";
    public static final String DIFF = "terms.diff";

    public boolean isFinal() {
        return "succeeded".equals(status) || "failed".equals(status);
    }

    public static String streamFor(String type) {
        return "jobs:" + type;
    }
}
