package com.pointproof.engine;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The fully explained reward for one purchase.
 *
 * @param earned units: points on a points card, paise on a cashback card
 * @param valueByRedemption rupee value per redemption key, in the rule set's order; {@code cashback} on a cashback card
 */
public record RewardResult(
        long earned,
        RewardUnit unit,
        Map<String, BigDecimal> valueByRedemption,
        List<String> appliedRuleKeys,
        List<String> capsHit,
        List<MilestoneReached> milestonesReached,
        List<ExplanationStep> explanation,
        PeriodState newState) {

    public RewardResult {
        valueByRedemption = Collections.unmodifiableMap(new LinkedHashMap<>(valueByRedemption));
        appliedRuleKeys = List.copyOf(appliedRuleKeys);
        capsHit = List.copyOf(capsHit);
        milestonesReached = List.copyOf(milestonesReached);
        explanation = List.copyOf(explanation);
    }
}
