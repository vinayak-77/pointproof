package com.pointproof.core.job;

import java.time.OffsetDateTime;

public record OutboxRow(long id, long jobId, String stream, OffsetDateTime publishedAt, OffsetDateTime createdAt) {
}
