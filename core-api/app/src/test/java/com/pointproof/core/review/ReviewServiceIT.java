package com.pointproof.core.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class ReviewServiceIT {

    static final String DECISION = "{\"reviewer\": \"vinayak\", \"note\": \"matches the page\"}";
    static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    TestHttp http;
    Drafts drafts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        http = new TestHttp(port);
        drafts = new Drafts(jdbc, http);
    }

    HttpResponse<String> approve(long itemId) {
        return http.post("/admin/review/items/" + itemId + "/approve", TestHttp.ADMIN, DECISION);
    }

    @Test
    void listAndDetailShowTheDraftWithItemsSourcesAndDocuments() {
        long id = drafts.create(Drafts.extraction());

        String list = http.get("/admin/review/drafts", TestHttp.ADMIN).body();
        assertThat(list).contains("\"card_slug\":\"demo-bank-gold\"").contains("\"open_items\":6");

        JsonNode detail = JSON.readTree(http.get("/admin/review/drafts/" + id, TestHttp.ADMIN).body());
        assertThat(detail.path("status").asString()).isEqualTo("in_review");
        assertThat(detail.path("items")).hasSize(6);
        JsonNode source = detail.path("sources").get(0);
        String text = detail.path("documents").get(0).path("normalised_text").asString();
        assertThat(text.substring(source.path("char_start").asInt(), source.path("char_end").asInt()))
                .isEqualTo(source.path("quote").asString());
        assertThat(detail.path("not_stated").get(0).path("topic").asString()).isEqualTo("points expiry");
    }

    @Test
    void approveAndRejectWriteEventsWithReviewerAndTime() {
        long id = drafts.create(Drafts.extraction());
        long base = drafts.itemId(id, "base", "new_rule");
        long fees = drafts.itemId(id, "fees", "new_rule");

        assertThat(approve(base).statusCode()).isEqualTo(200);
        assertThat(http.post("/admin/review/items/" + fees + "/reject", TestHttp.ADMIN, DECISION).statusCode())
                .isEqualTo(200);

        assertThat(drafts.itemStatus(base)).isEqualTo("approved");
        assertThat(drafts.itemStatus(fees)).isEqualTo("rejected");
        var events = jdbc.sql("SELECT action, reviewer, note, at FROM review_event ORDER BY id")
                .query((rs, n) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3) + "|"
                        + (rs.getTimestamp(4) != null))
                .list();
        assertThat(events).containsExactly("approve_item|vinayak|matches the page|true",
                "reject_item|vinayak|matches the page|true");
        assertThat(approve(base).statusCode()).isEqualTo(409); // already decided
    }

    @Test
    void approvingARuleWithAnOpenQuoteMismatchIsRefused() {
        long id = drafts.create(Drafts.extraction().replace("Earn 4 Reward Points per", "Earn 5 Reward Points per"));
        long rule = drafts.itemId(id, "base", "new_rule");
        long mismatch = drafts.itemId(id, "base", "quote_mismatch");

        HttpResponse<String> refused = approve(rule);
        assertThat(refused.statusCode()).isEqualTo(409);
        assertThat(refused.body()).contains("quote_mismatch #" + mismatch);

        assertThat(approve(mismatch).statusCode()).isEqualTo(200);
        assertThat(approve(rule).statusCode()).isEqualTo(200);
    }

    @Test
    void editingReopensOnlyItemsOfChangedRules() {
        long id = drafts.create(Drafts.extraction());
        drafts.approveAll(id);
        ObjectNode rules = (ObjectNode) JSON.readTree(http.get("/admin/review/drafts/" + id, TestHttp.ADMIN).body())
                .path("rules");
        ((ObjectNode) rules.path("caps").get(0)).put("limit", 2000);
        String body = "{\"reviewer\": \"vinayak\", \"note\": \"cap is 2,000 in the MITC\", \"rules\": " + rules + "}";

        HttpResponse<String> response = http.put("/admin/review/drafts/" + id + "/rules", TestHttp.ADMIN, body);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(drafts.itemStatus(drafts.itemId(id, "dining-cap", "new_rule"))).isEqualTo("open");
        assertThat(drafts.itemStatus(drafts.itemId(id, "base", "new_rule"))).isEqualTo("approved");
        assertThat(drafts.itemStatus(drafts.itemId(id, "fees", "new_rule"))).isEqualTo("approved");
        assertThat(jdbc.sql("SELECT count(*) FROM review_item WHERE status = 'open'").query(Integer.class).single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT rules->'caps'->0->>'limit' FROM rule_set").query(String.class).single())
                .isEqualTo("2000");
        assertThat(jdbc.sql("SELECT count(*) FROM review_event WHERE action = 'edit_rules' AND before IS NOT NULL")
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void editThatBreaksTheSchemaIsRefusedAndChangesNothing() {
        long id = drafts.create(Drafts.extraction());
        String before = jdbc.sql("SELECT rules::text FROM rule_set").query(String.class).single();
        ObjectNode rules = (ObjectNode) JSON.readTree(before);
        ((ObjectNode) rules.path("accelerators").get(0).path("earn")).put("factor", 0);

        HttpResponse<String> response = http.put("/admin/review/drafts/" + id + "/rules", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\", \"rules\": " + rules + "}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("factor");
        assertThat(jdbc.sql("SELECT rules::text FROM rule_set").query(String.class).single()).isEqualTo(before);
    }

    @Test
    void rejectingADraftClosesIt() {
        long id = drafts.create(Drafts.extraction());
        assertThat(http.post("/admin/review/drafts/" + id + "/reject", TestHttp.ADMIN, DECISION).statusCode())
                .isEqualTo(200);
        assertThat(jdbc.sql("SELECT status FROM rule_set").query(String.class).single()).isEqualTo("rejected");
        assertThat(approve(drafts.itemId(id, "base", "new_rule")).statusCode()).isEqualTo(409);
    }

    @Test
    void goldenExampleNeedsASourceNote() {
        String example = """
                {"name": "shopping", "purchase": {"category": "shopping", "merchant": "demo-merchant",
                 "amount": 1500, "date": "2027-01-15", "channel": "offline", "international": false},
                 "expected_units": 40 %s}""";
        String path = "/admin/cards/" + drafts.cardId + "/golden-examples";

        assertThat(http.post(path, TestHttp.ADMIN, example.formatted("")).statusCode()).isEqualTo(400);
        assertThat(http.post(path, TestHttp.ADMIN, example.formatted(", \"source_note\": \"\"")).statusCode())
                .isEqualTo(400);
        HttpResponse<String> created = http.post(path, TestHttp.ADMIN,
                example.formatted(", \"source_note\": \"4 points per 150: 1500/150*4 = 40\""));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(http.get(path, TestHttp.ADMIN).body()).contains("\"expected_units\":40");
        assertThat(http.post(path, TestHttp.ADMIN, example.formatted(", \"source_note\": \"x\"").replace(
                "\"shopping\", \"merchant\"", "\"shoes\", \"merchant\"")).statusCode()).isEqualTo(400);
    }

    @Test
    void otherTokensAreRefused() {
        assertThat(http.get("/admin/review/drafts", TestHttp.SERVICE).statusCode()).isEqualTo(403);
        assertThat(http.get("/admin/review/drafts", "wrong-token").statusCode()).isEqualTo(401);
        assertThat(http.get("/admin/review/drafts", null).statusCode()).isEqualTo(401);
    }
}
