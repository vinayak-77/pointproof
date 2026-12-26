package com.pointproof.core.recommend;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The merchant categorisation eval (F5-S2), run on every build: no model, no cost. Reads
 * evals/categorisation/labels.jsonl and writes evals/categorisation/results/latest.json.
 *
 * <ul>
 *   <li>known: statement-style text for a dictionary merchant; must be found with the right category.</li>
 *   <li>unknown: a local merchant the dictionary does not hold; must be left unknown (the user is asked).</li>
 *   <li>trap: a short alias inside a longer word; must not be matched to that merchant.</li>
 * </ul>
 */
class CategorisationEvalTest {

    /** Gates set from the first run (2026-12-17); raise them as the dictionary grows, never lower them. */
    static final double MIN_KNOWN_COVERAGE = 0.98;
    static final int MAX_WRONG_CATEGORIES = 0;

    @Test
    void dictionaryMeetsTheGate() throws IOException {
        Path dir = Path.of(System.getProperty("schemaDir")).resolveSibling("evals").resolve("categorisation");
        ObjectMapper mapper = JsonMapper.builder().build();
        MerchantDictionary dictionary = MerchantDictionary.load();

        int known = 0;
        int knownFound = 0;
        int wrong = 0;
        int abstainedCorrectly = 0;
        int others = 0;
        List<String> misses = new ArrayList<>();
        for (String line : Files.readAllLines(dir.resolve("labels.jsonl"))) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode row = mapper.readTree(line);
            String text = row.get("text").asString();
            String label = row.get("category").asString();
            String kind = row.get("kind").asString();
            var match = dictionary.find(text);
            String predicted = match.map(m -> m.entry().category().name().toLowerCase(Locale.ROOT)).orElse(null);
            if (predicted != null && !predicted.equals(label)) {
                wrong++;
                misses.add("WRONG " + text + " -> " + predicted + " (label " + label + ")");
            }
            if (kind.equals("known")) {
                known++;
                if (label.equals(predicted)) {
                    knownFound++;
                } else if (predicted == null) {
                    misses.add("MISSED " + text);
                }
            } else {
                others++;
                if (predicted == null) {
                    abstainedCorrectly++;
                }
            }
        }
        double coverage = (double) knownFound / known;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", known + others);
        result.put("known_rows", known);
        result.put("known_found_right", knownFound);
        result.put("known_coverage", Math.round(coverage * 1000) / 1000.0);
        result.put("wrong_categories", wrong);
        result.put("unknown_and_trap_rows", others);
        result.put("unknown_and_trap_left_unknown", abstainedCorrectly);
        result.put("dictionary_merchants", dictionary.entries().size());
        result.put("misses", misses);
        Files.createDirectories(dir.resolve("results"));
        Files.writeString(dir.resolve("results").resolve("latest.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result) + "\n");

        assertThat(wrong).as(String.join("\n", misses)).isLessThanOrEqualTo(MAX_WRONG_CATEGORIES);
        assertThat(coverage).as(String.join("\n", misses)).isGreaterThanOrEqualTo(MIN_KNOWN_COVERAGE);
    }
}
