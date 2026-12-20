package com.pointproof.core.beta;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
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
import tools.jackson.databind.JsonNode;

/** R1: feedback, per-user limits and the month-to-date LLM total. Invite-only is off here (the default). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pointproof.beta.recommend-per-hour=3", "pointproof.beta.feedback-per-day=2"})
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class BetaIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    TestHttp http;
    Accounts accounts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        accounts = new Accounts(http, mail);
    }

    @Test
    void withInviteOnlyOffAnyoneCanSignIn() {
        assertThat(accounts.start("new@example.com").statusCode()).isEqualTo(202);
        assertThat(Accounts.json(http.get("/admin/invites", TestHttp.ADMIN)).get("invite_only").asBoolean())
                .isFalse();
    }

    @Test
    void feedbackFromUsersAndVisitorsIsListedForTheAdminAndLimitedPerDay() {
        String asha = accounts.token("asha@example.com");
        HttpResponse<String> mine = http.post("/api/v1/me/feedback", asha,
                "{\"page\": \"/wallet?tab=points\", \"message\": \"  The add button is hard to find.  \"}");
        assertThat(mine.statusCode()).as(mine.body()).isEqualTo(201);
        HttpResponse<String> visitor = http.post("/api/v1/feedback", TestHttp.WEB,
                "{\"page\": \"/cards/demo-bank-gold\", \"message\": \"Please add HDFC Infinia.\"}",
                "X-Client-Ip", "203.0.113.7");
        assertThat(visitor.statusCode()).isEqualTo(201);

        JsonNode open = Accounts.json(http.get("/admin/feedback", TestHttp.ADMIN));
        assertThat(open).hasSize(2);
        JsonNode fromAsha = open.get(1);
        assertThat(fromAsha.get("page").asString()).as("query string dropped").isEqualTo("/wallet");
        assertThat(fromAsha.get("message").asString()).isEqualTo("The add button is hard to find.");
        assertThat(fromAsha.get("user_email").asString()).isEqualTo("asha@example.com");
        assertThat(open.get(0).get("user_email").isNull()).isTrue();

        long id = open.get(0).get("id").asLong();
        JsonNode closed = Accounts.json(http.post("/admin/feedback/" + id + "/close", TestHttp.ADMIN,
                "{\"reviewer\": \"vinayak\"}"));
        assertThat(closed.get("status").asString()).isEqualTo("closed");
        assertThat(Accounts.json(http.get("/admin/feedback", TestHttp.ADMIN))).hasSize(1);
        assertThat(Accounts.json(http.get("/admin/feedback?status=closed", TestHttp.ADMIN))).hasSize(1);

        assertThat(http.post("/api/v1/me/feedback", asha, "{\"page\": \"/wallet\", \"message\": \"\"}")
                .statusCode()).isEqualTo(400);
        assertThat(http.post("/api/v1/me/feedback", asha, "{\"page\": \"https://evil.example\", \"message\": \"x\"}")
                .statusCode()).isEqualTo(400);
        assertThat(http.post("/api/v1/me/feedback", asha, "{\"page\": \"/wallet\", \"message\": \"two\"}")
                .statusCode()).isEqualTo(201);
        assertThat(http.post("/api/v1/me/feedback", asha, "{\"page\": \"/wallet\", \"message\": \"three\"}")
                .statusCode()).as("limit of 2 a day").isEqualTo(429);
        assertThat(http.post("/api/v1/feedback", asha, "{\"page\": \"/\", \"message\": \"x\"}").statusCode())
                .as("the visitor endpoint is for the web server only").isEqualTo(403);
    }

    @Test
    void recommendIsLimitedPerUserPerHour() {
        String asha = accounts.token("asha@example.com");
        String ask = "{\"amount\": 1000, \"category\": \"dining\"}";
        for (int i = 0; i < 3; i++) {
            assertThat(http.post("/api/v1/me/recommend", asha, ask).statusCode()).isNotEqualTo(429);
        }
        HttpResponse<String> limited = http.post("/api/v1/me/recommend", asha, ask);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(limited.body()).contains("too many questions in the last hour");
        String ravi = accounts.token("ravi@example.com");
        assertThat(http.post("/api/v1/me/recommend", ravi, ask).statusCode()).as("per user").isNotEqualTo(429);
    }

    @Test
    void theMonthToDateTotalCountsEveryPurposeThisMonthOnly() {
        jdbc.sql("""
                INSERT INTO llm_call (purpose, model, input_tokens, output_tokens, cache_read_tokens, cost_usd_micros,
                    latency_ms, cache_hit, stop_reason, created_at)
                VALUES ('extract', 'claude-sonnet-5-5', 1, 1, 0, 150000, 1, false, 'end_turn', now()),
                       ('chat', 'claude-haiku-5-5', 1, 1, 0, 2000, 1, false, 'end_turn', now()),
                       ('chat', 'claude-haiku-5-5', 1, 1, 0, 999000, 1, false, 'end_turn', now() - interval '40 days')""")
                .update();

        JsonNode month = Accounts.json(http.get("/internal/llm-calls/month", TestHttp.SERVICE));

        assertThat(month.get("cost_usd_micros").asLong()).isEqualTo(152000);
        assertThat(month.get("calls").asLong()).isEqualTo(2);
        assertThat(month.get("month").asString()).matches("\\d{4}-\\d{2}");
    }
}
