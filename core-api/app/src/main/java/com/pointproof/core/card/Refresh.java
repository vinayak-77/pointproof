package com.pointproof.core.card;

import java.time.OffsetDateTime;

/** One refresh of a card: the fetch jobs it fans out to and the extract job they fan in to (F2 D4). */
public record Refresh(long id, long cardId, String requestedBy, OffsetDateTime requestedAt, String status,
        Long extractJobId, OffsetDateTime finishedAt) {

    public boolean inProgress() {
        return "fetching".equals(status) || "extracting".equals(status);
    }
}
