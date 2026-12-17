package com.pointproof.core.recommend;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RecommendReasonTest {

    @Test
    void rupeesUseIndianGroupingAndTwoDecimals() {
        assertThat(Rupees.format(new BigDecimal("150000"))).isEqualTo("₹1,50,000.00");
        assertThat(Rupees.format(new BigDecimal("12345678.5"))).isEqualTo("₹1,23,45,678.50");
        assertThat(Rupees.format(new BigDecimal("999"))).isEqualTo("₹999.00");
        assertThat(Rupees.format(new BigDecimal("0.4"))).isEqualTo("₹0.40");
    }

    /** The roadmap's F5-S2 example, on schema/examples (dining 5x): 200 points, worth ₹40.00 as statement credit. */
    @Test
    void roadmapExampleGoldBeatsCashbackOnDining() {
        var purchase = new com.pointproof.engine.Purchase(com.pointproof.engine.Category.DINING, null,
                new BigDecimal("1500"), java.time.LocalDate.parse("2027-01-15"), com.pointproof.engine.Channel.OFFLINE,
                false);
        var engine = new com.pointproof.engine.RewardsEngine();
        var gold = PeriodStatesTest.rules("demo-bank-gold.json");
        var cashback = PeriodStatesTest.rules("demo-cashback.json");
        var g = engine.evaluate(gold, purchase, com.pointproof.engine.PeriodState.empty());
        var c = engine.evaluate(cashback, purchase, com.pointproof.engine.PeriodState.empty());
        assertThat(g.earned()).isEqualTo(200);
        assertThat(g.valueByRedemption().get(RecommendService.pickRedemption(gold, null).key()))
                .isEqualByComparingTo("40.00");
        assertThat(c.valueByRedemption().get(RecommendService.pickRedemption(cashback, null).key()))
                .isEqualByComparingTo("15.00");
    }

    @Test
    void cashCanBeChosenWithoutAPreference() {
        var rules = PeriodStatesTest.rules("demo-bank-gold.json");
        assertThat(RecommendService.pickRedemption(rules, null).key()).isEqualTo("cash");
        assertThat(RecommendService.pickRedemption(rules, "partner_portal").key()).isEqualTo("flights");
        assertThat(RecommendService.pickRedemption(rules, "vouchers").key()).isEqualTo("cash");
    }
}
