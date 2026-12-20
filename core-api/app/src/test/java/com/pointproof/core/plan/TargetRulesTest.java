package com.pointproof.core.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.plan.TargetService.Target;
import com.pointproof.core.plan.TargetService.Worth;
import com.pointproof.core.recommend.PeriodWindows;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Period;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** F11: period ends, splitting an amount like the usual spending, and when a nudge is due. */
class TargetRulesTest {

    @Test
    void periodEnds() {
        PeriodWindows w = new PeriodWindows(15, 4);
        assertThat(TargetService.periodEnd(w, Period.CALENDAR_QUARTER, LocalDate.of(2026, 10, 1)))
                .isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(TargetService.periodEnd(w, Period.CARD_YEAR, LocalDate.of(2026, 4, 1)))
                .isEqualTo(LocalDate.of(2027, 3, 31));
        // Statement on the 15th: the cycle from 16 Jan ends on 15 Feb.
        assertThat(TargetService.periodEnd(w, Period.STATEMENT_CYCLE, LocalDate.of(2027, 1, 16)))
                .isEqualTo(LocalDate.of(2027, 2, 15));
    }

    @Test
    void anAmountIsSplitLikeTheUsualSpendingInWholeRupees() {
        LocalDate on = LocalDate.of(2026, 12, 20);
        List<SpendMix.Part> mix = List.of(
                new SpendMix.Part(Category.DINING, Channel.OFFLINE, new BigDecimal("6000")),
                new SpendMix.Part(Category.GROCERIES, Channel.UPI, new BigDecimal("3000")),
                new SpendMix.Part(Category.FUEL, Channel.OFFLINE, new BigDecimal("1000")));
        List<Purchase> parts = SpendMix.split(mix, new BigDecimal("10001.50"), on);
        // 10,002 rupees: groceries 3,000 (30%), fuel 1,000 (10%), dining the remaining 6,002.
        assertThat(parts).extracting(Purchase::category).containsExactly(Category.DINING, Category.GROCERIES,
                Category.FUEL);
        assertThat(parts).extracting(p -> p.amount().toPlainString()).containsExactly("6002", "3000", "1000");
        assertThat(parts.get(1).channel()).isEqualTo(Channel.UPI);
        assertThat(parts).allMatch(p -> p.date().equals(on));
    }

    @Test
    void nudgesAreDueNearTheTargetAndBeforeTheDeadlineWhenWorthIt() {
        assertThat(TargetNudges.due(target(85, 40, null))).containsExactly("near");
        assertThat(TargetNudges.due(target(85, 10, null))).isEmpty(); // too close to the deadline for "near"
        assertThat(TargetNudges.due(target(50, 25, "120.00"))).containsExactly("30d");
        assertThat(TargetNudges.due(target(50, 25, "-5.00"))).isEmpty(); // not worth it
        assertThat(TargetNudges.due(target(90, 20, "1.00"))).containsExactly("near", "30d");
    }

    private static Target target(int percent, long daysLeft, String difference) {
        Worth worth = difference == null ? null
                : new Worth(BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO, "Other", BigDecimal.ONE,
                        new BigDecimal(difference), "text");
        return new Target("k", "milestone", "label", "k", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, percent,
                false, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31), daysLeft, "reward", null, worth, null);
    }
}
