package com.pointproof.engine;

import static com.pointproof.engine.Fixtures.purchase;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BaseEarnTest {

    private final RewardsEngine engine = new RewardsEngine();

    @Test
    void shopping1500Earns40() {
        RewardResult result = engine.evaluate(Fixtures.gold(), purchase(Category.SHOPPING, "1500"), PeriodState.empty());

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.unit()).isEqualTo(RewardUnit.POINTS);
        assertThat(result.valueByRedemption().get("cash")).isEqualByComparingTo("8.00");
        assertThat(result.valueByRedemption().get("flights")).isEqualByComparingTo("20.00");
    }

    @Test
    void belowOneBlockEarnsZero() {
        assertThat(earned(Fixtures.gold(), Category.SHOPPING, "149")).isZero();
    }

    @Test
    void flooredPerTransaction() {
        assertThat(earned(Fixtures.gold(), Category.SHOPPING, "299")).isEqualTo(4);
    }

    @Test
    void paiseAreFlooredNotRounded() {
        assertThat(earned(Fixtures.gold(), Category.SHOPPING, "1499.99")).isEqualTo(36);
    }

    @Test
    void cycleTotalRounding() {
        PeriodState state = new PeriodState(Map.of(), Map.of(), new BigDecimal("150"), null);

        RewardResult result = engine.evaluate(Fixtures.cashback(), purchase(Category.GROCERIES, "99"), state);

        assertThat(result.earned()).isEqualTo(1);
    }

    @Test
    void percentBaseEarn() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), purchase(Category.SHOPPING, "2000"), PeriodState.empty());

        assertThat(result.earned()).isEqualTo(2000);
        assertThat(result.unit()).isEqualTo(RewardUnit.CASHBACK);
        assertThat(result.valueByRedemption()).containsOnlyKeys("cashback");
        assertThat(result.valueByRedemption().get("cashback")).isEqualByComparingTo("20.00");
    }

    @Test
    void percentFloorsToWholePaise() {
        assertThat(earned(Fixtures.percentBack(), Category.SHOPPING, "1234.56")).isEqualTo(1234);
    }

    @Test
    void belowMinimumTransactionEarnsZero() {
        RewardResult result = engine.evaluate(Fixtures.percentBack(), purchase(Category.SHOPPING, "99"), PeriodState.empty());

        assertThat(result.earned()).isZero();
        assertThat(result.explanation()).singleElement().satisfies(step -> {
            assertThat(step.ruleKey()).isEqualTo("base");
            assertThat(step.delta()).isZero();
            assertThat(step.description()).contains("₹100");
        });
    }

    @Test
    void exactlyMinimumTransactionEarns() {
        assertThat(earned(Fixtures.percentBack(), Category.SHOPPING, "100")).isEqualTo(100);
    }

    @Test
    void nonPositiveAmountThrows() {
        RuleSet gold = Fixtures.gold();
        assertThatThrownBy(() -> engine.evaluate(gold, purchase(Category.SHOPPING, "0"), PeriodState.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> engine.evaluate(gold, purchase(Category.SHOPPING, "-10"), PeriodState.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private long earned(RuleSet rules, Category category, String amount) {
        return engine.evaluate(rules, purchase(category, amount), PeriodState.empty()).earned();
    }
}
