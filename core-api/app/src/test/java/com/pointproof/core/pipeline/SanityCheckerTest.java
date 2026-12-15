package com.pointproof.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Fixtures;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class SanityCheckerTest {

    static final RuleSetParser PARSER = new RuleSetParser();

    static RuleSet gold(String from, String to) {
        String json = Fixtures.example("demo-bank-gold.json");
        if (from != null) {
            assertThat(json).contains(from);
            json = json.replace(from, to);
        }
        return PARSER.parse(json);
    }

    @ParameterizedTest
    @ValueSource(strings = {"demo-bank-gold.json", "demo-cashback.json", "demo-percent-back.json"})
    void theDemoFixturesHaveNoIssues(String file) {
        RuleSet rules = PARSER.parse(Fixtures.example(file));
        assertThat(SanityChecker.check(rules, List.of(quotes(rules)))).isEmpty();
    }

    @Test
    void factor25IsAnIssue() {
        var issues = SanityChecker.check(gold("\"factor\": 5", "\"factor\": 25"), List.of());
        assertThat(issues).singleElement().satisfies(i -> {
            assertThat(i.ruleKey()).isEqualTo("dining-5x");
            assertThat(i.detail()).contains("25");
        });
    }

    @Test
    void percent30IsAnIssue() {
        String json = Fixtures.example("demo-percent-back.json");
        assertThat(json).contains("\"percent\": 10 }");
        RuleSet rules = PARSER.parse(json.replace("\"percent\": 10 }", "\"percent\": 30 }"));
        assertThat(SanityChecker.check(rules, List.of(quotes(rules))))
                .extracting(SanityChecker.Issue::detail).containsExactly("percent 30 is outside 0 to 25");
    }

    @Test
    void diningBothExcludedAndAcceleratedIsAnIssue() {
        var issues = SanityChecker.check(gold("\"categories\": [\"fuel\", \"rent\", \"wallet_load\"]",
                "\"categories\": [\"fuel\", \"rent\", \"wallet_load\", \"dining\"]"), List.of());
        assertThat(issues).singleElement().satisfies(i -> {
            assertThat(i.ruleKey()).isEqualTo("dining-5x");
            assertThat(i.detail()).contains("dining");
        });
    }

    @Test
    void notModelledQuoteMissingFromTheDocumentsIsAnIssue() {
        RuleSet rules = PARSER.parse(Fixtures.example("demo-percent-back.json"));
        assertThat(rules.notModelled()).isNotEmpty();
        assertThat(SanityChecker.check(rules, List.of("unrelated text")))
                .extracting(SanityChecker.Issue::detail).contains("not_modelled quote not found in the documents");
    }

    static String quotes(RuleSet rules) {
        return String.join("\n", rules.notModelled().stream().map(n -> n.quote()).toList());
    }
}
