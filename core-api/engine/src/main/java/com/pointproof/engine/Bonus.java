package com.pointproof.engine;

import java.math.BigDecimal;

/** Extra points, or rupees of cashback, in the card's reward unit (convert with {@link RuleSet#toUnits}). */
public record Bonus(BigDecimal amount) implements MilestoneReward {
}
