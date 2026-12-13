package com.pointproof.engine;

import static com.pointproof.engine.Fixtures.purchase;
import static com.pointproof.engine.Fixtures.purchaseAt;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MilestoneAndStateTest {

    private final RewardsEngine engine = new RewardsEngine();

    // Demo Bank Gold

    @Test
    void crossingMilestonePaysOnce() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), spent("annual-5l", "499000"));

        assertThat(result.earned()).isEqualTo(10_040);
        assertThat(result.explanation()).anySatisfy(step -> {
            assertThat(step.ruleKey()).isEqualTo("annual-5l");
            assertThat(step.delta()).isEqualTo(10_000);
        });
    }

    @Test
    void afterMilestoneNoBonus() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), spent("annual-5l", "500500"));

        assertThat(result.earned()).isEqualTo(40);
    }

    @Test
    void exactlyReachingThresholdPays() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), spent("annual-5l", "498500"));

        assertThat(result.earned()).isEqualTo(10_040);
    }

    @Test
    void excludedSpendDoesNotCountTowardsMilestone() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.FUEL, "2000"), spent("annual-5l", "499000"));

        assertThat(result.earned()).isZero();
        assertThat(result.newState().milestoneSpent("annual-5l")).isEqualByComparingTo("499000");
    }

    @Test
    void emiEarnsButSkipsMilestones() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.EMI, "15000"), spent("annual-5l", "499000"));

        assertThat(result.earned()).isEqualTo(400);
        assertThat(result.milestonesReached()).isEmpty();
        assertThat(result.newState().milestoneSpent("annual-5l")).isEqualByComparingTo("499000");
        assertThat(result.appliedRuleKeys()).contains("base", "emi-no-milestones");
    }

    @Test
    void voucherMilestoneAddsNoPoints() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), spent("quarter-1-5l", "149000"));

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.milestonesReached()).containsExactly(
                new MilestoneReached("quarter-1-5l", new Voucher(new BigDecimal("1500"), "Demo Travel voucher")));
    }

    @Test
    void welcomeInsideWindow() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"),
                welcomeState(LocalDate.of(2027, 1, 1)));

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.milestonesReached()).singleElement().satisfies(reached -> {
            assertThat(reached.key()).isEqualTo("welcome");
            assertThat(reached.reward()).isInstanceOf(Benefit.class);
        });
    }

    @Test
    void welcomeWindowEndIsExclusive() {
        // 2026-10-17 + 90 days = 2027-01-15, the purchase date: the window has just closed.
        RewardResult closed = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"),
                welcomeState(LocalDate.of(2026, 10, 17)));
        assertThat(closed.milestonesReached()).extracting(MilestoneReached::key).doesNotContain("welcome");
        assertThat(closed.newState().milestoneSpent("welcome")).isEqualByComparingTo("49000");

        RewardResult open = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"),
                welcomeState(LocalDate.of(2026, 10, 18)));
        assertThat(open.milestonesReached()).extracting(MilestoneReached::key).contains("welcome");
    }

    @Test
    void welcomeWithoutOpenDateIsSkipped() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), welcomeState(null));

        assertThat(result.milestonesReached()).extracting(MilestoneReached::key).doesNotContain("welcome");
        assertThat(result.newState().milestoneSpent("welcome")).isEqualByComparingTo("49000");
    }

    @Test
    void explanationKeysExistInRuleSet() {
        RuleSet gold = Fixtures.gold();
        PeriodState state = new PeriodState(Map.of("dining-cap", 2400L), Map.of(), BigDecimal.ZERO, null);

        RewardResult result = engine.evaluate(gold, purchase(Category.DINING, "1500"), state);

        assertThat(result.explanation()).extracting(ExplanationStep::ruleKey).allMatch(ruleKeys(gold)::contains);
        assertThat(result.explanation().stream().mapToLong(ExplanationStep::delta).sum()).isEqualTo(result.earned());
    }

    @Test
    void inputStateIsNotModified() {
        PeriodState state = new PeriodState(
                Map.of("dining-cap", 100L),
                Map.of("annual-5l", new BigDecimal("499000"), "welcome", new BigDecimal("49000")),
                new BigDecimal("3000"),
                LocalDate.of(2027, 1, 1));

        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"), state);

        assertThat(result.newState()).isNotSameAs(state);
        assertThat(state.capUsed()).containsExactly(Map.entry("dining-cap", 100L));
        assertThat(state.milestoneSpent("annual-5l")).isEqualByComparingTo("499000");
        assertThat(state.milestoneSpent("welcome")).isEqualByComparingTo("49000");
        assertThat(state.milestoneSpend()).hasSize(2);
        assertThat(state.cycleEligibleSpend()).isEqualByComparingTo("3000");
        assertThat(state.cardOpenedOn()).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    // Demo Percent Back

    @Test
    void voucherOnCashbackCard() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), purchase(Category.DINING, "1500"), spent("quarter-1l", "99000"));

        assertThat(result.earned()).isEqualTo(15_000);
        assertThat(result.milestonesReached()).containsExactly(
                new MilestoneReached("quarter-1l", new Voucher(new BigDecimal("1000"), "Demo Shop voucher")));
    }

    @Test
    void bonusMilestoneInRupees() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), purchaseAt(Category.GROCERIES, "2000", "demo-mart"),
                spent("annual-3l", "299000"));

        assertThat(result.earned()).isEqualTo(52_000);
    }

    @Test
    void belowMinimumStillCountsTowardsMilestones() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), purchase(Category.DINING, "99"), PeriodState.empty());

        assertThat(result.earned()).isZero();
        assertThat(result.newState().milestoneSpent("quarter-1l")).isEqualByComparingTo("99");
    }

    @Test
    void earnOnlyExclusionStillCountsTowardsMilestones() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), Fixtures.international(Category.SHOPPING, "5000"),
                PeriodState.empty());

        assertThat(result.earned()).isZero();
        assertThat(result.newState().milestoneSpent("quarter-1l")).isEqualByComparingTo("5000");
    }

    private static PeriodState spent(String milestoneKey, String rupees) {
        return new PeriodState(Map.of(), Map.of(milestoneKey, new BigDecimal(rupees)), BigDecimal.ZERO, null);
    }

    private static PeriodState welcomeState(LocalDate cardOpenedOn) {
        return new PeriodState(Map.of(), Map.of("welcome", new BigDecimal("49000")), BigDecimal.ZERO, cardOpenedOn);
    }

    private static Set<String> ruleKeys(RuleSet rules) {
        Set<String> keys = new HashSet<>();
        keys.add(rules.earn().key());
        rules.accelerators().forEach(rule -> keys.add(rule.key()));
        rules.caps().forEach(rule -> keys.add(rule.key()));
        rules.exclusions().forEach(rule -> keys.add(rule.key()));
        rules.milestones().forEach(rule -> keys.add(rule.key()));
        return keys;
    }
}
