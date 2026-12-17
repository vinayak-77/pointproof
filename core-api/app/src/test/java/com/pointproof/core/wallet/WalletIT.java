package com.pointproof.core.wallet;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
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

/** F3-S3: the wallet. Two users, so every test also checks that one never sees the other's cards. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class WalletIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    TestHttp http;
    String asha;
    String ravi;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Drafts drafts = new Drafts(jdbc, http);
        drafts.publish(drafts.create(Drafts.extraction()));
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
    }

    HttpResponse<String> add(String token, String slug) {
        return http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"" + slug + "\"}");
    }

    @Test
    void aUserAddsACardOnceAndSeesItsRedemptionOptions() {
        HttpResponse<String> added = add(asha, "demo-bank-gold");
        assertThat(added.statusCode()).isEqualTo(201);
        JsonNode card = Accounts.json(added);
        assertThat(card.get("card").get("name").asString()).isEqualTo("Demo Bank Gold");
        assertThat(card.get("card").get("published_version").asInt()).isEqualTo(1);
        assertThat(card.get("redemption_options").get(0).asString()).isEqualTo("statement_credit");

        assertThat(add(asha, "demo-bank-gold").statusCode()).isEqualTo(409);
        assertThat(add(asha, "no-such-card").statusCode()).isEqualTo(404);
    }

    @Test
    void walletNeverReturnsAnotherUsersCards() {
        long id = Accounts.json(add(asha, "demo-bank-gold")).get("id").asLong();

        assertThat(Accounts.json(http.get("/api/v1/me/wallet", asha))).hasSize(1);
        assertThat(Accounts.json(http.get("/api/v1/me/wallet", ravi))).isEmpty();
        // Ravi cannot change or remove Asha's card, and is told it does not exist.
        assertThat(http.put("/api/v1/me/wallet/" + id, ravi, "{\"statement_day\": 5}").statusCode()).isEqualTo(404);
        assertThat(http.delete("/api/v1/me/wallet/" + id, ravi).statusCode()).isEqualTo(404);
        assertThat(Accounts.json(http.get("/api/v1/me/wallet", asha)).get(0).get("statement_day").isNull()).isTrue();
        // No token, no wallet.
        assertThat(http.get("/api/v1/me/wallet", null).statusCode()).isEqualTo(401);
    }

    @Test
    void settingsAreSavedAndCheckedAndCardNumbersRefused() {
        long id = Accounts.json(add(asha, "demo-bank-gold")).get("id").asLong();
        HttpResponse<String> saved = http.put("/api/v1/me/wallet/" + id, asha, """
                {"nickname": "Daily card", "statement_day": 12, "anniversary_month": 3, "anniversary_year": 2024,
                 "preferred_redemption": "statement_credit"}""");
        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(Accounts.json(saved).get("statement_day").asInt()).isEqualTo(12);

        HttpResponse<String> bad = http.put("/api/v1/me/wallet/" + id, asha, """
                {"statement_day": 32, "anniversary_month": 13, "anniversary_year": 2024,
                 "preferred_redemption": "air_miles"}""");
        assertThat(bad.statusCode()).isEqualTo(400);
        assertThat(bad.body()).contains("statement_day", "anniversary_month", "preferred_redemption");

        for (String number : new String[] {"4111 1111 1111 1111", "4111-1111-1111-1111", "card 378282246310005"}) {
            HttpResponse<String> r = http.put("/api/v1/me/wallet/" + id, asha,
                    "{\"nickname\": \"" + number + "\"}");
            assertThat(r.statusCode()).isEqualTo(400);
            assertThat(r.body()).contains("card number");
        }
        // Short numbers are fine ("card ending 1234").
        assertThat(http.put("/api/v1/me/wallet/" + id, asha, "{\"nickname\": \"ending 1234\"}").statusCode())
                .isEqualTo(200);
        assertThat(jdbc.sql("SELECT count(*) FROM wallet_card WHERE nickname ~ '[0-9]{12,}'").query(Integer.class)
                .single()).isZero();
    }

    @Test
    void aCardCanBeRemoved() {
        long id = Accounts.json(add(asha, "demo-bank-gold")).get("id").asLong();
        assertThat(http.delete("/api/v1/me/wallet/" + id, asha).statusCode()).isEqualTo(204);
        assertThat(Accounts.json(http.get("/api/v1/me/wallet", asha))).isEmpty();
        assertThat(http.delete("/api/v1/me/wallet/" + id, asha).statusCode()).isEqualTo(404);
    }
}
