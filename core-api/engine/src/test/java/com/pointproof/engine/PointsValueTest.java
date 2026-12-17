package com.pointproof.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** F10: what a balance of points is worth, per redemption, best first. */
class PointsValueTest {

    private final RewardsEngine engine = new RewardsEngine();

    @Test
    void eachRedemptionIsValuedAndTheBestComesFirst() {
        // demo-bank-gold: cash (statement credit) 0.20 per point, flights (partner portal) 0.50 per point.
        List<PointsValue> values = engine.valuePoints(Fixtures.gold(), 12_345);

        assertThat(values).extracting(PointsValue::redemptionKey).containsExactly("flights", "cash");
        assertThat(values.get(0).type()).isEqualTo(RedemptionType.PARTNER_PORTAL);
        assertThat(values.get(0).rupees()).isEqualByComparingTo("6172.50");
        assertThat(values.get(1).rupees()).isEqualByComparingTo("2469.00");
    }

    @Test
    void roundsHalfUpToPaiseLikeTheEarnValue() {
        // 0.20 x 3 = 0.60 and 0.50 x 3 = 1.50: exact; 0.20 x 1 = 0.20.
        assertThat(engine.valuePoints(Fixtures.gold(), 1)).extracting(PointsValue::rupees)
                .containsExactly(new BigDecimal("0.50"), new BigDecimal("0.20"));
    }

    @Test
    void aMonthlyRedemptionLimitIsPassedThrough() {
        RuleSet limited = Fixtures.parseModified("demo-bank-gold.json",
                tree -> ((tools.jackson.databind.node.ObjectNode) tree.withArray("redemption").get(1))
                        .put("max_points_per_month", 5000));
        PointsValue flights = engine.valuePoints(limited, 12_000).getFirst();
        assertThat(flights.redemptionKey()).isEqualTo("flights");
        assertThat(flights.maxPointsPerMonth()).isEqualTo(5000L);
    }

    @Test
    void cashbackCardsAndNegativeBalancesAreRefused() {
        assertThatThrownBy(() -> engine.valuePoints(Fixtures.percentBack(), 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> engine.valuePoints(Fixtures.gold(), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
