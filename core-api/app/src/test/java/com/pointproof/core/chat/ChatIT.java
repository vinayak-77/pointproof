package com.pointproof.core.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.Fixtures;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * F6: the chat's server side. A fake AI service (a plain HTTP server in this test) answers turns with a fixed event
 * stream; the agent's tools are called the way the AI service calls them. Asha holds Demo Bank Gold and Demo Cashback
 * (as in RecommendIT). The daily quota is 3 here to keep the test short.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pointproof.chat.daily-quota=3", "pointproof.chat.monthly-cap-usd=10"})
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class ChatIT {

    static final List<String> AI_REQUESTS = new CopyOnWriteArrayList<>();
    static final HttpServer AI = fakeAiService();

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired TermChunks termChunks;
    TestHttp http;
    String asha;
    long ashaId;
    long gold;
    Drafts drafts;

    static HttpServer fakeAiService() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/agent/turn", ChatIT::turn);
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void turn(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        {
                if (exchange.getRequestHeaders().containsKey("Upgrade")) {
                    // What uvicorn does with an HTTP/2 upgrade request that has a body.
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                AI_REQUESTS.add(exchange.getRequestHeaders().getFirst("Authorization") + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] body = """
                        event: status
                        data: {"text": "Checking your wallet"}

                        event: answer
                        data: {"text": "Use Demo Bank Gold [1].", "citations": [], "outcome": "grounded"}

                        event: done
                        data: {}

                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
        }
    }

    @DynamicPropertySource
    static void aiService(DynamicPropertyRegistry registry) {
        registry.add("pointproof.chat.ai-service-url", () -> "http://127.0.0.1:" + AI.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        AI.stop(0);
    }

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        AI_REQUESTS.clear();
        http = new TestHttp(port);
        drafts = new Drafts(jdbc, http);
        drafts.publish(drafts.create(Drafts.extraction()));
        long card = jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network) VALUES ('demo-cashback', 'Demo Bank', 'Demo Cashback',
                'visa') RETURNING id""").query(Long.class).single();
        jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, published_at, published_by)
                VALUES (:card, 1, 'published', CAST(:rules AS jsonb), 2, now(), 'vinayak')""")
                .param("card", card).param("rules", Fixtures.example("demo-cashback.json")).update();
        asha = new Accounts(http, mail).token("asha@example.com");
        ashaId = jdbc.sql("SELECT id FROM app_user WHERE email = 'asha@example.com'").query(Long.class).single();
        gold = add("demo-bank-gold");
        add("demo-cashback");
    }

    long add(String slug) {
        HttpResponse<String> r = http.post("/api/v1/me/wallet", asha, "{\"card_slug\": \"" + slug + "\"}");
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return Accounts.json(r).get("id").asLong();
    }

    String agent(String path) {
        return "/internal/agent/users/" + ashaId + path;
    }

    @Test
    void toolsAnswerFromTheSameServicesAsTheApp() {
        HttpResponse<String> wallet = http.get(agent("/wallet"), TestHttp.SERVICE);
        assertThat(wallet.statusCode()).isEqualTo(200);
        JsonNode cards = Accounts.json(wallet);
        assertThat(cards).hasSize(2);
        assertThat(cards.get(0).get("slug").asString()).isEqualTo("demo-bank-gold");
        assertThat(cards.get(0).get("rules_verified").asBoolean()).isTrue();

        JsonNode classified = Accounts.json(http.post(agent("/classify"), TestHttp.SERVICE,
                "{\"merchant\": \"STARBUCKS COFFEE MUMBAI\"}"));
        assertThat(classified.get("category").asString()).isEqualTo("dining");
        JsonNode unknown = Accounts.json(http.post(agent("/classify"), TestHttp.SERVICE,
                "{\"merchant\": \"ZQXW TRADERS\"}"));
        assertThat(unknown.get("category").isNull()).isTrue();

        JsonNode best = Accounts.json(http.post(agent("/recommend"), TestHttp.SERVICE,
                "{\"category\": \"dining\", \"amount\": 1500, \"channel\": \"offline\"}"));
        assertThat(best.get("cards").get(0).get("value").decimalValue()).isEqualByComparingTo("80.00");

        JsonNode one = Accounts.json(http.post(agent("/calculate"), TestHttp.SERVICE,
                "{\"card_slug\": \"demo-cashback\", \"category\": \"dining\", \"amount\": 1500, \"channel\": \"offline\"}"));
        assertThat(one.get("card").get("value").decimalValue()).isEqualByComparingTo("15.00");
        assertThat(http.post(agent("/calculate"), TestHttp.SERVICE,
                "{\"card_slug\": \"no-such-card\", \"category\": \"dining\", \"amount\": 1500, \"channel\": \"offline\"}").statusCode())
                .isEqualTo(404);

        JsonNode rules = Accounts.json(http.get("/internal/agent/cards/demo-bank-gold/rules", TestHttp.SERVICE));
        assertThat(rules.get("sources").toString()).contains("dining-10x");

        assertThat(http.get(agent("/compare"), TestHttp.SERVICE).statusCode()).isEqualTo(200);
        // Users cannot call the tools, and a deleted or unknown user gets nothing.
        assertThat(http.get(agent("/wallet"), asha).statusCode()).isEqualTo(403);
        assertThat(http.get("/internal/agent/users/999999/wallet", TestHttp.SERVICE).statusCode()).isEqualTo(401);
    }

    @Test
    void termsAreSplitIntoPassagesAndSearchedByWord() {
        long doc = jdbc.sql("SELECT id FROM source_document").query(Long.class).single();
        HttpResponse<String> saved = http.put("/internal/source-documents/" + doc + "/text", TestHttp.SERVICE,
                "{\"text\": " + new tools.jackson.databind.json.JsonMapper().writeValueAsString(drafts.text) + "}");
        assertThat(saved.statusCode()).as(saved.body()).isLessThan(300);
        assertThat(jdbc.sql("SELECT count(*) FROM term_chunk").query(Long.class).single()).isEqualTo(4);

        JsonNode fees = Accounts.json(http.get("/internal/agent/terms?q=annual%20fee%20waiver&card=demo-bank-gold",
                TestHttp.SERVICE));
        assertThat(fees.get(0).get("section").asString()).isEqualTo("Fees and charges");
        assertThat(fees.get(0).get("text").asString()).contains("waived on spends");
        assertThat(fees.get(0).get("url").asString()).isEqualTo("https://www.demo-bank.example/cards/gold");

        JsonNode none = Accounts.json(http.get("/internal/agent/terms?q=lounge", TestHttp.SERVICE));
        assertThat(none).isEmpty();
        // A newer document from the same source replaces the passages.
        termChunks.replace(doc, "## Rewards\n\nEarn 2 Reward Points per ₹150.");
        assertThat(jdbc.sql("SELECT count(*) FROM term_chunk").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void aTurnIsStoredRelayedAndAnsweredWithHistory() {
        HttpResponse<String> first = http.post("/api/v1/me/chat", asha, "{\"message\": \"Which card for dinner?\"}");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        assertThat(first.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
        assertThat(first.body()).startsWith("event: conversation").contains("event: status", "event: answer");
        long conversation = jdbc.sql("SELECT id FROM chat_conversation").query(Long.class).single();
        assertThat(AI_REQUESTS.getFirst()).startsWith("Bearer test-service-token ")
                .contains("\"user_id\":" + ashaId, "\"message\":\"Which card for dinner?\"", "\"history\":[]");

        // The AI service stores its checked answer.
        HttpResponse<String> stored = http.post("/internal/chat/answers", TestHttp.SERVICE, """
                {"conversation_id": %d, "user_id": %d, "text": "Use Demo Bank Gold [1].",
                 "citations": [{"n": 1, "key": "demo-bank-gold/dining-10x"}], "outcome": "grounded"}"""
                .formatted(conversation, ashaId));
        assertThat(stored.statusCode()).as(stored.body()).isEqualTo(201);

        http.post("/api/v1/me/chat", asha, "{\"conversation_id\": %d, \"message\": \"And for fuel?\"}"
                .formatted(conversation));
        assertThat(AI_REQUESTS.get(1)).contains("\"role\":\"user\",\"text\":\"Which card for dinner?\"",
                "\"role\":\"assistant\",\"text\":\"Use Demo Bank Gold [1].\"");

        JsonNode thread = Accounts.json(http.get("/api/v1/me/chats/" + conversation, asha));
        assertThat(thread.get("title").asString()).isEqualTo("Which card for dinner?");
        assertThat(thread.get("messages")).hasSize(3);
        assertThat(thread.get("messages").get(1).get("citations").get(0).get("key").asString())
                .isEqualTo("demo-bank-gold/dining-10x");
        assertThat(Accounts.json(http.get("/api/v1/me/chats", asha))).hasSize(1);

        // Someone else's conversation is not found, for reading and for asking.
        String ravi = new Accounts(http, mail).token("ravi@example.com");
        assertThat(http.get("/api/v1/me/chats/" + conversation, ravi).statusCode()).isEqualTo(404);
        assertThat(http.post("/api/v1/me/chat", ravi, "{\"conversation_id\": %d, \"message\": \"hi\"}"
                .formatted(conversation)).statusCode()).isEqualTo(404);
        assertThat(http.delete("/api/v1/me/chats/" + conversation, asha).statusCode()).isEqualTo(204);
        assertThat(jdbc.sql("SELECT count(*) FROM chat_message").query(Long.class).single()).isZero();
    }

    @Test
    void quotaAndBudgetAreCheckedBeforeTheAiServiceIsAsked() {
        assertThat(http.post("/api/v1/me/chat", asha, "{\"message\": \"  \"}").statusCode()).isEqualTo(400);
        for (int i = 0; i < 3; i++) {
            assertThat(http.post("/api/v1/me/chat", asha, "{\"message\": \"q" + i + "\"}").statusCode())
                    .isEqualTo(200);
        }
        HttpResponse<String> fourth = http.post("/api/v1/me/chat", asha, "{\"message\": \"q4\"}");
        assertThat(fourth.statusCode()).isEqualTo(429);
        JsonNode status = Accounts.json(http.get("/api/v1/me/chat/status", asha));
        assertThat(status.get("remaining_today").asLong()).isZero();
        assertThat(status.get("mode").asString()).isEqualTo("chat");
        assertThat(AI_REQUESTS).hasSize(3);

        // $9 of a $10 cap spent this month: the Ask tab falls back to the form for everyone.
        http.post("/internal/llm-calls", TestHttp.SERVICE, """
                {"job_id": null, "purpose": "extract", "model": "claude-sonnet-5-5", "input_tokens": 1,
                 "output_tokens": 1, "cache_read_tokens": 0, "cost_usd_micros": 9000000, "latency_ms": 1,
                 "cache_hit": false, "stop_reason": "end_turn"}""");
        Redis.flush(redis);
        status = Accounts.json(http.get("/api/v1/me/chat/status", asha));
        assertThat(status.get("mode").asString()).isEqualTo("form");
        HttpResponse<String> paused = http.post("/api/v1/me/chat", asha, "{\"message\": \"q\"}");
        assertThat(paused.statusCode()).isEqualTo(503);
        assertThat(paused.body()).contains("paused", "\"mode\":\"form\"");
    }

    @Test
    void anUnreachableAiServiceGivesAStoredApology() {
        AI.removeContext("/agent/turn");
        try {
            HttpResponse<String> r = http.post("/api/v1/me/chat", asha, "{\"message\": \"Which card?\"}");
            assertThat(r.statusCode()).isEqualTo(200);
            assertThat(r.body()).contains("\"outcome\":\"error\"", "not available right now");
            assertThat(jdbc.sql("SELECT outcome FROM chat_message WHERE role = 'assistant'").query(String.class)
                    .single()).isEqualTo("error");
        } finally {
            AI.createContext("/agent/turn", ChatIT::turn);
        }
    }

    @Test
    void budgetLevelsFollowTheShareOfTheCap() {
        assertThat(ChatBudget.level(new java.math.BigDecimal("6.99"), java.math.BigDecimal.TEN))
                .isEqualTo(ChatBudget.Level.OPEN);
        assertThat(ChatBudget.level(new java.math.BigDecimal("7.00"), java.math.BigDecimal.TEN))
                .isEqualTo(ChatBudget.Level.BETA_ONLY);
        assertThat(ChatBudget.level(new java.math.BigDecimal("9.00"), java.math.BigDecimal.TEN))
                .isEqualTo(ChatBudget.Level.FORM_ONLY);
        assertThat(ChatBudget.level(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO))
                .isEqualTo(ChatBudget.Level.FORM_ONLY);
    }
}
