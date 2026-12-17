package com.pointproof.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** F4-S2: "Report a problem". */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class ReportIT {

    static final String REPORT = "{\"rule_key\": \"dining-10x\", \"note\": \"The page now says 10x on dining.\"}";

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    TestHttp http;
    Drafts drafts;
    long published;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        drafts = new Drafts(jdbc, http);
        published = drafts.create(Drafts.extraction());
        drafts.publish(published);
    }

    HttpResponse<String> report(String body, String... headers) {
        return http.post("/api/v1/cards/demo-bank-gold/reports", null, body, headers);
    }

    @Test
    void aReportBecomesAnOpenUserReportItemOnThePublishedVersion() {
        HttpResponse<String> response = report(REPORT);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM review_item WHERE issue = 'user_report' AND status = 'open'
                AND rule_set_id = :set AND rule_key = 'dining-10x' AND detail = 'The page now says 10x on dining.'""")
                .param("set", published).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void badReportsAreRefused() {
        assertThat(report("{\"rule_key\": \"no-such-rule\", \"note\": \"x\"}").statusCode()).isEqualTo(400);
        assertThat(report("{\"rule_key\": \"dining-10x\", \"note\": \"   \"}").statusCode()).isEqualTo(400);
        assertThat(report("{\"rule_key\": \"dining-10x\", \"note\": \"" + "a".repeat(501) + "\"}").statusCode())
                .isEqualTo(400);
        assertThat(http.post("/api/v1/cards/no-such-card/reports", null, REPORT).statusCode()).isEqualTo(404);
    }

    @Test
    void theSixthReportFromOneClientInAnHourIs429() {
        for (int i = 0; i < 5; i++) {
            assertThat(report(REPORT).statusCode()).isEqualTo(202);
        }
        assertThat(report(REPORT).statusCode()).isEqualTo(429);
    }

    @Test
    void theClientHeaderCountsOnlyWithTheWebToken() {
        for (int i = 0; i < 5; i++) {
            report(REPORT, "X-Client-Ip", "203.0.113." + i);
        }
        // Without the web token the header is ignored: all five came from the same address.
        assertThat(report(REPORT, "X-Client-Ip", "203.0.113.99").statusCode()).isEqualTo(429);
        // With it, each browser address has its own allowance.
        HttpResponse<String> fromWeb = http.post("/api/v1/cards/demo-bank-gold/reports", TestHttp.WEB, REPORT,
                "X-Client-Ip", "198.51.100.7");
        assertThat(fromWeb.statusCode()).isEqualTo(202);
    }

    @Test
    void adminListsAndResolvesReportsWithoutTouchingThePublishedRules() {
        report(REPORT);
        String rulesBefore = jdbc.sql("SELECT rules::text FROM rule_set WHERE id = :id").param("id", published)
                .query(String.class).single();
        HttpResponse<String> list = http.get("/admin/reports", TestHttp.ADMIN);
        long id = jdbc.sql("SELECT id FROM review_item WHERE issue = 'user_report'").query(Long.class).single();

        HttpResponse<String> resolved = http.post("/admin/reports/" + id + "/resolve", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\", \"outcome\": \"dismissed\", \"note\": \"still 5x on the page\"}");

        assertThat(list.body()).contains("\"card_slug\":\"demo-bank-gold\"").contains("10x on dining");
        assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
        assertThat(resolved.body()).contains("\"status\":\"rejected\"");
        assertThat(http.post("/admin/reports/" + id + "/resolve", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\", \"outcome\": \"accepted\"}").statusCode()).isEqualTo(409);
        assertThat(jdbc.sql("SELECT note FROM review_event WHERE action = 'resolve_report'").query(String.class)
                .single()).isEqualTo("dismissed: still 5x on the page");
        assertThat(jdbc.sql("SELECT rules::text FROM rule_set WHERE id = :id").param("id", published)
                .query(String.class).single()).isEqualTo(rulesBefore);
        assertThat(http.get("/admin/reports", null).statusCode()).isEqualTo(401);
        assertThat(http.get("/admin/reports", TestHttp.WEB).statusCode()).isEqualTo(403);
    }
}
