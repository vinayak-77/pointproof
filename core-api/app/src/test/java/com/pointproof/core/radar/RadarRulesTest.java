package com.pointproof.core.radar;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RadarRulesTest {

    @Test
    void rulesAreComparedByKeyIgnoringSpacing() {
        Map<String, String> before = new LinkedHashMap<>();
        before.put("base", "4 points on every Rs 150.");
        before.put("dining-5x", "5X on dining.");
        before.put("fees", "Annual fee Rs 2,500.");
        Map<String, String> after = new LinkedHashMap<>();
        after.put("base", "4 points  on every\nRs 150.");
        after.put("dining-5x", "2X on dining.");
        after.put("welcome", "A lounge pass.");

        List<ChangeHistory.RuleChange> changes = ChangeHistory.compare(before, after);

        assertThat(changes).containsExactly(
                new ChangeHistory.RuleChange("dining-5x", "changed", "5X on dining.", "2X on dining."),
                new ChangeHistory.RuleChange("welcome", "added", null, "A lounge pass."),
                new ChangeHistory.RuleChange("fees", "removed", "Annual fee Rs 2,500.", null));
    }

    @Test
    void theNotificationBodySaysWhatChangedAndWhatItIsBasedOn() {
        assertThat(ChangeImpact.body(List.of("Dining drops from 5X to 2X", "The fee rises."), new BigDecimal("-640.50"),
                "spends")).isEqualTo("Dining drops from 5X to 2X. The fee rises. On your spending over the last year,"
                        + " this costs you about ₹640.50 a year. See the old and new terms side by side.");
        assertThat(ChangeImpact.body(List.of(), new BigDecimal("-1000"), "questionnaire")).isEqualTo(
                "The bank changed this card's terms. On your answers to the questionnaire, this costs you about ₹1,000"
                        + " a year. See the old and new terms side by side.");
    }

    @Test
    void passagesNeedTextAndAKnownType() {
        var ok = new ChangeDetection.Passage("Fees", "a", null, "fee", "s");
        var empty = new ChangeDetection.Passage("Fees", " ", null, "fee", "s");
        var guess = new ChangeDetection.Passage("Fees", "a", "b", "guess", "s");

        assertThat(ChangeDetection.validate(new ChangeDetection.Changes(null, 1L, 2L, "mock", List.of(ok)))).isEmpty();
        assertThat(ChangeDetection.validate(new ChangeDetection.Changes(null, 1L, 2L, "mock", List.of(empty, guess))))
                .containsExactly("changes[0]: old_text or new_text required",
                        "changes[1].change_type: one of cap, cosmetic, earn_rate, exclusion, fee, milestone, redemption,"
                                + " unclassified");
        assertThat(ChangeDetection.validate(new ChangeDetection.Changes(null, null, 2L, "mock", List.of())))
                .hasSize(1);
    }
}
