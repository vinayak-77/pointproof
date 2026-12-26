package com.pointproof.core.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pointproof.core.notification.NotificationService.Type;
import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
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

/** F8: the notification store and inbox, with two users, and the first sender (milestones from recorded spends). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class NotificationIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired NotificationService notifications;
    TestHttp http;
    String asha;
    String ravi;
    long ashaId;
    long raviId;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        ashaId = id("asha@example.com");
        raviId = id("ravi@example.com");
    }

    long id(String email) {
        return jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(Long.class).single();
    }

    @Test
    void aSecondNotifyWithTheSameDedupeKeyIsIgnored() {
        assertThat(notifications.notify(ashaId, Type.EXPIRY, "Points expire soon", "1,200 points expire on 31 Jan.",
                "/wallet", "expiry:1:2027-01")).isTrue();
        assertThat(notifications.notify(ashaId, Type.EXPIRY, "Points expire soon", "again", "/wallet",
                "expiry:1:2027-01")).isFalse();
        // The same key for another user is a different notification.
        assertThat(notifications.notify(raviId, Type.EXPIRY, "Points expire soon", "x", null, "expiry:1:2027-01"))
                .isTrue();
        assertThat(Accounts.json(http.get("/api/v1/me/notifications/unread-count", asha)).get("unread").asLong())
                .isEqualTo(1);
    }

    @Test
    void linksMustStayInsideTheApp() {
        for (String bad : new String[] {"https://evil.example", "//evil.example", "/\\evil.example", "wallet"}) {
            assertThatThrownBy(() -> notifications.notify(ashaId, Type.EXPIRY, "t", "b", bad, "k" + bad))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void inboxIsNewestFirstTwentyAPageAndPrivate() {
        for (int i = 1; i <= 25; i++) {
            notifications.notify(ashaId, Type.DEVALUATION, "Change " + i, "body", null, "k" + i);
        }
        JsonNode first = Accounts.json(http.get("/api/v1/me/notifications", asha));
        assertThat(first.get("items")).hasSize(20);
        assertThat(first.get("items").get(0).get("title").asString()).isEqualTo("Change 25");
        assertThat(first.get("has_more").asBoolean()).isTrue();
        assertThat(first.get("unread").asLong()).isEqualTo(25);
        JsonNode second = Accounts.json(http.get("/api/v1/me/notifications?page=1", asha));
        assertThat(second.get("items")).hasSize(5);
        assertThat(second.get("has_more").asBoolean()).isFalse();

        long id = first.get("items").get(0).get("id").asLong();
        assertThat(Accounts.json(http.get("/api/v1/me/notifications", ravi)).get("items")).isEmpty();
        assertThat(http.get("/api/v1/me/notifications/" + id, ravi).statusCode()).isEqualTo(404);
        assertThat(http.post("/api/v1/me/notifications/" + id + "/read", ravi, "{}").statusCode()).isEqualTo(404);
        assertThat(http.get("/api/v1/me/notifications", null).statusCode()).isEqualTo(401);
    }

    @Test
    void oneOrAllCanBeMarkedRead() {
        notifications.notify(ashaId, Type.EXPIRY, "One", "b", null, "a");
        notifications.notify(ashaId, Type.EXPIRY, "Two", "b", null, "b");
        long id = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items").get(0).get("id").asLong();

        // Reading the detail changes nothing; only the POST marks it read.
        assertThat(Accounts.json(http.get("/api/v1/me/notifications/" + id, asha)).get("read_at").isNull()).isTrue();
        HttpResponse<String> read = http.post("/api/v1/me/notifications/" + id + "/read", asha, "{}");
        assertThat(Accounts.json(read).get("read_at").isNull()).isFalse();
        assertThat(Accounts.json(http.get("/api/v1/me/notifications/unread-count", asha)).get("unread").asLong())
                .isEqualTo(1);

        assertThat(Accounts.json(http.post("/api/v1/me/notifications/read-all", asha, "{}")).get("marked").asInt())
                .isEqualTo(1);
        assertThat(Accounts.json(http.get("/api/v1/me/notifications/unread-count", asha)).get("unread").asLong())
                .isZero();
    }

    @Test
    void crossingAQuarterlyMilestoneWithRecordedSpendsNotifiesOnce() {
        // schema/examples/demo-bank-gold.json: ₹1,50,000 in a calendar quarter gives a ₹1,500 Demo Travel voucher.
        long card = jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network) VALUES ('demo-milestone', 'Demo Bank',
                'Demo Bank Milestone', 'visa') RETURNING id""").query(Long.class).single();
        jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, published_at, published_by)
                VALUES (:card, 1, 'published', CAST(:rules AS jsonb), 2, now(), 'vinayak')""")
                .param("card", card).param("rules", Fixtures.example("demo-bank-gold.json")).update();
        long wallet = Accounts.json(http.post("/api/v1/me/wallet", asha, "{\"card_slug\": \"demo-milestone\"}"))
                .get("id").asLong();

        spend(wallet, 100000);
        assertThat(notifications.unread(ashaId)).isZero();
        spend(wallet, 60000);
        spend(wallet, 10000);

        JsonNode items = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("type").asString()).isEqualTo("MILESTONE");
        assertThat(items.get(0).get("title").asString()).isEqualTo("Demo Bank Milestone: milestone reached");
        assertThat(items.get(0).get("body").asString()).isEqualTo("Your recorded spends on Demo Bank Milestone "
                + "reached ₹1,50,000 this quarter. The card's terms give Demo Travel voucher worth ₹1,500.");
        assertThat(items.get(0).get("link").asString()).isEqualTo("/cards/demo-milestone");
        assertThat(notifications.unread(raviId)).isZero();
    }

    void spend(long walletCardId, int amount) {
        HttpResponse<String> r = http.post("/api/v1/me/spends", asha, """
                {"wallet_card_id": %d, "amount": %d, "category": "shopping", "channel": "online"}"""
                .formatted(walletCardId, amount));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }
}
