package com.pointproof.core.points;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Fixtures;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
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

/** F10: points lots per wallet card, valued by the engine, and expiry reminders 60, 30 and 7 days ahead. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class PointsIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired ExpiryReminders reminders;
    @Autowired PointsService points;
    @Autowired NotificationService notifications;
    TestHttp http;
    String asha;
    String ravi;
    long ashaWallet;
    LocalDate today;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        // schema/examples/demo-bank-gold.json: cash (statement credit) 0.20 and flights (partner portal) 0.50 a point.
        card("demo-points", "Demo Bank Points", "demo-bank-gold.json");
        ashaWallet = wallet(asha, "demo-points");
        today = points.today();
    }

    @Test
    void aLotIsStoredAndValuedByTheEngineBestFirst() {
        JsonNode lot = add(asha, ashaWallet, 12000, today.plusDays(45), 201);

        assertThat(lot.get("points").asLong()).isEqualTo(12000);
        assertThat(lot.get("days_left").asLong()).isEqualTo(45);
        assertThat(lot.get("card").get("name").asString()).isEqualTo("Demo Bank Points");
        assertThat(lot.get("values").get(0).get("type").asString()).isEqualTo("partner_portal");
        assertThat(lot.get("values").get(0).get("rupees").decimalValue()).isEqualByComparingTo("6000.00");
        assertThat(lot.get("values").get(1).get("type").asString()).isEqualTo("statement_credit");
        assertThat(lot.get("values").get(1).get("rupees").decimalValue()).isEqualByComparingTo("2400.00");
        assertThat(lot.get("unvalued").isNull()).isTrue();

        JsonNode list = Accounts.json(http.get("/api/v1/me/points", asha));
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("id").asLong()).isEqualTo(lot.get("id").asLong());
    }

    @Test
    void badLotsAreRefusedAndUnverifiedCardsAreNotValued() {
        add(asha, ashaWallet, 0, today.plusDays(10), 400);
        add(asha, ashaWallet, 100, today.minusDays(1), 400);
        add(asha, ashaWallet, 100, today.plusYears(11), 400);
        add(ravi, ashaWallet, 100, today.plusDays(10), 404);

        card("demo-percent", "Demo Percent Back", "demo-percent-back.json");
        HttpResponse<String> cashback = http.post("/api/v1/me/points", asha, body(wallet(asha, "demo-percent"), 100,
                today.plusDays(10)));
        assertThat(cashback.statusCode()).isEqualTo(400);
        assertThat(cashback.body()).contains("this card earns cashback, not points");
        JsonNode held = Accounts.json(http.get("/api/v1/me/wallet", asha));
        assertThat(held.get(0).get("earns_points").asBoolean()).isTrue();
        assertThat(held.get(1).get("earns_points").asBoolean()).isFalse(); // so the wallet offers no points form

        jdbc.sql("INSERT INTO card (slug, issuer, name, network) VALUES ('demo-new', 'Demo Bank', 'Demo New', 'visa')")
                .update();
        JsonNode unverified = add(asha, wallet(asha, "demo-new"), 500, today.plusDays(10), 201);
        assertThat(unverified.get("values")).isEmpty();
        assertThat(unverified.get("unvalued").asString()).contains("not verified");
    }

    @Test
    void remindersGoOutOncePerLotAndThreshold() {
        long soon = add(asha, ashaWallet, 12000, today.plusDays(45), 201).get("id").asLong();
        add(asha, ashaWallet, 800, today.plusDays(5), 201);
        add(asha, ashaWallet, 900, today.plusDays(90), 201); // too far: no reminder yet

        assertThat(reminders.sendDue(today)).isEqualTo(2); // 60-day for the first lot, 7-day for the second
        assertThat(reminders.sendDue(today)).isZero(); // the job running twice changes nothing

        JsonNode items = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items");
        assertThat(items).hasSize(2);
        JsonNode sixty = items.get(0).get("title").asString().contains("12,000") ? items.get(0) : items.get(1);
        assertThat(sixty.get("type").asString()).isEqualTo("EXPIRY");
        assertThat(sixty.get("title").asString()).isEqualTo("Demo Bank Points: 12,000 points expire in 45 days");
        assertThat(sixty.get("body").asString()).isEqualTo("12,000 points on Demo Bank Points expire on "
                + today.plusDays(45).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
                + ". Redeemed now they are worth ₹6,000.00 on the partner portal, or ₹2,400.00 as statement credit.");
        assertThat(sixty.get("link").asString()).isEqualTo("/wallet");

        // 20 days later the first lot has 25 days left: its 30-day reminder. The 5-day lot has expired.
        assertThat(reminders.sendDue(today.plusDays(20))).isEqualTo(1);
        assertThat(reminders.sendDue(today.plusDays(20))).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM notification WHERE dedupe_key = :k")
                .param("k", "expiry:" + soon + ":30").query(Integer.class).single()).isEqualTo(1);
        assertThat(Accounts.json(http.get("/api/v1/me/notifications", ravi)).get("items")).isEmpty();
    }

    @Test
    void lotsArePrivateAndCanBeRemoved() {
        long id = add(asha, ashaWallet, 1000, today.plusDays(100), 201).get("id").asLong();

        assertThat(Accounts.json(http.get("/api/v1/me/points", ravi))).isEmpty();
        assertThat(http.delete("/api/v1/me/points/" + id, ravi).statusCode()).isEqualTo(404);
        assertThat(http.get("/api/v1/me/points", null).statusCode()).isEqualTo(401);
        assertThat(http.delete("/api/v1/me/points/" + id, asha).statusCode()).isEqualTo(204);
        assertThat(Accounts.json(http.get("/api/v1/me/points", asha))).isEmpty();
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

    static String body(long walletCardId, long pointCount, LocalDate expiresOn) {
        return "{\"wallet_card_id\": %d, \"points\": %d, \"expires_on\": \"%s\"}".formatted(walletCardId, pointCount,
                expiresOn);
    }

    JsonNode add(String token, long walletCardId, long pointCount, LocalDate expiresOn, int status) {
        HttpResponse<String> r = http.post("/api/v1/me/points", token, body(walletCardId, pointCount, expiresOn));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
        return status == 201 ? Accounts.json(r) : null;
    }
}
