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

/** F12: spending profile, new card advisor and keep / downgrade / cancel verdict. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class AdvisorIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired PointsService points;
    @Autowired VerdictService verdicts;
    TestHttp http;
    String asha;
    String ravi;
    LocalDate today;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        card("demo-bank-gold", "Demo Bank Gold", "demo-bank-gold.json");
        card("demo-cashback", "Demo Cashback", "demo-cashback.json");
        card("demo-percent-back", "Demo Percent Back", "demo-percent-back.json");
        today = points.today();
    }

    @Test
    void withoutSpendsOrAQuestionnaireThereIsNothingToCompare() {
        JsonNode advice = Accounts.json(http.get("/api/v1/me/advisor", asha));
        assertThat(advice.get("profile").get("source").asString()).isEqualTo("none");
        assertThat(advice.get("cards")).isEmpty();
        assertThat(advice.get("message").asString())
                .isEqualTo("Record a few spends or fill in the questionnaire to compare cards.");
    }

    @Test
    void theProfileComesFromRecordedSpendsScaledToAYearUntilTheQuestionnaireIsFilledIn() {
        long gold = wallet(asha, "demo-bank-gold");
        paid(gold, 6000, "dining");
        paid(gold, 1500, "groceries");

        JsonNode profile = Accounts.json(http.get("/api/v1/me/profile", asha));
        assertThat(profile.get("source").asString()).isEqualTo("spends");
        assertThat(profile.get("months_covered").asInt()).isEqualTo(1);
        assertThat(profile.get("lines").get(0).get("category").asString()).isEqualTo("dining");
        assertThat(profile.get("lines").get(0).get("yearly").decimalValue()).isEqualByComparingTo("72000");
        assertThat(profile.get("yearly_total").decimalValue()).isEqualByComparingTo("90000");

        HttpResponse<String> bad = http.put("/api/v1/me/profile", asha, "{\"dining\": -5}");
        assertThat(bad.statusCode()).isEqualTo(400);
        assertThat(bad.body()).contains("this spending is not valid").contains("dining");

        JsonNode saved = Accounts.json(http.put("/api/v1/me/profile", asha, "{\"groceries\": 9000}"));
        assertThat(saved.get("source").asString()).isEqualTo("questionnaire");
        assertThat(saved.get("yearly_total").decimalValue()).isEqualByComparingTo("108000");
        assertThat(Accounts.json(http.get("/api/v1/me/profile", asha)).get("source").asString())
                .isEqualTo("questionnaire");

        JsonNode cleared = Accounts.json(http.delete("/api/v1/me/profile", asha));
        assertThat(cleared.get("source").asString()).isEqualTo("spends");
    }

    @Test
    void everyVerifiedCardIsRankedByNetYearlyValueAgainstTheBestCardHeld() {
        wallet(asha, "demo-bank-gold");
        questionnaire(asha, "{\"other\": 20000}");

        JsonNode advice = Accounts.json(http.get("/api/v1/me/advisor", asha));
        JsonNode cards = advice.get("cards");
        // ₹20,000 a month of "other" = ₹2,40,000 a year.
        // Demo Cashback: 200 points a month = ₹2,400, fee waived (₹2,00,000). Demo Percent Back: 1% = ₹2,400, fee
        // waived; a tie, so by name. Demo Bank Gold: 133 full ₹150 blocks x 4 = 532 points a month, 6,384 a year at
        // 0.20 = ₹1,276.80, minus the ₹2,500 fee (₹3,00,000 not reached) = -₹1,223.20.
        assertThat(cards.findValuesAsString("name")).containsExactly("Demo Cashback", "Demo Percent Back", "Demo Bank Gold");
        assertThat(cards.get(0).get("card").get("name").asString()).isEqualTo("Demo Cashback");
        assertThat(cards.get(0).get("net").decimalValue()).isEqualByComparingTo("2400");
        assertThat(cards.get(0).get("fee_waived").asBoolean()).isTrue();
        assertThat(cards.get(0).get("gain_over_best_held").decimalValue()).isEqualByComparingTo("3623.20");
        assertThat(cards.get(1).get("card").get("name").asString()).isEqualTo("Demo Percent Back");
        JsonNode gold = cards.get(2);
        assertThat(gold.get("card").get("name").asString()).isEqualTo("Demo Bank Gold");
        assertThat(gold.get("rank").asInt()).isEqualTo(3);
        assertThat(gold.get("held").asBoolean()).isTrue();
        assertThat(gold.get("rewards").decimalValue()).isEqualByComparingTo("1276.80");
        assertThat(gold.get("net").decimalValue()).isEqualByComparingTo("-1223.20");
        assertThat(gold.get("gain_over_best_held").decimalValue()).isEqualByComparingTo("0");
        assertThat(advice.get("best_held").asString()).isEqualTo("Demo Bank Gold");
        assertThat(advice.get("summary").asString()).isEqualTo(
                "Demo Cashback is worth ₹2,400.00 a year after fees, ₹3,623.20 more than Demo Bank Gold, your best card now.");
        assertThat(advice.get("notes")).hasSize(3);
    }

    @Test
    void theVerdictComparesKeepingDowngradingAndCancelling() {
        long gold = wallet(asha, "demo-bank-gold");
        wallet(asha, "demo-cashback");
        questionnaire(asha, "{\"dining\": 20000, \"other\": 5000}");

        JsonNode v = Accounts.json(http.get("/api/v1/me/wallet/" + gold + "/verdict", asha));
        // Dining (₹2,40,000 a year) earns most on Gold: 532 base + 2,128 bonus points a month (under the 2,500 cap)
        // = 31,920 points = ₹6,384. "Other" earns more on Demo Cashback, so it is not part of Gold's share.
        assertThat(v.get("share").get("dining").decimalValue()).isEqualByComparingTo("240000");
        assertThat(v.get("share").has("other")).isFalse();
        // Keep: ₹6,384 minus the ₹2,500 fee (₹3,00,000 not reached).
        assertThat(v.get("keep").get("rewards").decimalValue()).isEqualByComparingTo("6384");
        assertThat(v.get("keep").get("net").decimalValue()).isEqualByComparingTo("3884");
        // Downgrade: Demo Percent Back pays 1% + 9% on dining, the bonus capped at ₹1,000 a month = ₹1,200 a month,
        // fee waived at ₹2,00,000. Better than Demo Cashback's ₹2,400.
        assertThat(v.get("downgrade").get("card").get("name").asString()).isEqualTo("Demo Percent Back");
        assertThat(v.get("downgrade").get("net").decimalValue()).isEqualByComparingTo("14400");
        // Cancel: dining moves to Demo Cashback, 200 points a month = ₹2,400, no new fee.
        assertThat(v.get("cancel").get("net").decimalValue()).isEqualByComparingTo("2400");
        assertThat(v.get("cancel").get("detail").asString()).isEqualTo("This spending moves to Demo Cashback.");
        assertThat(v.get("verdict").asString()).isEqualTo("downgrade");
        assertThat(v.get("reason").asString()).isEqualTo("Downgrade to Demo Percent Back: worth ₹14,400.00 a year "
                + "on the same spending, ₹10,516.00 more than keeping it.");
        assertThat(v.get("disclaimer").asString()).contains("not financial advice");
    }

    @Test
    void renewalVerdictsGoOutOnceAYearFromFortyFiveDaysBeforeTheAnniversary() {
        long gold = wallet(asha, "demo-bank-gold");
        questionnaire(asha, "{\"dining\": 20000}");
        LocalDate next = today.withDayOfMonth(1).plusMonths(1); // inside the 45-day window
        HttpResponse<String> r = http.put("/api/v1/me/wallet/" + gold, asha,
                "{\"anniversary_month\": %d, \"anniversary_year\": %d}".formatted(next.getMonthValue(),
                        next.getYear() - 1));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);

        assertThat(verdicts.sendDue(today)).isEqualTo(1);
        assertThat(verdicts.sendDue(today)).isZero();
        JsonNode item = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items").get(0);
        assertThat(item.get("type").asString()).isEqualTo("RENEWAL_VERDICT");
        assertThat(item.get("title").asString()).isEqualTo("Demo Bank Gold: keep, downgrade or cancel?");
        assertThat(item.get("link").asString()).isEqualTo("/wallet/" + gold + "/verdict");
    }

    @Test
    void verdictsArePrivateAndNeedSignIn() {
        long gold = wallet(asha, "demo-bank-gold");
        assertThat(http.get("/api/v1/me/wallet/" + gold + "/verdict", ravi).statusCode()).isEqualTo(404);
        assertThat(http.get("/api/v1/me/advisor", null).statusCode()).isEqualTo(401);
        assertThat(http.get("/api/v1/me/profile", null).statusCode()).isEqualTo(401);
        JsonNode empty = Accounts.json(http.get("/api/v1/me/wallet/" + gold + "/verdict", asha));
        assertThat(empty.get("verdict").isNull()).isTrue();
        assertThat(empty.get("message").asString()).contains("questionnaire");
    }

    static JsonNode byName(JsonNode cards, String name) {
        for (JsonNode c : cards) {
            if (c.get("card").get("name").asString().equals(name)) {
                return c;
            }
        }
        throw new AssertionError("no card " + name + " in " + cards);
    }

    void questionnaire(String token, String body) {
        HttpResponse<String> r = http.put("/api/v1/me/profile", token, body);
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
