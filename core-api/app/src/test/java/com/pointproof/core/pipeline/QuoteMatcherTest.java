package com.pointproof.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QuoteMatcherTest {

    @Test
    void exactMatchGivesOffsets() {
        String text = "## Rewards\nEarn 4 Reward Points per ₹150 spent.";
        var span = QuoteMatcher.find(text, "Earn 4 Reward Points per ₹150 spent.").orElseThrow();
        assertThat(text.substring(span.start(), span.end())).isEqualTo("Earn 4 Reward Points per ₹150 spent.");
    }

    @Test
    void matchesAcrossLineBreaksAndDoubleSpacesWithOriginalOffsets() {
        String text = "[page 2]\nBonus Reward Points on dining are\ncapped at  2,500 per statement cycle.\nNext";
        var span = QuoteMatcher.find(text, "Bonus Reward Points on dining are capped at 2,500 per statement cycle.")
                .orElseThrow();
        assertThat(text.substring(span.start(), span.end()))
                .isEqualTo("Bonus Reward Points on dining are\ncapped at  2,500 per statement cycle.");
    }

    @Test
    void oneChangedWordDoesNotMatch() {
        assertThat(QuoteMatcher.find("Earn 4 Reward Points per ₹150 spent.", "Earn 5 Reward Points per ₹150 spent."))
                .isEmpty();
    }

    @Test
    void caseMatters() {
        assertThat(QuoteMatcher.find("Earn 4 Reward Points", "earn 4 reward points")).isEmpty();
    }

    @Test
    void quoteLongerThanTextDoesNotMatch() {
        assertThat(QuoteMatcher.find("Earn 4", "Earn 4 Reward Points per ₹150 spent.")).isEmpty();
    }

    @Test
    void spacesInsideTokensAreNotIgnored() {
        // Whitespace runs between words collapse; a space that is not in the text is a difference.
        assertThat(QuoteMatcher.find("Annual fee ₹1,500 plus taxes", "Annual fee ₹ 1,500")).isEmpty();
    }

    @Test
    void blankQuoteNeverMatches() {
        assertThat(QuoteMatcher.find("anything", "  ")).isEmpty();
        assertThat(QuoteMatcher.find(null, "x")).isEmpty();
    }

    @Test
    void surroundingWhitespaceOfTheQuoteIsIgnored() {
        String text = "a  b c";
        var span = QuoteMatcher.find(text, "\n b c ").orElseThrow();
        assertThat(text.substring(span.start(), span.end())).isEqualTo("b c");
    }
}
