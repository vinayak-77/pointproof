package com.pointproof.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Fixtures;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestData;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class DraftIntakeIT {

    static final List<String> KEYS =
            List.of("base", "dining-10x", "dining-cap", "no-fuel-rent-wallet", "statement-credit", "fees");

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    TestHttp http;
    long cardId;
    long refreshId;
    String text;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        http.post("/admin/cards", TestHttp.ADMIN, TestData.GOLD_CARD);
        cardId = jdbc.sql("SELECT id FROM card").query(Long.class).single();
        refreshId = jdbc.sql("SELECT id FROM refresh").query(Long.class).single();
        jdbc.sql("UPDATE refresh SET status = 'extracting'").update();
        long sourceId = jdbc.sql("SELECT min(id) FROM card_source").query(Long.class).single();
        text = Fixtures.resource("demo-bank/gold-features.txt");
        jdbc.sql("""
                INSERT INTO source_document (card_id, card_source_id, url, kind, sha256, object_key, normalised_text)
                VALUES (:card, :source, 'https://www.demo-bank.example/cards/gold', 'html', :sha, 'raw/x', :text)""")
                .param("card", cardId).param("source", sourceId).param("sha", "a".repeat(64)).param("text", text)
                .update();
    }

    static String extraction() {
        return Fixtures.resource("demo-bank/extraction-gold.json");
    }

    HttpResponse<String> post(String extraction, Long jobId) {
        String body = """
                {"job_id": %s, "card_id": %d, "refresh_id": %d, "extraction": %s,
                 "model": "claude-sonnet-5-5", "prompt_version": "extract_rules.v1"}"""
                .formatted(jobId, cardId, refreshId, extraction);
        return http.post("/internal/rule-drafts", TestHttp.SERVICE, body);
    }

    List<String> items(String issue) {
        return jdbc.sql("SELECT rule_key FROM review_item WHERE issue = :issue ORDER BY id").param("issue", issue)
                .query(String.class).list();
    }

    int itemCount() {
        return jdbc.sql("SELECT count(*) FROM review_item").query(Integer.class).single();
    }

    String refreshStatus() {
        return jdbc.sql("SELECT status FROM refresh").query(String.class).single();
    }

    @Test
    void validExtractionWithAllQuotesBecomesAReviewQueue() {
        HttpResponse<String> response = post(extraction(), null);

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(response.body()).contains("\"status\":\"in_review\"").contains("\"version\":1");
        assertThat(items("new_rule")).containsExactlyElementsOf(KEYS);
        assertThat(itemCount()).isEqualTo(KEYS.size());
        assertThat(refreshStatus()).isEqualTo("done");

        var sources = jdbc.sql("SELECT rule_key, quote, char_start, char_end FROM rule_source ORDER BY id")
                .query((rs, n) -> new Object[] {rs.getString(2), rs.getInt(3), rs.getInt(4)}).list();
        assertThat(sources).hasSize(6);
        for (Object[] s : sources) {
            assertThat(text.substring((int) s[1], (int) s[2])).isEqualTo(s[0]);
        }
        String rules = jdbc.sql("SELECT rules::text FROM rule_set").query(String.class).single();
        assertThat(rules).contains("\"card\": \"demo-bank-gold\"").contains("\"version\": 1");
        assertThat(jdbc.sql("SELECT not_stated::text FROM rule_set").query(String.class).single())
                .contains("points expiry");
    }

    @Test
    void alteredQuoteAddsAQuoteMismatch() {
        post(extraction().replace("Earn 4 Reward Points per", "Earn 5 Reward Points per"), null);

        assertThat(items("quote_mismatch")).containsExactly("base");
        assertThat(itemCount()).isEqualTo(KEYS.size() + 1);
        assertThat(jdbc.sql("SELECT count(*) FROM rule_source WHERE source_document_id IS NULL")
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void ruleWithoutCitationAddsMissingQuote() {
        String withoutFeesCitation = extraction().replaceAll(
                ",\\s*\\{\\s*\"rule_key\": \"fees\",[^}]*}", "");
        assertThat(withoutFeesCitation).doesNotContain("\"rule_key\": \"fees\"");

        post(withoutFeesCitation, null);

        assertThat(items("missing_quote")).containsExactly("fees");
    }

    @Test
    void citationForAnUnknownRuleIsLowConfidence() {
        post(extraction().replace("\"rule_key\": \"fees\"", "\"rule_key\": \"joining-fee\""), null);

        assertThat(items("low_confidence")).containsExactly("joining-fee");
        assertThat(items("missing_quote")).containsExactly("fees");
    }

    @Test
    void factorZeroIsRejectedByValidationWithNoReviewItems() {
        HttpResponse<String> response = post(extraction().replace("\"factor\": 10", "\"factor\": 0"), null);

        assertThat(response.body()).contains("rejected_by_validation");
        assertThat(itemCount()).isZero();
        assertThat(jdbc.sql("SELECT validation_errors::text FROM rule_set").query(String.class).single())
                .contains("factor");
        assertThat(refreshStatus()).isEqualTo("failed");
    }

    @Test
    void sanityIssueIsLowConfidence() {
        post(extraction().replace("\"factor\": 10", "\"factor\": 25"), null);
        assertThat(items("low_confidence")).containsExactly("dining-10x");
    }

    @Test
    void versionsCountUpPerCard() {
        assertThat(post(extraction(), null).body()).contains("\"version\":1");
        assertThat(post(extraction(), null).body()).contains("\"version\":2");
    }

    @Test
    void retriedCallbackForTheSameJobReturnsTheSameDraft() {
        long jobId = jdbc.sql("SELECT min(id) FROM job").query(Long.class).single();
        String first = post(extraction(), jobId).body();
        String second = post(extraction(), jobId).body();

        assertThat(second).isEqualTo(first);
        assertThat(jdbc.sql("SELECT count(*) FROM rule_set").query(Integer.class).single()).isEqualTo(1);
    }
}
