package com.pointproof.engine;

import static com.pointproof.engine.Fixtures.purchase;
import static com.pointproof.engine.Fixtures.purchaseAt;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CapTest {

    private final RewardsEngine engine = new RewardsEngine();

    @Test
    void belowCapUnclipped() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"), Map.of("dining-cap", 2340L));

        assertThat(result.earned()).isEqualTo(200);
        assertThat(result.capsHit()).isEmpty();
        assertThat(result.newState().capUsed("dining-cap")).isEqualTo(2500);
    }

    @Test
    void partlyClipped() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"), Map.of("dining-cap", 2400L));

        assertThat(result.earned()).isEqualTo(140);
        assertThat(result.capsHit()).containsExactly("dining-cap");
    }

    @Test
    void exactlyAtCap() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"), Map.of("dining-cap", 2500L));

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.capsHit()).containsExactly("dining-cap");
    }

    @Test
    void aboveCapNeverNegative() {
        RewardResult result = evaluate(Fixtures.gold(), purchase(Category.DINING, "1500"), Map.of("dining-cap", 2600L));

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.newState().capUsed("dining-cap")).isEqualTo(2600);
    }

    @Test
    void unchosenAcceleratorCapUntouched() {
        RewardResult result = evaluate(Fixtures.gold(), purchaseAt(Category.DINING, "1500", "demo-mart"), Map.of());

        assertThat(result.newState().capUsed("partner-cap")).isEqualTo(360);
        assertThat(result.newState().capUsed("dining-cap")).isZero();
    }

    @Test
    void totalCapOnCashback() {
        RewardResult result = evaluate(Fixtures.cashback(), purchase(Category.ONLINE_SHOPPING, "2000"), Map.of("online-cap", 1450L));

        assertThat(result.earned()).isEqualTo(50);
        assertThat(result.capsHit()).containsExactly("online-cap");
    }

    @Test
    void globalCapClipsBaseOnlyPurchase() {
        RewardResult result = evaluate(Fixtures.cashback(), purchase(Category.GROCERIES, "2000"), Map.of("monthly-cap", 4990L));

        assertThat(result.earned()).isEqualTo(10);
        assertThat(result.capsHit()).containsExactly("monthly-cap");
    }

    @Test
    void globalCapAppliesAfterCategoryCap() {
        RewardResult result = evaluate(Fixtures.cashback(), purchase(Category.ONLINE_SHOPPING, "2000"),
                Map.of("online-cap", 0L, "monthly-cap", 4960L));

        assertThat(result.earned()).isEqualTo(40);
        assertThat(result.capsHit()).containsExactly("monthly-cap");
    }

    @Test
    void rupeeCapBonusOnlyLeavesBase() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchase(Category.DINING, "2000"), Map.of("everyday-cap", 95_000L));

        assertThat(result.earned()).isEqualTo(7000);
        assertThat(result.capsHit()).containsExactly("everyday-cap");
        assertThat(result.newState().capUsed("everyday-cap")).isEqualTo(100_000);
    }

    @Test
    void fullRupeeCapPaysBaseRate() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchase(Category.DINING, "2000"), Map.of("everyday-cap", 100_000L));

        assertThat(result.earned()).isEqualTo(2000);
    }

    @Test
    void scopedCapWithoutAccelerator() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchase(Category.INSURANCE, "30000"), Map.of("insurance-cap", 15_000L));

        assertThat(result.earned()).isEqualTo(5000);
        assertThat(result.capsHit()).containsExactly("insurance-cap");
        assertThat(result.newState().capUsed("insurance-cap")).isEqualTo(20_000);
    }

    @Test
    void scopedCapIgnoresOtherCategories() {
        RewardResult result = evaluate(Fixtures.percentBack(), purchase(Category.SHOPPING, "30000"), Map.of("insurance-cap", 20_000L));

        assertThat(result.earned()).isEqualTo(30_000);
        assertThat(result.capsHit()).isEmpty();
    }

    private RewardResult evaluate(RuleSet rules, Purchase purchase, Map<String, Long> capUsed) {
        return engine.evaluate(rules, purchase, new PeriodState(capUsed, Map.of(), BigDecimal.ZERO, null));
    }
}
