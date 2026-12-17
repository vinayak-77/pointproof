package com.pointproof.core.recommend;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** schema/examples/demo-bank-gold.json: dining 5x with a 2,500-point bonus cap each statement cycle. */
class PeriodStatesTest {

    final RuleSet gold = rules("demo-bank-gold.json");
    final PeriodStates states = new PeriodStates();

    static RuleSet rules(String file) {
        try {
            return new RuleSetParser().parse(Files.readString(Path.of(System.getProperty("schemaDir"), "examples", file)));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static Purchase dining(String date) {
        return new Purchase(Category.DINING, null, new BigDecimal("15000"), LocalDate.parse(date), Channel.OFFLINE,
                false);
    }

    @Test
    void spendsInTheCurrentCycleFillTheCap() {
        // Each ₹15,000 dining spend: 400 base, 1,600 bonus. Two spends use 2,500 (cap) of bonus.
        var replay = states.replay(gold, new PeriodWindows(15, null), null,
                List.of(dining("2027-03-16"), dining("2027-03-20")), LocalDate.parse("2027-03-25"));
        assertThat(replay.state().capUsed("dining-cap")).isEqualTo(2500);
        assertThat(replay.spendsThisCycle()).isEqualTo(2);
        assertThat(replay.cycleStart()).isEqualTo(LocalDate.parse("2027-03-16"));
    }

    @Test
    void aNewCycleEmptiesTheCapButNotTheQuarterOrYear() {
        var replay = states.replay(gold, new PeriodWindows(15, null), null,
                List.of(dining("2027-03-16"), dining("2027-03-20")), LocalDate.parse("2027-04-16"));
        assertThat(replay.state().capUsed("dining-cap")).isZero();
        assertThat(replay.spendsThisCycle()).isZero();
        assertThat(replay.state().milestoneSpent("annual-5l")).isEqualByComparingTo("30000");
        assertThat(replay.state().milestoneSpent("quarter-1-5l")).isEqualByComparingTo("0"); // April is Q2
    }

    @Test
    void spendsAfterTheAskedDateAreIgnoredAndTheOpenDateIsKept() {
        LocalDate opened = LocalDate.parse("2027-03-01");
        var replay = states.replay(gold, new PeriodWindows(15, 3), opened, List.of(dining("2027-03-30")),
                LocalDate.parse("2027-03-25"));
        assertThat(replay.state().capUsed("dining-cap")).isZero();
        assertThat(replay.state().cardOpenedOn()).isEqualTo(opened);
    }
}
