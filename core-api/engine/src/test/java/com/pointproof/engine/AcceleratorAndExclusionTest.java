package com.pointproof.engine;

import static com.pointproof.engine.Fixtures.purchase;
import static com.pointproof.engine.Fixtures.purchaseAt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

class AcceleratorAndExclusionTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RewardsEngine engine = new RewardsEngine();

    @Test
    void dining1500OnGoldEarns200() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"));

        assertThat(result.earned()).isEqualTo(200);
        assertThat(result.appliedRuleKeys()).containsExactly("base", "dining-5x");
        assertThat(result.explanation()).anySatisfy(step -> {
            assertThat(step.ruleKey()).isEqualTo("dining-5x");
            assertThat(step.delta()).isEqualTo(160);
        });
    }

    @Test
    void unmentionedCategoryGetsBaseOnly() {
        assertThat(evaluate(Fixtures.gold(), purchase(Category.TRAVEL, "1500")).earned()).isEqualTo(40);
    }

    @Test
    void merchantAccelerator() {
        RewardResult result = evaluate(Fixtures.gold(), purchaseAt(Category.SHOPPING, "1500", "demo-style"));

        assertThat(result.earned()).isEqualTo(400);
        assertThat(result.appliedRuleKeys()).containsExactly("base", "partner-10x");
    }

    @Test
    void largestBonusWinsAcrossCategoryAndMerchant() {
        RewardResult result = evaluate(Fixtures.gold(), purchaseAt(Category.DINING, "1500", "demo-mart"));

        assertThat(result.earned()).isEqualTo(400);
        assertThat(result.appliedRuleKeys()).doesNotContain("dining-5x");
    }

    @Test
    void highestFactorWins() {
        RuleSet withDining3x = Fixtures.parseModified("demo-bank-gold.json", gold -> ((ArrayNode) gold.get("accelerators"))
                .add(JSON.readTree("""
                        {"key": "dining-3x", "when": {"categories": ["dining"]}, "earn": {"type": "multiplier", "factor": 3}}
                        """)));

        RewardResult result = evaluate(withDining3x, purchase(Category.DINING, "1500"));

        assertThat(result.earned()).isEqualTo(200);
        assertThat(result.appliedRuleKeys()).doesNotContain("dining-3x");
    }

    @Test
    void percentAccelerator() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchase(Category.DINING, "2000"));

        assertThat(result.earned()).isEqualTo(20000);
        assertThat(result.explanation())
                .extracting(ExplanationStep::ruleKey, ExplanationStep::delta)
                .containsExactly(
                        tuple("base", 2000L),
                        tuple("everyday-10pct", 18000L));
    }

    @Test
    void excludedMerchantFallsBackToBase() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchaseAt(Category.GROCERIES, "2000", "demo-mart"));

        assertThat(result.earned()).isEqualTo(2000);
        assertThat(result.appliedRuleKeys()).containsExactly("base");
    }

    @Test
    void fuelIsExcluded() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.FUEL, "2000"));

        assertThat(result.earned()).isZero();
        assertThat(result.explanation()).singleElement().satisfies(step -> {
            assertThat(step.ruleKey()).isEqualTo("no-fuel");
            assertThat(step.delta()).isZero();
        });
        assertThat(result.appliedRuleKeys()).containsExactly("no-fuel");
    }

    @Test
    void exclusionBeatsAccelerator() {
        RuleSet diningExcluded = Fixtures.parseModified("demo-bank-gold.json", gold ->
                ((ArrayNode) gold.get("exclusions").get(0).get("when").get("categories")).add("dining"));

        assertThat(evaluate(diningExcluded, purchase(Category.DINING, "1500")).earned()).isZero();
    }

    @Test
    void internationalIsExcludedFromEarn() {
        RewardResult result = evaluate(Fixtures.percentBack(), Fixtures.international(Category.SHOPPING, "5000"));

        assertThat(result.earned()).isZero();
        assertThat(result.appliedRuleKeys()).containsExactly("no-international");
    }

    @Test
    void excludedSpendLeavesStateUnchanged() {
        PeriodState state = new PeriodState(
                Map.of("dining-cap", 100L),
                Map.of("annual-5l", new BigDecimal("20000")),
                new BigDecimal("3000"),
                LocalDate.of(2026, 12, 1));

        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.FUEL, "2000"), state);

        assertThat(result.newState()).isEqualTo(state);
    }

    private RewardResult evaluate(RuleSet rules, Purchase purchase) {
        return engine.evaluate(rules, purchase, PeriodState.empty());
    }
}
