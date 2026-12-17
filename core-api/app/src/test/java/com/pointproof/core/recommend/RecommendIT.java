package com.pointproof.core.recommend;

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

/**
 * F5: best card for a purchase. Asha holds Demo Bank Gold (published through the real review flow: 4 points per
 * ₹150, dining 10x up to 2,500 bonus points a statement cycle, 0.20 a point as statement credit) and Demo Cashback
 * (schema/examples/demo-cashback.json: 1 point per ₹100, online shopping 5x, ₹1 a point as cashback).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class RecommendIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    TestHttp http;
    String asha;
    String ravi;
    long gold;
    long cashback;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Drafts drafts = new Drafts(jdbc, http);
        drafts.publish(drafts.create(Drafts.extraction()));
        publishCashbackCard();
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        gold = add(asha, "demo-bank-gold");
        cashback = add(asha, "demo-cashback");
    }

    /** A second card with published rules, written straight to the tables (its review flow is covered elsewhere). */
    void publishCashbackCard() {
        long card = jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network) VALUES ('demo-cashback', 'Demo Bank', 'Demo Cashback',
                'visa') RETURNING id""").query(Long.class).single();
        jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, published_at, published_by)
                VALUES (:card, 1, 'published', CAST(:rules AS jsonb), 2, now(), 'vinayak')""")
                .param("card", card).param("rules", Fixtures.example("demo-cashback.json")).update();
    }

    long add(String token, String slug) {
        HttpResponse<String> r = http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"" + slug + "\"}");
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return Accounts.json(r).get("id").asLong();
    }

    JsonNode ask(String body) {
        HttpResponse<String> r = http.post("/api/v1/me/recommend", asha, body);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        return Accounts.json(r);
    }

    void paid(long walletCardId, String category) {
        HttpResponse<String> r = http.post("/api/v1/me/spends", asha, """
                {"wallet_card_id": %d, "amount": 1500, "category": "%s", "channel": "offline"}"""
                .formatted(walletCardId, category));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }

    @Test
    void diningAtAKnownMerchantPicksGoldWithFiguresReasonAndProof() {
        JsonNode answer = ask("""
                {"merchant": "STARBUCKS COFFEE MUMBAI", "amount": 1500, "channel": "offline"}""");

        assertThat(answer.get("merchant_name").asString()).isEqualTo("Starbucks");
        assertThat(answer.get("category").asString()).isEqualTo("dining");
        assertThat(answer.get("category_source").asString()).isEqualTo("dictionary");
        JsonNode best = answer.get("cards").get(0);
        assertThat(best.get("card").get("slug").asString()).isEqualTo("demo-bank-gold");
        assertThat(best.get("earned").asLong()).isEqualTo(400);
        assertThat(best.get("value").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(best.get("redemption_type").asString()).isEqualTo("statement_credit");
        assertThat(best.get("applied_rule_keys").toString()).contains("base", "dining-10x");
        assertThat(best.get("sources").toString()).contains("dining-10x", "statement-credit");
        JsonNode next = answer.get("cards").get(1);
        assertThat(next.get("card").get("slug").asString()).isEqualTo("demo-cashback");
        assertThat(next.get("value").decimalValue()).isEqualByComparingTo("15.00");
        assertThat(next.get("less_than_best").decimalValue()).isEqualByComparingTo("65.00");
        assertThat(answer.get("reason").asString())
                .isEqualTo("Demo Bank Gold earns ₹80.00 here, ₹65.00 more than your Demo Cashback.");
        assertThat(best.get("assumptions").toString()).contains("statement date is not set");
    }

    @Test
    void recordedSpendsFillTheDiningCapAndTheWinnerChanges() {
        for (int i = 0; i < 7; i++) {
            paid(gold, "dining"); // 7 x 360 bonus points passes the 2,500 cap
        }
        JsonNode answer = ask("""
                {"category": "dining", "amount": 1500, "channel": "offline"}""");

        assertThat(answer.get("category_source").asString()).isEqualTo("you");
        JsonNode best = answer.get("cards").get(0);
        assertThat(best.get("card").get("slug").asString()).isEqualTo("demo-cashback");
        JsonNode goldNow = answer.get("cards").get(1);
        assertThat(goldNow.get("earned").asLong()).isEqualTo(40);
        assertThat(goldNow.get("caps_hit").get(0).asString()).isEqualTo("dining-cap");
        assertThat(goldNow.get("assumptions").toString()).contains("7 spends you recorded");
        assertThat(answer.get("reason").asString()).isEqualTo("Demo Cashback earns ₹15.00 here, ₹7.00 more than "
                + "your Demo Bank Gold. Your Demo Bank Gold has reached a reward limit on this purchase.");

        // Deleting a spend gives headroom back: replay, not a stored total.
        long spend = Accounts.json(http.get("/api/v1/me/spends", asha)).get(0).get("id").asLong();
        assertThat(http.delete("/api/v1/me/spends/" + spend, asha).statusCode()).isEqualTo(204);
        JsonNode after = ask("{\"category\": \"dining\", \"amount\": 1500, \"channel\": \"offline\"}");
        assertThat(after.get("cards").get(0).get("card").get("slug").asString()).isEqualTo("demo-bank-gold");
        assertThat(after.get("cards").get(0).get("earned").asLong()).isEqualTo(380); // 40 base + 340 left in the cap
    }

    @Test
    void unknownMerchantAsksForACategoryAndCalculatesNothing() {
        JsonNode answer = ask("{\"merchant\": \"Sharma Sweets Karol Bagh\", \"amount\": 800, \"channel\": \"upi\"}");

        assertThat(answer.get("needs_category").asBoolean()).isTrue();
        assertThat(answer.get("cards")).isEmpty();
        assertThat(answer.get("merchant_norm").asString()).isEqualTo("sharma-sweets-karol-bagh");

        // An admin's answer is used from then on.
        assertThat(http.put("/admin/merchants/sharma-sweets-karol-bagh", TestHttp.ADMIN,
                "{\"category\": \"dining\"}").statusCode()).isEqualTo(200);
        JsonNode again = ask("{\"merchant\": \"Sharma Sweets Karol Bagh\", \"amount\": 800, \"channel\": \"upi\"}");
        assertThat(again.get("category").asString()).isEqualTo("dining");
        assertThat(again.get("category_source").asString()).isEqualTo("admin");
        assertThat(again.get("cards")).hasSize(2);
    }

    @Test
    void excludedCategoryEarnsNothingOnEitherCardAndCardsWithoutRulesShowNoFigure() {
        jdbc.sql("INSERT INTO card (slug, issuer, name, network) VALUES ('demo-new', 'Demo Bank', 'Demo New', 'visa')")
                .update();
        add(asha, "demo-new");
        JsonNode answer = ask("{\"merchant\": \"Indian Oil petrol pump\", \"amount\": 2000, \"channel\": \"offline\"}");

        assertThat(answer.get("category").asString()).isEqualTo("fuel");
        assertThat(answer.get("cards").get(0).get("earned").asLong()).isZero();
        assertThat(answer.get("cards").get(1).get("earned").asLong()).isZero();
        assertThat(answer.get("unverified")).hasSize(1);
        assertThat(answer.get("unverified").get(0).get("card").get("slug").asString()).isEqualTo("demo-new");
        assertThat(answer.get("unverified").get(0).has("value")).isFalse();
    }

    @Test
    void spendsAreCheckedAndPrivate() {
        HttpResponse<String> notMine = http.post("/api/v1/me/spends", ravi, """
                {"wallet_card_id": %d, "amount": 100, "category": "dining", "channel": "offline"}""".formatted(gold));
        assertThat(notMine.statusCode()).isEqualTo(404);
        HttpResponse<String> bad = http.post("/api/v1/me/spends", asha, """
                {"wallet_card_id": %d, "amount": -5, "category": "snacks", "channel": "fax",
                 "spent_on": "2099-01-01"}""".formatted(gold));
        assertThat(bad.statusCode()).isEqualTo(400);
        assertThat(bad.body()).contains("amount", "category", "channel", "spent_on");

        paid(gold, "dining");
        assertThat(Accounts.json(http.get("/api/v1/me/spends", ravi))).isEmpty();
        long id = Accounts.json(http.get("/api/v1/me/spends", asha)).get(0).get("id").asLong();
        assertThat(http.delete("/api/v1/me/spends/" + id, ravi).statusCode()).isEqualTo(404);
        assertThat(http.post("/api/v1/me/recommend", null, "{}").statusCode()).isEqualTo(401);
        HttpResponse<String> empty = http.post("/api/v1/me/recommend", asha, "{\"amount\": 10, \"channel\": \"online\"}");
        assertThat(empty.statusCode()).isEqualTo(400);
        assertThat(empty.body()).contains("merchant or category");
    }
}
