package com.pointproof.core.review;

/** The sentence a rule comes from. Document and offsets are null when the quote was not found. */
public record RuleSource(long id, long ruleSetId, String ruleKey, Long sourceDocumentId, String quote,
        Integer charStart, Integer charEnd) {
}
