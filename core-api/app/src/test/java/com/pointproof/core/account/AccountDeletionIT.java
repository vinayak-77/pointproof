package com.pointproof.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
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

/** F3-S4: delete my account. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class AccountDeletionIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired AccountPurge purge;
    TestHttp http;
    Accounts accounts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        Drafts drafts = new Drafts(jdbc, http);
        drafts.publish(drafts.create(Drafts.extraction()));
        accounts = new Accounts(http, mail);
    }

    @Test
    void deletingSignsOutAtOnceAndThePurgeRemovesEverythingAfterSevenDays() {
        JsonNode session = accounts.signIn("asha@example.com");
        String token = session.get("access_token").asString();
        String refresh = session.get("refresh_token").asString();
        http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"demo-bank-gold\"}");
        JsonNode keep = accounts.signIn("ravi@example.com");
        http.post("/api/v1/me/wallet", keep.get("access_token").asString(), "{\"card_slug\": \"demo-bank-gold\"}");

        assertThat(http.delete("/api/v1/me", token).statusCode()).isEqualTo(204);
        assertThat(http.get("/api/v1/me", token).statusCode()).isEqualTo(401);
        assertThat(http.get("/api/v1/me/wallet", token).statusCode()).isEqualTo(401);
        assertThat(http.post("/api/v1/auth/refresh", TestHttp.WEB, "{\"refresh_token\": \"" + refresh + "\"}")
                .statusCode()).isEqualTo(401);
        // While deletion is pending the address cannot sign in again.
        assertThat(accounts.start("asha@example.com").statusCode()).isEqualTo(409);

        // Six days later nothing is purged yet.
        jdbc.sql("UPDATE app_user SET deleted_at = now() - interval '6 days' WHERE deleted_at IS NOT NULL").update();
        assertThat(purge.purgeDue()).isZero();

        jdbc.sql("UPDATE app_user SET deleted_at = now() - interval '7 days 1 minute' WHERE deleted_at IS NOT NULL")
                .update();
        assertThat(purge.purgeDue()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT email FROM app_user").query(String.class).list())
                .containsExactly("ravi@example.com");
        assertThat(jdbc.sql("SELECT count(*) FROM wallet_card").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM email_code WHERE email = 'asha@example.com'").query(Integer.class)
                .single()).isZero();
        String log = jdbc.sql("SELECT rows_deleted::text FROM account_deletion_log").query(String.class).single();
        assertThat(log).contains("\"wallet_card\": 1", "\"app_user\": 1").doesNotContain("asha");

        // Once purged, the address can start again as a new account.
        assertThat(accounts.start("asha@example.com").statusCode()).isEqualTo(202);
    }
}
