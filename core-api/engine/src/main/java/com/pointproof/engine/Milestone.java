package com.pointproof.engine;

import java.math.BigDecimal;

/**
 * Spend of {@code spendThreshold} rupees within {@code period} unlocks {@code reward}.
 *
 * @param windowDays length of a {@link Period#CARD_SETUP_WINDOW}; null for other periods
 */
public record Milestone(String key, BigDecimal spendThreshold, Period period, Integer windowDays, MilestoneReward reward) {
}
