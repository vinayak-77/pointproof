package com.pointproof.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Invariants that must hold for every card, purchase and state: random inputs, checked against the engine's
 * results. A failure prints a shrunk counter-example, which then becomes a plain unit test.
 */
class EngineInvariantsTest {

    private static final List<RuleSet> CARDS = List.of(Fixtures.gold(), Fixtures.cashback(), Fixtures.percentBack());
    private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");
    private static final BigDecimal MAX_RUPEES = new BigDecimal("1000000");
    private static final LocalDate FIRST_OPEN_DATE = LocalDate.of(2026, 7, 1);
    private static final LocalDate LAST_OPEN_DATE = LocalDate.of(2027, 1, 15);

    private final RewardsEngine engine = new RewardsEngine();

    record Scenario(RuleSet rules, Purchase purchase, PeriodState state) {

        RewardResult evaluate(RewardsEngine engine) {
            return engine.evaluate(rules, purchase, state);
        }

        boolean excludedFrom(ExclusionScope scope) {
            return rules.exclusions().stream()
                    .anyMatch(exclusion -> exclusion.excludesFrom().contains(scope) && exclusion.when().matches(purchase));
        }
    }

    @Property
    void earnedIsNeverNegative(@ForAll("scenarios") Scenario scenario) {
        assertThat(scenario.evaluate(engine).earned()).isNotNegative();
    }

    @Property
    void earnExcludedPurchasesEarnOnlyMilestoneBonuses(@ForAll("scenarios") Scenario scenario) {
        RewardResult result = scenario.evaluate(engine);

        if (scenario.excludedFrom(ExclusionScope.EARN)) {
            long bonusUnits = result.milestonesReached().stream()
                    .map(MilestoneReached::reward)
                    .filter(Bonus.class::isInstance)
                    .mapToLong(reward -> scenario.rules().toUnits(((Bonus) reward).amount()))
                    .sum();
            assertThat(result.earned()).isEqualTo(bonusUnits);
        }
    }

    @Property
    void capCountersNeverGrowPastLimit(@ForAll("scenarios") Scenario scenario) {
        RewardResult result = scenario.evaluate(engine);

        for (Cap cap : scenario.rules().caps()) {
            long limit = scenario.rules().toUnits(cap.limit());
            long before = scenario.state().capUsed(cap.key());
            long after = result.newState().capUsed(cap.key());
            if (before <= limit) {
                assertThat(after).as("cap %s", cap.key()).isLessThanOrEqualTo(limit).isGreaterThanOrEqualTo(before);
            } else {
                assertThat(after).as("cap %s", cap.key()).isEqualTo(before);
            }
        }
    }

    @Property
    void explanationDeltasSumToEarned(@ForAll("scenarios") Scenario scenario) {
        RewardResult result = scenario.evaluate(engine);

        assertThat(result.explanation().stream().mapToLong(ExplanationStep::delta).sum()).isEqualTo(result.earned());
    }

    @Property
    void milestoneExcludedPurchasesNeverMoveMilestoneCounters(@ForAll("scenarios") Scenario scenario) {
        RewardResult result = scenario.evaluate(engine);

        if (scenario.excludedFrom(ExclusionScope.MILESTONES)) {
            for (Milestone milestone : scenario.rules().milestones()) {
                assertThat(result.newState().milestoneSpent(milestone.key()))
                        .as("milestone %s", milestone.key())
                        .isEqualByComparingTo(scenario.state().milestoneSpent(milestone.key()));
            }
            assertThat(result.milestonesReached()).isEmpty();
        }
    }

    @Provide
    Arbitrary<Scenario> scenarios() {
        return Arbitraries.of(CARDS).flatMap(rules -> Combinators.combine(purchases(), states(rules))
                .as((purchase, state) -> new Scenario(rules, purchase, state)));
    }

    private static Arbitrary<Purchase> purchases() {
        return Combinators.combine(
                        Arbitraries.of(Category.class),
                        Arbitraries.of("demo-merchant", "demo-mart", "demo-style"),
                        rupees(MIN_AMOUNT, MAX_RUPEES),
                        Arbitraries.of(Channel.class),
                        Arbitraries.of(true, false))
                .as((category, merchant, amount, channel, international) ->
                        new Purchase(category, merchant, amount, Fixtures.DEFAULT_DATE, channel, international));
    }

    /** Cap usage from 0 to 2x each limit (so some counters start above their limit), and random milestone spend. */
    private static Arbitrary<PeriodState> states(RuleSet rules) {
        List<Arbitrary<Map.Entry<String, Long>>> caps = new ArrayList<>();
        for (Cap cap : rules.caps()) {
            long limit = rules.toUnits(cap.limit());
            caps.add(Arbitraries.longs().between(0, 2 * limit).map(used -> Map.entry(cap.key(), used)));
        }
        List<Arbitrary<Map.Entry<String, BigDecimal>>> milestones = new ArrayList<>();
        for (Milestone milestone : rules.milestones()) {
            milestones.add(rupees(BigDecimal.ZERO, MAX_RUPEES).map(spent -> Map.entry(milestone.key(), spent)));
        }
        Arbitrary<LocalDate> openedOn = Arbitraries.longs()
                .between(FIRST_OPEN_DATE.toEpochDay(), LAST_OPEN_DATE.toEpochDay())
                .map(LocalDate::ofEpochDay)
                .injectNull(0.25);

        return Combinators.combine(
                        Combinators.combine(caps).as(EngineInvariantsTest::toMap),
                        Combinators.combine(milestones).as(EngineInvariantsTest::toMap),
                        rupees(BigDecimal.ZERO, MAX_RUPEES),
                        openedOn)
                .as(PeriodState::new);
    }

    private static Arbitrary<BigDecimal> rupees(BigDecimal min, BigDecimal max) {
        return Arbitraries.bigDecimals().between(min, max).ofScale(2);
    }

    private static <V> Map<String, V> toMap(List<Map.Entry<String, V>> entries) {
        Map<String, V> map = new HashMap<>();
        entries.forEach(entry -> map.put(entry.getKey(), entry.getValue()));
        return map;
    }
}
