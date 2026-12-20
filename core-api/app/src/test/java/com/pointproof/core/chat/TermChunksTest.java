package com.pointproof.core.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class TermChunksTest {

    @Test
    void headingsNameSectionsAndShortParagraphsShareAPassage() {
        List<TermChunks.Chunk> chunks = TermChunks.chunk("""
                Intro line.

                ## Rewards

                Earn 4 points per ₹150.

                Earn 10X on dining.

                [page 2]

                ## Fees
                Annual fee ₹2,500.""");
        assertThat(chunks).extracting(TermChunks.Chunk::section).containsExactly(null, "Rewards", "Fees");
        assertThat(chunks.get(1).text()).isEqualTo("Earn 4 points per ₹150.\n\nEarn 10X on dining.");
        assertThat(chunks.get(2).text()).isEqualTo("Annual fee ₹2,500.");
    }

    @Test
    void longParagraphsAreCutAtSpacesUnderTheLimit() {
        String para = "word ".repeat(600).strip();
        List<TermChunks.Chunk> chunks = TermChunks.chunk(para);
        assertThat(chunks).hasSizeGreaterThan(2);
        assertThat(chunks).allSatisfy(c -> assertThat(c.text().length()).isLessThanOrEqualTo(TermChunks.MAX));
        assertThat(String.join(" ", chunks.stream().map(TermChunks.Chunk::text).toList())).isEqualTo(para);
    }

    @Test
    void questionsBecomeOrQueriesOfPlainWords() {
        assertThat(TermChunks.orQuery("Lounge access? (domestic) & fees!")).isEqualTo("lounge | access | domestic | fees");
        assertThat(TermChunks.orQuery("?!")).isEmpty();
    }
}
