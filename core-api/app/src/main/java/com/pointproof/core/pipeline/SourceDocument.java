package com.pointproof.core.pipeline;

import java.time.OffsetDateTime;

public record SourceDocument(long id, long cardId, long cardSourceId, String url, String kind, String sha256,
        String objectKey, OffsetDateTime fetchedAt, String normalisedText, OffsetDateTime normalisedAt) {
}
