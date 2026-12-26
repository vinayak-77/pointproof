package com.pointproof.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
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

        Earn earn = rules.earn();
        List<ExplanationStep> explanation = new ArrayList<>();
        List<String> appliedRuleKeys = new ArrayList<>();
        List<String> capsHit = new ArrayList<>();
        Map<String, Long> capUsed = new HashMap<>(state.capUsed());
        BigDecimal cycle = state.cycleEligibleSpend();
        BigDecimal newCycle = cycle;
        long earned = 0;

        Exclusion earnExclusion = firstExclusion(rules, purchase, ExclusionScope.EARN);
        if (earnExclusion != null) {
            // Excluded from earn: no base, accelerator or cap; cap counters and cycle spend stay as they were.
            appliedRuleKeys.add(earnExclusion.key());
            explanation.add(new ExplanationStep(earnExclusion.key(),
                    "Excluded from earn by rule " + earnExclusion.key() + ", so nothing is earned", 0));
        } else if (earn.minTxnAmount() != null && amount.compareTo(earn.minTxnAmount()) < 0) {
            // Below the minimum nothing is earned at all: no base, no accelerator, no cap counted.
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

        Map<String, BigDecimal> milestoneSpend = new HashMap<>(state.milestoneSpend());
        List<MilestoneReached> milestonesReached = new ArrayList<>();
        Exclusion milestoneExclusion = firstExclusion(rules, purchase, ExclusionScope.MILESTONES);
        if (milestoneExclusion != null) {
            // An exclusion that also removed earn is already listed; one that removes milestones only is added here.
            if (!appliedRuleKeys.contains(milestoneExclusion.key())) {
                appliedRuleKeys.add(milestoneExclusion.key());
                explanation.add(new ExplanationStep(milestoneExclusion.key(),
                        "Not counted towards milestones by rule " + milestoneExclusion.key(), 0));
            }
        } else {
            for (Milestone milestone : rules.milestones()) {
                if (!countsTowards(milestone, purchase, state.cardOpenedOn())) {
                    continue;
                }
                BigDecimal before = state.milestoneSpent(milestone.key());
                BigDecimal after = before.add(amount);
                milestoneSpend.put(milestone.key(), after);
                boolean reached = before.compareTo(milestone.spendThreshold()) < 0
                        && milestone.spendThreshold().compareTo(after) <= 0;
                if (reached) {
                    // A bonus is paid in full: caps limit earn, not milestone rewards.
                    long delta = milestone.reward() instanceof Bonus bonus ? rules.toUnits(bonus.amount()) : 0;
                    earned = Math.addExact(earned, delta);
                    milestonesReached.add(new MilestoneReached(milestone.key(), milestone.reward()));
                    explanation.add(new ExplanationStep(milestone.key(),
                            describeMilestone(rules, milestone, delta), delta));
                }
            }
        }

        PeriodState newState = new PeriodState(capUsed, milestoneSpend, newCycle, state.cardOpenedOn());
        return new RewardResult(earned, rules.rewardUnit(), value(rules, earned), appliedRuleKeys,
                capsHit, milestonesReached, explanation, newState);
    }

    /**
     * Whether a purchase counts towards a milestone. A card setup window milestone counts only from the card open
     * date (inclusive) to open date + window days (exclusive), and never when the open date is unknown.
     */
    private static boolean countsTowards(Milestone milestone, Purchase purchase, LocalDate cardOpenedOn) {
        if (milestone.period() != Period.CARD_SETUP_WINDOW) {
            return true;
        }
        if (cardOpenedOn == null || purchase.date() == null || milestone.windowDays() == null) {
            return false;
        }
        LocalDate windowEnd = cardOpenedOn.plusDays(milestone.windowDays());
        return !purchase.date().isBefore(cardOpenedOn) && purchase.date().isBefore(windowEnd);
    }

    private static String describeMilestone(RuleSet rules, Milestone milestone, long delta) {
        String reward = switch (milestone.reward()) {
            case Bonus b -> "bonus of " + units(rules.rewardUnit(), delta);
            case Voucher v -> v.description() + " worth " + rupees(v.value());
            case Benefit b -> b.description();
        };
        return "Milestone " + milestone.key() + " reached at " + rupees(milestone.spendThreshold()) + " spend: " + reward;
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

    /** The first exclusion, in list order, that removes this purchase from {@code scope}; null if none. */
    private static Exclusion firstExclusion(RuleSet rules, Purchase purchase, ExclusionScope scope) {
        for (Exclusion exclusion : rules.exclusions()) {
            if (exclusion.excludesFrom().contains(scope) && exclusion.when().matches(purchase)) {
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

    /**
     * Whether a purchase counts towards milestones and the annual fee waiver: true unless an exclusion that removes
     * spend from milestones matches it. The fee waiver uses the same rule because the schema has no waiver-only
     * exclusion (F11 D2).
     */
    public boolean countsTowardsMilestones(RuleSet rules, Purchase purchase) {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(purchase, "purchase");
        return firstExclusion(rules, purchase, ExclusionScope.MILESTONES) == null;
    }

    /**
     * What {@code points} are worth through each of the card's redemptions, best value first (ties by the order the
     * card lists them). Used for points already held, such as a lot about to expire (F10). Same rounding as
     * {@link RewardResult#valueByRedemption()}.
     *
     * @throws IllegalArgumentException for a cashback card, which holds no points, or a negative balance
     */
    public List<PointsValue> valuePoints(RuleSet rules, long points) {
        Objects.requireNonNull(rules, "rules");
        if (rules.rewardUnit() != RewardUnit.POINTS) {
            throw new IllegalArgumentException("a cashback card holds no points");
        }
        if (points < 0) {
            throw new IllegalArgumentException("points must not be negative");
        }
        Map<String, BigDecimal> value = value(rules, points);
        List<PointsValue> out = new ArrayList<>();
        for (Redemption r : rules.redemption()) {
            out.add(new PointsValue(r.key(), r.type(), value.get(r.key()), r.maxPointsPerMonth()));
        }
        out.sort(Comparator.comparing(PointsValue::rupees).reversed());
        return List.copyOf(out);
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
