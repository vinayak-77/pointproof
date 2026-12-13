package com.pointproof.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Calculates the reward for one purchase. Pure and stateless: no clock, no I/O; everything it needs comes in as
 * arguments, and the updated counters go out in {@link RewardResult#newState()}.
 *
 * <p>Counts whole units: points on a points card, paise on a cashback card. Fractions are always floored.
 */
public final class RewardsEngine {

    private static final int RUPEE_SCALE = 2;

    public RewardResult evaluate(RuleSet rules, Purchase purchase, PeriodState state) {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(purchase, "purchase");
        Objects.requireNonNull(state, "state");
        BigDecimal amount = Objects.requireNonNull(purchase.amount(), "purchase.amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Purchase amount must be positive, was " + amount.toPlainString());
        }

        Earn earn = rules.earn();
        List<ExplanationStep> explanation = new ArrayList<>();
        List<String> appliedRuleKeys = new ArrayList<>();
        BigDecimal cycle = state.cycleEligibleSpend();
        long base;
        BigDecimal newCycle;

        if (earn.minTxnAmount() != null && amount.compareTo(earn.minTxnAmount()) < 0) {
            base = 0;
            newCycle = cycle;
            explanation.add(new ExplanationStep(earn.key(),
                    "Below the minimum transaction of " + rupees(earn.minTxnAmount()) + ", so no base earn", 0));
        } else {
            base = baseUnits(earn, amount, cycle);
            newCycle = cycle.add(amount);
            appliedRuleKeys.add(earn.key());
            explanation.add(new ExplanationStep(earn.key(), describeBase(rules, amount, base), base));
        }

        long earned = base;
        PeriodState newState = new PeriodState(state.capUsed(), state.milestoneSpend(), newCycle, state.cardOpenedOn());
        return new RewardResult(earned, rules.rewardUnit(), value(rules, earned), appliedRuleKeys,
                List.of(), List.of(), explanation, newState);
    }

    private static long baseUnits(Earn earn, BigDecimal amount, BigDecimal cycle) {
        return switch (earn.rounding()) {
            case FLOOR_PER_TXN -> unitsFor(earn.rate(), amount);
            case FLOOR_ON_CYCLE_TOTAL -> unitsFor(earn.rate(), cycle.add(amount)) - unitsFor(earn.rate(), cycle);
        };
    }

    /** Whole units earned on {@code spend} rupees, floored. Spend is never negative. */
    private static long unitsFor(EarnRate rate, BigDecimal spend) {
        return switch (rate) {
            case PointsPerAmount p -> Math.multiplyExact(
                    spend.divideToIntegralValue(p.perAmount()).longValueExact(), (long) p.points());
            // Paise = rupees x 100 x percent / 100 = rupees x percent.
            case Percent p -> spend.multiply(p.percent()).setScale(0, RoundingMode.FLOOR).longValueExact();
        };
    }

    private static String describeBase(RuleSet rules, BigDecimal amount, long base) {
        Earn earn = rules.earn();
        String rate = switch (earn.rate()) {
            case PointsPerAmount p -> p.points() + " points per " + rupees(p.perAmount());
            case Percent p -> p.percent().stripTrailingZeros().toPlainString() + "%";
        };
        String rounding = switch (earn.rounding()) {
            case FLOOR_PER_TXN -> "floored per transaction";
            case FLOOR_ON_CYCLE_TOTAL -> "floored on the statement cycle total";
        };
        return "Base rate " + rate + " on " + rupees(amount) + ", " + rounding + ": " + units(rules.rewardUnit(), base);
    }

    private static Map<String, BigDecimal> value(RuleSet rules, long earned) {
        Map<String, BigDecimal> value = new LinkedHashMap<>();
        switch (rules.rewardUnit()) {
            case POINTS -> rules.redemption().forEach(r -> value.put(r.key(),
                    BigDecimal.valueOf(earned).multiply(r.valuePerPoint()).setScale(RUPEE_SCALE, RoundingMode.HALF_UP)));
            case CASHBACK -> value.put("cashback", BigDecimal.valueOf(earned, RUPEE_SCALE));
        }
        return value;
    }

    private static String units(RewardUnit unit, long units) {
        return switch (unit) {
            case POINTS -> units == 1 ? "1 point" : units + " points";
            case CASHBACK -> "₹" + BigDecimal.valueOf(units, RUPEE_SCALE).toPlainString() + " cashback";
        };
    }

    private static String rupees(BigDecimal amount) {
        return "₹" + amount.stripTrailingZeros().toPlainString();
    }
}
