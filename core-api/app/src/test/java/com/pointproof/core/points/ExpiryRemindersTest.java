package com.pointproof.core.points;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExpiryRemindersTest {

    @Test
    void theNearestThresholdReachedIsUsed() {
        assertThat(ExpiryReminders.threshold(0)).isEqualTo(7);
        assertThat(ExpiryReminders.threshold(7)).isEqualTo(7);
        assertThat(ExpiryReminders.threshold(8)).isEqualTo(30);
        assertThat(ExpiryReminders.threshold(30)).isEqualTo(30);
        assertThat(ExpiryReminders.threshold(31)).isEqualTo(60);
        assertThat(ExpiryReminders.threshold(60)).isEqualTo(60);
        assertThatThrownBy(() -> ExpiryReminders.threshold(61)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void numbersUseIndianGrouping() {
        assertThat(Numbers.group(999)).isEqualTo("999");
        assertThat(Numbers.group(12000)).isEqualTo("12,000");
        assertThat(Numbers.group(1234567)).isEqualTo("12,34,567");
        assertThat(Numbers.group(100000000)).isEqualTo("10,00,00,000");
    }

    @Test
    void theTextJoinsTheEngineFiguresAndNamesAMonthlyLimit() {
        var card = new PointsService.CardRef("demo", "Demo Bank Gold");
        var lot = new PointsService.Lot(1, 2, card, 12000, LocalDate.parse("2027-01-31"), 1, false, List.of(
                new PointsService.Value("flights", "partner_portal", new BigDecimal("6000.00"), 5000L, false),
                new PointsService.Value("cash", "statement_credit", new BigDecimal("2400.00"), null, true)), null);

        assertThat(ExpiryReminders.title(lot)).isEqualTo("Demo Bank Gold: 12,000 points expire tomorrow");
        assertThat(ExpiryReminders.body(lot)).isEqualTo("12,000 points on Demo Bank Gold expire on 31 Jan 2027. "
                + "Redeemed now they are worth ₹6,000.00 on the partner portal, or ₹2,400.00 as statement credit. "
                + "The card allows at most 5,000 points a month on the partner portal.");
    }

    @Test
    void pointsThatCannotBeValuedSayWhy() {
        var lot = new PointsService.Lot(1, 2, new PointsService.CardRef("new", "Demo New"), 500,
                LocalDate.parse("2027-03-01"), 0, false, List.of(),
                "This card's rules are not verified yet, so PointProof cannot value these points.");
        assertThat(ExpiryReminders.title(lot)).isEqualTo("Demo New: 500 points expire today");
        assertThat(ExpiryReminders.body(lot)).isEqualTo("500 points on Demo New expire on 1 Mar 2027. This card's "
                + "rules are not verified yet, so PointProof cannot value these points.");
    }
}
