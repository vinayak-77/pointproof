package com.pointproof.engine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * Counters for the current periods, supplied by the caller, who resets them at each period boundary.
 *
 * @param capUsed units used per cap key
 * @param milestoneSpend rupees counted per milestone key
 * @param cycleEligibleSpend rupees of earning spend in this statement cycle, for {@link Rounding#FLOOR_ON_CYCLE_TOTAL}
 * @param cardOpenedOn null when unknown
 */
public record PeriodState(
        Map<String, Long> capUsed,
        Map<String, BigDecimal> milestoneSpend,
        BigDecimal cycleEligibleSpend,
        LocalDate cardOpenedOn) {

    public PeriodState {
        capUsed = capUsed == null ? Map.of() : Map.copyOf(capUsed);
        milestoneSpend = milestoneSpend == null ? Map.of() : Map.copyOf(milestoneSpend);
        cycleEligibleSpend = cycleEligibleSpend == null ? BigDecimal.ZERO : cycleEligibleSpend;
        if (cycleEligibleSpend.signum() < 0) {
            throw new IllegalArgumentException("cycleEligibleSpend must not be negative: " + cycleEligibleSpend);
        }
    }

    public static PeriodState empty() {
        return new PeriodState(Map.of(), Map.of(), BigDecimal.ZERO, null);
    }

    public long capUsed(String key) {
        return capUsed.getOrDefault(key, 0L);
    }

    public BigDecimal milestoneSpent(String key) {
        return milestoneSpend.getOrDefault(key, BigDecimal.ZERO);
    }
}
