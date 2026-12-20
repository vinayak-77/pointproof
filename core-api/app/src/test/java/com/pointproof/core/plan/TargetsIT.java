package com.pointproof.core.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.points.PointsService;
import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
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

/** F11: milestone and fee waiver progress from recorded spends, "worth it?" and nudges. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class TargetsIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired PointsService points;
    @Autowired TargetNudges nudges;
    TestHttp http;
    String asha;
    String ravi;
    long gold;
    LocalDate today;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        // demo-bank-gold: 4 points per ₹150, dining 5x (bonus capped at 2,500 a cycle), cash 0.20 a point;
        // milestones ₹1,50,000 a quarter (₹1,500 voucher), ₹5,00,000 a card year, ₹50,000 in 90 days (benefit);
        // fee ₹2,500 waived at ₹3,00,000 a card year; EMI does not count towards milestones; fuel counts for nothing.
        card("demo-bank-gold", "Demo Bank Gold", "demo-bank-gold.json");
        // demo-cashback: 1 point per ₹100 on the cycle total, 1.00 a point, no milestones.
        card("demo-cashback", "Demo Cashback", "demo-cashback.json");
        gold = wallet(asha, "demo-bank-gold");
        today = points.today();
    }

    @Test
    void withoutAnAnniversaryOnlyCalendarTargetsHaveProgress() {
        JsonNode card = Accounts.json(http.get("/api/v1/me/targets", asha)).get(0);
        assertThat(card.get("card").get("name").asString()).isEqualTo("Demo Bank Gold");

        JsonNode quarter = target(card, "quarter-1-5l");
        assertThat(quarter.get("blocked").isNull()).isTrue();
        assertThat(quarter.get("spent").decimalValue()).isEqualByComparingTo("0");
        assertThat(quarter.get("label").asString()).isEqualTo("₹1,50,000 this quarter");
        assertThat(quarter.get("reward").asString()).isEqualTo("Demo Travel voucher worth ₹1,500");
        assertThat(quarter.get("reward_value").decimalValue()).isEqualByComparingTo("1500");
        assertThat(quarter.get("worth").get("text").asString()).isEqualTo(TargetService.RECORD_SPENDS);

        for (String key : new String[] {"annual-5l", "welcome", "fee-waiver"}) {
            assertThat(target(card, key).get("blocked").asString()).isEqualTo(TargetService.SET_ANNIVERSARY);
            assertThat(target(card, key).get("spent").isNull()).isTrue();
        }
        // 10,000 bonus points at the card's cash-like 0.20 a point.
        assertThat(target(card, "annual-5l").get("reward_value").decimalValue()).isEqualByComparingTo("2000");
        assertThat(target(card, "welcome").get("reward_value").isNull()).isTrue();
    }

    @Test
    void progressCountsOnlyEligibleSpendAndWorthComparesTheOtherCard() {
        anniversary(gold);
        paid(gold, 100000, "dining");
        paid(gold, 20000, "emi"); // earns, but not towards milestones or the waiver
        paid(gold, 5000, "fuel"); // excluded from everything

        JsonNode card = Accounts.json(http.get("/api/v1/me/targets", asha)).get(0);
        assertThat(card.get("targets").findValuesAsString("key"))
                .containsExactly("annual-5l", "quarter-1-5l", "fee-waiver"); // the 90-day welcome window is over
        JsonNode quarter = target(card, "quarter-1-5l");
        assertThat(quarter.get("spent").decimalValue()).isEqualByComparingTo("100000");
        assertThat(quarter.get("remaining").decimalValue()).isEqualByComparingTo("50000");
        assertThat(quarter.get("percent").asInt()).isEqualTo(66);
        LocalDate quarterStart = LocalDate.of(today.getYear(), ((today.getMonthValue() - 1) / 3) * 3 + 1, 1);
        assertThat(quarter.get("deadline").asString()).isEqualTo(quarterStart.plusMonths(3).minusDays(1).toString());

        // Only one card: ₹50,000 of dining earns 1,332 base points (4 per full ₹150) (the dining bonus cap is used up) = ₹266.40,
        // plus the ₹1,500 voucher.
        assertThat(quarter.get("worth").get("here").decimalValue()).isEqualByComparingTo("1766.40");
        assertThat(quarter.get("worth").get("text").asString())
                .isEqualTo("₹50,000 of your usual spending on this card earns ₹1,766.40.");

        JsonNode waiver = target(card, "fee-waiver");
        assertThat(waiver.get("spent").decimalValue()).isEqualByComparingTo("100000");
        assertThat(waiver.get("remaining").decimalValue()).isEqualByComparingTo("200000");
        assertThat(waiver.get("deadline").asString())
                .isEqualTo(today.withDayOfMonth(1).plusYears(1).minusDays(1).toString());

        wallet(asha, "demo-cashback");
        card = Accounts.json(http.get("/api/v1/me/targets", asha)).get(0);
        // Demo Cashback: ₹50,000 = 500 points = ₹500.00.
        JsonNode worth = target(card, "quarter-1-5l").get("worth");
        assertThat(worth.get("other").decimalValue()).isEqualByComparingTo("500.00");
        assertThat(worth.get("difference").decimalValue()).isEqualByComparingTo("1266.40");
        assertThat(worth.get("text").asString())
                .isEqualTo("Moving ₹50,000 of your usual spending here earns ₹1,266.40 more than Demo Cashback.");
        // ₹2,00,000: 5,332 points = ₹1,066.40, the quarter voucher ₹1,500 and the ₹2,500 fee waived,
        // against 2,000 points = ₹2,000 on Demo Cashback.
        JsonNode feeWorth = target(card, "fee-waiver").get("worth");
        assertThat(feeWorth.get("fee_saved").decimalValue()).isEqualByComparingTo("2500");
        assertThat(feeWorth.get("difference").decimalValue()).isEqualByComparingTo("3066.40");
        assertThat(feeWorth.get("text").asString()).isEqualTo("Moving ₹2,00,000 of your usual spending here earns "
                + "₹3,066.40 more than Demo Cashback, counting the ₹2,500 fee waived.");
    }

    @Test
    void nudgesGoOutOncePerTargetAndPeriod() {
        anniversary(gold);
        paid(gold, 130000, "dining"); // 86% of the quarter milestone
        JsonNode quarter = target(Accounts.json(http.get("/api/v1/me/targets", asha)).get(0), "quarter-1-5l");
        long daysLeft = quarter.get("days_left").asLong();
        int expected = daysLeft >= 14 ? 1 : 0; // one card, so no comparison and no 30-day nudge

        assertThat(nudges.sendDue(today)).isEqualTo(expected);
        assertThat(nudges.sendDue(today)).isZero();
        JsonNode items = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items");
        assertThat(items).hasSize(expected);
        if (expected == 1) {
            assertThat(items.get(0).get("type").asString()).isEqualTo("MILESTONE");
            assertThat(items.get(0).get("title").asString()).isEqualTo("Demo Bank Gold: ₹20,000 more to reach a milestone");
            assertThat(items.get(0).get("body").asString()).startsWith(
                    "You have spent ₹1,30,000 of ₹1,50,000 on Demo Bank Gold (₹1,50,000 this quarter). ₹20,000 more by ");
        }
        assertThat(Accounts.json(http.get("/api/v1/me/notifications", ravi)).get("items")).isEmpty();
    }

    @Test
    void targetsArePrivateAndNeedSignIn() {
        paid(gold, 1000, "dining");
        assertThat(Accounts.json(http.get("/api/v1/me/targets", ravi))).isEmpty();
        assertThat(http.get("/api/v1/me/targets", null).statusCode()).isEqualTo(401);
        jdbc.sql("INSERT INTO card (slug, issuer, name, network) VALUES ('demo-new', 'Demo Bank', 'Demo New', 'visa')")
                .update();
        wallet(asha, "demo-new");
        JsonNode list = Accounts.json(http.get("/api/v1/me/targets", asha));
        assertThat(list.get(1).get("message").asString()).contains("not verified");
    }

    static JsonNode target(JsonNode card, String key) {
        for (JsonNode t : card.get("targets")) {
            if (t.get("key").asString().equals(key)) {
                return t;
            }
        }
        throw new AssertionError("no target " + key + " in " + card);
    }

    void anniversary(long walletCardId) {
        HttpResponse<String> r = http.put("/api/v1/me/wallet/" + walletCardId, asha,
                "{\"anniversary_month\": %d, \"anniversary_year\": %d}".formatted(today.getMonthValue(),
                        today.getYear() - 1));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    }

    void paid(long walletCardId, long amount, String category) {
        HttpResponse<String> r = http.post("/api/v1/me/spends", asha, """
                {"wallet_card_id": %d, "amount": %d, "category": "%s", "channel": "offline"}"""
                .formatted(walletCardId, amount, category));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }

    void card(String slug, String name, String rulesFile) {
        long card = jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network) VALUES (:s, 'Demo Bank', :n, 'visa') RETURNING id""")
                .param("s", slug).param("n", name).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, published_at, published_by)
                VALUES (:card, 1, 'published', CAST(:rules AS jsonb), 2, now(), 'vinayak')""")
                .param("card", card).param("rules", Fixtures.example(rulesFile)).update();
    }

    long wallet(String token, String slug) {
        return Accounts.json(http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"" + slug + "\"}")).get("id")
                .asLong();
    }
}
