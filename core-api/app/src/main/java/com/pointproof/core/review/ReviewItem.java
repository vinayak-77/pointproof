package com.pointproof.core.review;

import java.time.OffsetDateTime;

public record ReviewItem(long id, long ruleSetId, String ruleKey, String issue, String detail, String status,
        String reviewer, OffsetDateTime decidedAt) {

    public static final String NEW_RULE = "new_rule";
    public static final String QUOTE_MISMATCH = "quote_mismatch";
    public static final String MISSING_QUOTE = "missing_quote";
    public static final String LOW_CONFIDENCE = "low_confidence";
    public static final String CHANGED = "changed";
    public static final String USER_REPORT = "user_report";

    public boolean open() {
        return "open".equals(status);
    }
}
