package com.pointproof.core.radar;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.Fixtures;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/** F9: a changed page is diffed, its passages reviewed, and a published change is costed for every holder. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class RadarIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired Radar radar;
    TestHttp http;
    Accounts accounts;
    Drafts drafts;
    long firstDoc;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        accounts = new Accounts(http, mail);
        drafts = new Drafts(jdbc, http);
        firstDoc = jdbc.sql("SELECT id FROM source_document").query(Long.class).single();
    }

    /** A second, changed fetch of the same source; its text is saved later through the endpoint. */
    long secondDocument() {
        long source = jdbc.sql("SELECT min(id) FROM card_source").query(Long.class).single();
        return jdbc.sql("""
                INSERT INTO source_document (card_id, card_source_id, url, kind, sha256, object_key)
                VALUES (:card, :source, 'https://www.demo-bank.example/cards/gold', 'html', :sha, 'raw/y')
                RETURNING id""").param("card", drafts.cardId).param("source", source).param("sha", "b".repeat(64))
                .query(Long.class).single();
    }

    int diffJobs() {
        return jdbc.sql("SELECT count(*) FROM job WHERE type = 'terms.diff'").query(Integer.class).single();
    }

    HttpResponse<String> passages(long doc, String changes) {
        return http.post("/internal/term-changes", TestHttp.SERVICE, """
                {"job_id": null, "source_document_id": %d, "previous_document_id": %d, "model": "mock",
                 "changes": %s}""".formatted(doc, firstDoc, changes));
    }

    static final String TWO_PASSAGES = """
            [{"section": "Fees", "old_text": "Annual fee: Rs 2,500. Waived on spends of Rs 3,00,000 a year.",
              "new_text": "Annual fee: Rs 3,500. Waived on spends of Rs 5,00,000 a year.", "change_type": "fee",
              "summary": "The annual fee goes up from Rs 2,500 to Rs 3,500 and the waiver needs Rs 5,00,000"},
             {"section": "Contact", "old_text": "Call 1800-000-000", "new_text": "Call 1800 000 000",
              "change_type": "cosmetic", "summary": "Phone number formatting"}]""";

    @Test
    void aChangedPageQueuesOneDiffAgainstThePreviousVersion() {
        assertThat(http.put("/internal/source-documents/" + firstDoc + "/text", TestHttp.SERVICE,
                "{\"text\": \"first\"}").statusCode()).isEqualTo(200);
        assertThat(diffJobs()).as("the first version has nothing to compare with").isZero();

        long second = secondDocument();
        String body = "{\"text\": \"Annual fee: Rs 3,500.\"}";
        assertThat(http.put("/internal/source-documents/" + second + "/text", TestHttp.SERVICE, body).statusCode())
                .isEqualTo(200);
        assertThat(http.put("/internal/source-documents/" + second + "/text", TestHttp.SERVICE, body).statusCode())
                .isEqualTo(200);

        assertThat(diffJobs()).isEqualTo(1);
        String payload = jdbc.sql("SELECT payload::text FROM job WHERE type = 'terms.diff'").query(String.class)
                .single();
        assertThat(payload).contains("\"source_document_id\": " + second)
                .contains("\"previous_document_id\": " + firstDoc).contains("\"card_id\": " + drafts.cardId);
        HttpResponse<String> text = http.get("/internal/source-documents/" + second + "/text", TestHttp.SERVICE);
        assertThat(text.statusCode()).isEqualTo(200);
        assertThat(text.body()).contains("Annual fee: Rs 3,500.");
        assertThat(http.get("/internal/source-documents/" + second + "/text", TestHttp.ADMIN).statusCode())
                .isEqualTo(403);
    }

    @Test
    void passagesAreStoredOnceAndAnAdminClosesTheCosmeticOne() {
        long second = secondDocument();
        HttpResponse<String> stored = passages(second, TWO_PASSAGES);
        assertThat(stored.statusCode()).as(stored.body()).isEqualTo(200);
        assertThat(stored.body()).contains("\"stored\":2");
        assertThat(passages(second, TWO_PASSAGES).body()).as("sent again").contains("\"stored\":0");

        HttpResponse<String> bad = passages(second, """
                [{"section": "Fees", "old_text": "a", "new_text": "b", "change_type": "guess"}]""");
        assertThat(bad.statusCode()).isEqualTo(400);
        assertThat(bad.body()).contains("change_type");

        JsonNode open = Accounts.json(http.get("/admin/term-changes", TestHttp.ADMIN));
        assertThat(open).hasSize(2);
        long cosmetic = 0;
        for (JsonNode c : open) {
            if (c.get("change_type").asString().equals("cosmetic")) {
                cosmetic = c.get("id").asLong();
            }
        }
        HttpResponse<String> closed = http.post("/admin/term-changes/" + cosmetic + "/close", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\"}");
        assertThat(closed.statusCode()).as(closed.body()).isEqualTo(200);
        assertThat(closed.body()).contains("\"status\":\"closed\"").contains("\"closed_by\":\"vinayak\"");
        assertThat(http.post("/admin/term-changes/" + cosmetic + "/close", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\"}").statusCode()).as("closing twice is fine").isEqualTo(200);
        assertThat(Accounts.json(http.get("/admin/term-changes", TestHttp.ADMIN))).hasSize(1);
        assertThat(Accounts.json(http.get("/admin/term-changes?status=closed", TestHttp.ADMIN))).hasSize(1);
        assertThat(http.get("/admin/term-changes", TestHttp.SERVICE).statusCode()).isEqualTo(403);
    }

    void golden(String name, String category, String state, long expected) {
        String body = """
                {"name": "%s", "purchase": {"category": "%s", "merchant": "demo-merchant", "amount": 1500,
                 "date": "2027-01-15", "channel": "offline", "international": false}, %s
                 "expected_units": %d, "source_note": "F1 worked example"}"""
                .formatted(name, category, state == null ? "" : "\"state\": " + state + ",", expected);
        assertThat(http.post("/admin/cards/" + drafts.cardId + "/golden-examples", TestHttp.ADMIN, body)
                .statusCode()).isEqualTo(201);
    }

    void publish(String rules) {
        long id = drafts.create("{\"rule_set\": " + rules + ", \"citations\": [], \"not_stated\": []}");
        drafts.approveAll(id);
        HttpResponse<String> r = http.post("/admin/review/drafts/" + id + "/publish", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\"}");
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }

    void questionnaire(String token, String body) {
        HttpResponse<String> r = http.put("/api/v1/me/profile", token, body);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }

    void holds(String token) {
        assertThat(http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"demo-bank-gold\"}").statusCode())
                .isEqualTo(201);
    }

    JsonNode inbox(String token) {
        return Accounts.json(http.get("/api/v1/me/notifications", token));
    }

    @Test
    void aPublishedFeeRiseIsCostedForEveryHolderAndOnlyLosersAreTold() {
        golden("shopping 1500", "shopping", null, 40);
        golden("dining 1500", "dining", null, 200);
        golden("dining 1500 near cap", "dining", "{\"cap_used\": {\"dining-cap\": 2400}}", 140);
        String v1 = Fixtures.example("demo-bank-gold.json");
        publish(v1);

        String asha = accounts.token("asha@example.com"); // ₹30,000 a month: the fee was waived, now it is not
        String ravi = accounts.token("ravi@example.com"); // ₹5,000 a month: never waived, pays ₹1,000 more
        String meera = accounts.token("meera@example.com"); // ₹50,000 a month: waived before and after
        String dev = accounts.token("dev@example.com"); // no spending known
        for (String t : new String[] {asha, ravi, meera, dev}) {
            holds(t);
        }
        questionnaire(asha, "{\"other\": 30000}");
        questionnaire(ravi, "{\"other\": 5000}");
        questionnaire(meera, "{\"other\": 50000}");
        long second = secondDocument();
        assertThat(passages(second, TWO_PASSAGES).statusCode()).isEqualTo(200);

        String v2 = v1.replace("\"annual_fee\": 2500, \"waiver_spend\": 300000",
                "\"annual_fee\": 3500, \"waiver_spend\": 500000");
        assertThat(v2).isNotEqualTo(v1);
        publish(v2);

        long v2Id = jdbc.sql("SELECT id FROM rule_set WHERE status = 'published'").query(Long.class).single();
        assertThat(jdbc.sql("SELECT count(*) FROM term_change WHERE status = 'published' AND rule_set_id = :r")
                .param("r", v2Id).query(Integer.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM change_impact").query(Integer.class).single())
                .as("dev has no spending to measure").isEqualTo(3);

        // Asha: ₹3,60,000 a year, below the new ₹5,00,000 waiver: the ₹3,500 fee is now paid.
        JsonNode ashaInbox = inbox(asha).get("items");
        assertThat(ashaInbox).hasSize(1);
        assertThat(ashaInbox.get(0).get("type").asString()).isEqualTo("DEVALUATION");
        assertThat(ashaInbox.get(0).get("title").asString())
                .isEqualTo("Demo Bank Gold: terms changed, about ₹3,500 a year less");
        assertThat(ashaInbox.get(0).get("body").asString())
                .startsWith("The annual fee goes up from Rs 2,500 to Rs 3,500 and the waiver needs Rs 5,00,000.")
                .contains("your answers to the questionnaire").doesNotContain("Phone number");
        assertThat(ashaInbox.get(0).get("link").asString()).isEqualTo("/cards/demo-bank-gold/changes");
        assertThat(yearlyChange("asha@example.com")).isEqualByComparingTo("-3500");
        assertThat(inbox(ravi).get("items")).hasSize(1);
        assertThat(yearlyChange("ravi@example.com")).isEqualByComparingTo("-1000");
        assertThat(inbox(meera).get("items")).as("still waived: nothing changes for her").isEmpty();
        assertThat(yearlyChange("meera@example.com")).isEqualByComparingTo("0");
        assertThat(inbox(dev).get("items")).isEmpty();

        JsonNode history = Accounts.json(http.get("/api/v1/cards/demo-bank-gold/changes", null));
        assertThat(history.get("name").asString()).isEqualTo("Demo Bank Gold");
        JsonNode versions = history.get("versions");
        assertThat(versions).hasSize(2);
        assertThat(versions.get(0).get("version").asInt()).isEqualTo(2);
        assertThat(versions.get(0).get("current").asBoolean()).isTrue();
        assertThat(versions.get(0).get("change_types").toString()).isEqualTo("[\"cosmetic\",\"fee\"]");
        assertThat(versions.get(0).get("summaries")).hasSize(1);
        assertThat(versions.get(1).get("current").asBoolean()).isFalse();
        assertThat(http.get("/api/v1/cards/no-such-card/changes", null).statusCode()).isEqualTo(404);
    }

    java.math.BigDecimal yearlyChange(String email) {
        return jdbc.sql("""
                SELECT i.yearly_change FROM change_impact i JOIN app_user u ON u.id = i.user_id
                WHERE u.email = :e""").param("e", email).query(java.math.BigDecimal.class).single();
    }

    @Test
    void theNightlyRunIsClaimedOncePerDate() {
        LocalDate night = LocalDate.of(2027, 1, 10);
        assertThat(radar.runNight(night)).as("no published card yet").isZero();
        assertThat(radar.runNight(night)).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM radar_run").query(Integer.class).single()).isEqualTo(1);

        drafts.publish(drafts.create(Drafts.extraction()));
        LocalDate busy = night.plusDays(1);
        assertThat(radar.runNight(busy)).as("the refresh from adding the card is still fetching").isZero();

        jdbc.sql("UPDATE refresh SET status = 'done'").update();
        LocalDate next = night.plusDays(2);
        assertThat(radar.runNight(next)).isEqualTo(1);
        assertThat(radar.runNight(next)).as("already claimed").isZero();
        assertThat(jdbc.sql("SELECT requested_by FROM refresh ORDER BY id DESC LIMIT 1").query(String.class)
                .single()).isEqualTo("radar");
    }
}
