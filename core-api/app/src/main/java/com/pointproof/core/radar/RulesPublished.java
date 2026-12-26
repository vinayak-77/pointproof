package com.pointproof.core.radar;

/** A card's new rule set went live; {@code previousId} is the version it replaced, or null for the first one. */
public record RulesPublished(long cardId, Long previousId, long ruleSetId) {
}
