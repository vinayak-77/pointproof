package com.pointproof.core.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Creates the Demo Bank Gold card with its normalised page, and drafts for it, through the real endpoints. */
public final class Drafts {

    private final JdbcClient jdbc;
    private final TestHttp http;
    public final long cardId;
    public final String text;

    public Drafts(JdbcClient jdbc, TestHttp http) {
        this.jdbc = jdbc;
        this.http = http;
        http.post("/admin/cards", TestHttp.ADMIN, TestData.GOLD_CARD);
        cardId = jdbc.sql("SELECT id FROM card").query(Long.class).single();
        long sourceId = jdbc.sql("SELECT min(id) FROM card_source").query(Long.class).single();
        text = Fixtures.resource("demo-bank/gold-features.txt");
        jdbc.sql("""
                INSERT INTO source_document (card_id, card_source_id, url, kind, sha256, object_key, normalised_text)
                VALUES (:card, :source, 'https://www.demo-bank.example/cards/gold', 'html', :sha, 'raw/x', :text)""")
                .param("card", cardId).param("source", sourceId).param("sha", "a".repeat(64)).param("text", text)
                .update();
    }

    /** The hand-written extraction of the Demo Bank Gold page (6 rule keys, every quote present). */
    public static String extraction() {
        return Fixtures.resource("demo-bank/extraction-gold.json");
    }

    /** schema/examples/demo-bank-gold.json as an extraction without citations. */
    public static String exampleWithoutCitations() {
        return "{\"rule_set\": " + Fixtures.example("demo-bank-gold.json") + ", \"citations\": [], \"not_stated\": []}";
    }

    public long create(String extraction) {
        String body = """
                {"job_id": null, "card_id": %d, "refresh_id": null, "extraction": %s,
                 "model": "claude-sonnet-5-5", "prompt_version": "extract_rules.v1"}""".formatted(cardId, extraction);
        HttpResponse<String> response = http.post("/internal/rule-drafts", TestHttp.SERVICE, body);
        assertThat(response.statusCode()).isEqualTo(202);
        return jdbc.sql("SELECT max(id) FROM rule_set").query(Long.class).single();
    }

    public long itemId(long draftId, String ruleKey, String issue) {
        return jdbc.sql("""
                SELECT id FROM review_item WHERE rule_set_id = :set AND rule_key = :key AND issue = :issue""")
                .param("set", draftId).param("key", ruleKey).param("issue", issue).query(Long.class).single();
    }

    public String itemStatus(long itemId) {
        return jdbc.sql("SELECT status FROM review_item WHERE id = :id").param("id", itemId).query(String.class)
                .single();
    }

    /** For {@link #extraction()} (dining 10x): adds three golden examples, approves everything and publishes the draft. */
    public void publish(long draftId) {
        String[][] examples = {{"shopping 1500", "shopping", "", "40"}, {"dining 1500", "dining", "", "400"},
                {"dining 1500 near cap", "dining", "\"state\": {\"cap_used\": {\"dining-cap\": 2400}},", "140"}};
        long existing = jdbc.sql("SELECT count(*) FROM golden_example").query(Long.class).single();
        for (String[] e : existing > 0 ? new String[0][] : examples) {
            String body = """
                    {"name": "%s", "purchase": {"category": "%s", "amount": 1500, "date": "2027-01-15",
                     "channel": "offline", "international": false}, %s "expected_units": %s,
                     "source_note": "F1 worked example"}""".formatted(e[0], e[1], e[2], e[3]);
            assertThat(http.post("/admin/cards/" + cardId + "/golden-examples", TestHttp.ADMIN, body).statusCode())
                    .isEqualTo(201);
        }
        approveAll(draftId);
        HttpResponse<String> r = http.post("/admin/review/drafts/" + draftId + "/publish", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\"}");
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }

    /** Approves every open item: quote problems first, then the rules. */
    public void approveAll(long draftId) {
        var ids = jdbc.sql("""
                SELECT id FROM review_item WHERE rule_set_id = :set AND status = 'open'
                ORDER BY (issue = 'new_rule'), id""").param("set", draftId).query(Long.class).list();
        for (long id : ids) {
            HttpResponse<String> r = http.post("/admin/review/items/" + id + "/approve", TestHttp.ADMIN,
                    "{\"reviewer\": \"vinayak\", \"note\": \"checked against the terms\"}");
            assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        }
    }
}
