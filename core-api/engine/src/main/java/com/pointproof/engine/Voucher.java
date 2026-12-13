package com.pointproof.engine;

import java.math.BigDecimal;

/** A voucher worth {@code value} rupees. */
public record Voucher(BigDecimal value, String description) implements MilestoneReward {
}
