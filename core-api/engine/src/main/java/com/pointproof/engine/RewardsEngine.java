package com.pointproof.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

        Exclusion exclusion = earnExclusion(rules, purchase);
        if (exclusion != null) {
            ExplanationStep step = new ExplanationStep(exclusion.key(),
                    "Excluded from earn by rule " + exclusion.key() + ", so nothing is earned", 0);
            return new RewardResult(0, rules.rewardUnit(), value(rules, 0), List.of(exclusion.key()),
                    List.of(), List.of(), List.of(step), state);
        }

        Earn earn = rules.earn();
        List<ExplanationStep> explanation = new ArrayList<>();
        List<String> appliedRuleKeys = new ArrayList<>();
        List<String> capsHit = new ArrayList<>();
        Map<String, Long> capUsed = new HashMap<>(state.capUsed());
        BigDecimal cycle = state.cycleEligibleSpend();
        long earned;
        BigDecimal newCycle;

        if (earn.minTxnAmount() != null && amount.compareTo(earn.minTxnAmount()) < 0) {
            // Below the minimum nothing is earned at all: no base, no accelerator, no cap counted.
            earned = 0;
            newCycle = cycle;
            explanation.add(new ExplanationStep(earn.key(),
                    "Below the minimum transaction of " + rupees(earn.minTxnAmount()) + ", so no base earn", 0));
        } else {
            long base = baseUnits(earn, amount, cycle);
            newCycle = cycle.add(amount);
            appliedRuleKeys.add(earn.key());
            explanation.add(new ExplanationStep(earn.key(), describeBase(rules, amount, base), base));

            ChosenAccelerator chosen = chooseAccelerator(rules, purchase, base);
            long bonus = 0;
            if (chosen != null) {
                bonus = chosen.bonus();
                appliedRuleKeys.add(chosen.accelerator().key());
                explanation.add(new ExplanationStep(chosen.accelerator().key(),
                        describeBonus(rules, chosen, amount), bonus));
            }

            Earned capped = applyCaps(rules, purchase, chosen, new Earned(base, bonus), capUsed, capsHit, explanation);
            earned = Math.addExact(capped.base(), capped.bonus());
        }

        PeriodState newState = new PeriodState(capUsed, state.milestoneSpend(), newCycle, state.cardOpenedOn());
        return new RewardResult(earned, rules.rewardUnit(), value(rules, earned), appliedRuleKeys,
                capsHit, List.of(), explanation, newState);
    }

    /** Units earned so far for one purchase, split so that caps can remove bonus before base. */
    private record Earned(long base, long bonus) {
    }

    /**
     * Applies caps in a fixed order: the chosen accelerator's linked cap, then every cap no accelerator links to whose
     * condition matches (no condition: global), in list order. Each cap clips to its headroom, which is never
     * negative, and counts what it lets through in {@code capUsed}. A cap that removed units is added to
     * {@code capsHit} with a negative explanation step.
     */
    private static Earned applyCaps(RuleSet rules, Purchase purchase, ChosenAccelerator chosen, Earned earned,
            Map<String, Long> capUsed, List<String> capsHit, List<ExplanationStep> explanation) {
        for (Cap cap : capsInOrder(rules, purchase, chosen)) {
            long limit = rules.toUnits(cap.limit());
            long used = capUsed.getOrDefault(cap.key(), 0L);
            long headroom = Math.max(0, limit - used);

            long counted;
            long removed;
            switch (cap.appliesTo()) {
                case BONUS_ONLY -> {
                    counted = Math.min(earned.bonus(), headroom);
                    removed = earned.bonus() - counted;
                    earned = new Earned(earned.base(), counted);
                }
                case TOTAL -> {
                    long total = Math.addExact(earned.base(), earned.bonus());
                    counted = Math.min(total, headroom);
                    removed = total - counted;
                    long fromBonus = Math.min(earned.bonus(), removed);
                    earned = new Earned(earned.base() - (removed - fromBonus), earned.bonus() - fromBonus);
                }
                default -> throw new IllegalStateException("Unknown cap scope " + cap.appliesTo());
            }

            if (counted > 0) {
                capUsed.put(cap.key(), Math.addExact(used, counted));
            }
            if (removed > 0) {
                capsHit.add(cap.key());
                explanation.add(new ExplanationStep(cap.key(), describeCap(rules, cap, used, removed), -removed));
            }
        }
        return earned;
    }

    private static List<Cap> capsInOrder(RuleSet rules, Purchase purchase, ChosenAccelerator chosen) {
        Set<String> linked = new HashSet<>();
        for (Accelerator accelerator : rules.accelerators()) {
            if (accelerator.capKey() != null) {
                linked.add(accelerator.capKey());
            }
        }
        List<Cap> caps = new ArrayList<>();
        if (chosen != null && chosen.accelerator().capKey() != null) {
            String key = chosen.accelerator().capKey();
            rules.caps().stream().filter(cap -> cap.key().equals(key)).findFirst().ifPresent(caps::add);
        }
        for (Cap cap : rules.caps()) {
            if (!linked.contains(cap.key()) && (cap.when() == null || cap.when().matches(purchase))) {
                caps.add(cap);
            }
        }
        return caps;
    }

    private static String describeCap(RuleSet rules, Cap cap, long used, long removed) {
        String scope = switch (cap.appliesTo()) {
            case BONUS_ONLY -> "bonus";
            case TOTAL -> "total";
        };
        return "Cap " + cap.key() + " limits the " + scope + " to " + units(rules.rewardUnit(), rules.toUnits(cap.limit()))
                + " per " + cap.period().name().toLowerCase().replace('_', ' ') + " (" + units(rules.rewardUnit(), used)
                + " already used): removed " + units(rules.rewardUnit(), removed);
    }

    private record ChosenAccelerator(Accelerator accelerator, long bonus) {
    }

    /** The first exclusion, in list order, that removes this purchase from earn; null if none. */
    private static Exclusion earnExclusion(RuleSet rules, Purchase purchase) {
        for (Exclusion exclusion : rules.exclusions()) {
            if (exclusion.excludesFrom().contains(ExclusionScope.EARN) && exclusion.when().matches(purchase)) {
                return exclusion;
            }
        }
        return null;
    }

    /**
     * Of the accelerators whose condition matches, the one with the largest positive bonus; on a tie the first in
     * list order wins. Null when none matches or none adds anything.
     */
    private static ChosenAccelerator chooseAccelerator(RuleSet rules, Purchase purchase, long base) {
        ChosenAccelerator best = null;
        for (Accelerator accelerator : rules.accelerators()) {
            if (!accelerator.when().matches(purchase)) {
                continue;
            }
            long bonus = bonus(accelerator.boost(), purchase.amount(), base);
            if (bonus > 0 && (best == null || bonus > best.bonus())) {
                best = new ChosenAccelerator(accelerator, bonus);
            }
        }
        return best;
    }

    /** Units the accelerator adds on top of the base, floored. A percent rate is always per transaction. */
    private static long bonus(Boost boost, BigDecimal amount, long base) {
        return switch (boost) {
            case Multiplier m -> BigDecimal.valueOf(base)
                    .multiply(m.factor().subtract(BigDecimal.ONE))
                    .setScale(0, RoundingMode.FLOOR)
                    .longValueExact();
            case Percent p -> Math.subtractExact(unitsFor(p, amount), base);
        };
    }

    private static String describeBonus(RuleSet rules, ChosenAccelerator chosen, BigDecimal amount) {
        String rate = switch (chosen.accelerator().boost()) {
            case Multiplier m -> m.factor().stripTrailingZeros().toPlainString() + "x the base rate";
            case Percent p -> p.percent().stripTrailingZeros().toPlainString() + "% on " + rupees(amount)
                    + " in place of the base rate";
        };
        return "Accelerator " + chosen.accelerator().key() + ", " + rate + ": bonus of "
                + units(rules.rewardUnit(), chosen.bonus());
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
            case PointsPerAmount p -> units(RewardUnit.POINTS, p.points()) + " per " + rupees(p.perAmount());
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
