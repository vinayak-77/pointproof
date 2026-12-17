package com.pointproof.core.catalog;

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

/** F4-S1: the public catalogue and card pages. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class CardPagesIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    TestHttp http;
    Drafts drafts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        drafts = new Drafts(jdbc, http);
    }

    @Test
    void anUnpublishedCardIsListedAndItsPageHasNoRules() {
        HttpResponse<String> list = http.get("/api/v1/cards", null);
        HttpResponse<String> page = http.get("/api/v1/cards/demo-bank-gold", null);

        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).contains("\"slug\":\"demo-bank-gold\"").contains("\"published_version\":null");
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("\"published\":null").contains("\"issuer\":\"Demo Bank\"");
    }

    @Test
    void aPublishedPageHasEveryQuoteWithItsUrlAndFetchDate() {
        long id = drafts.create(Drafts.extraction());
        drafts.publish(id);

        HttpResponse<String> page = http.get("/api/v1/cards/demo-bank-gold", null);

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("\"version\":1").contains("\"published_version\":1")
                .contains("\"url\":\"https://www.demo-bank.example/cards/gold\"").contains("\"fetched_at\":")
                .contains("\"rule_key\":\"dining-10x\"");
    }

    @Test
    void lastCheckedIsWhenTheLatestRefreshFinished() {
        assertThat(http.get("/api/v1/cards/demo-bank-gold", null).body()).contains("\"last_checked_at\":null");
        jdbc.sql("UPDATE refresh SET status = 'unchanged', finished_at = '2027-01-10T05:00:00Z'").update();

        assertThat(http.get("/api/v1/cards/demo-bank-gold", null).body())
                .contains("\"last_checked_at\":\"2027-01-10T05:00:00Z\"");
    }

    @Test
    void searchMatchesEveryWordInIssuerOrNameIgnoringCase() {
        assertThat(http.get("/api/v1/cards?q=demo%20GOLD", null).body()).contains("demo-bank-gold");
        assertThat(http.get("/api/v1/cards?q=platinum", null).body()).isEqualTo("[]");
        assertThat(http.get("/api/v1/cards?q=%25", null).body()).isEqualTo("[]");
    }

    @Test
    void unknownCardIs404() {
        assertThat(http.get("/api/v1/cards/no-such-card", null).statusCode()).isEqualTo(404);
    }
}
