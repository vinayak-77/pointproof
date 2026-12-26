package com.pointproof.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** F11: which spends count towards milestones and the fee waiver. */
class MilestoneCountingTest {

    private final RewardsEngine engine = new RewardsEngine();

    private static Purchase spend(Category category) {
        return new Purchase(category, null, new BigDecimal("1000"), LocalDate.of(2026, 12, 1), Channel.OFFLINE, false);
    }

    @Test
    void ordinarySpendCounts() {
        assertThat(engine.countsTowardsMilestones(Fixtures.gold(), spend(Category.DINING))).isTrue();
    }

    @Test
    void anExclusionFromMilestonesOnlyStopsIt() {
        // demo-bank-gold: "emi-no-milestones" removes EMI from milestones but not from earn.
        assertThat(engine.countsTowardsMilestones(Fixtures.gold(), spend(Category.EMI))).isFalse();
    }

    @Test
    void anExclusionFromEverythingStopsItToo() {
        // "no-fuel" has no excludes_from, so it removes fuel, rent and wallet loads from earn and milestones.
        assertThat(engine.countsTowardsMilestones(Fixtures.gold(), spend(Category.FUEL))).isFalse();
        assertThat(engine.countsTowardsMilestones(Fixtures.gold(), spend(Category.RENT))).isFalse();
    }
}
