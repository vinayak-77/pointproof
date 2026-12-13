package com.pointproof.engine;

/** One step of a result, with the rule it came from so the caller can attach the source quote. Delta is in units. */
public record ExplanationStep(String ruleKey, String description, long delta) {
}
