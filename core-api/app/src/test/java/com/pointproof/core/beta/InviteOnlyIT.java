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

/** R1-S2: with invite-only on, only invited addresses get a code or keep a session. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "pointproof.beta.invite-only=true")
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class InviteOnlyIT {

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

    HttpResponse<String> invite(String email) {
        return http.post("/admin/invites", TestHttp.ADMIN,
                "{\"email\": \"" + email + "\", \"invited_by\": \"vinayak\", \"note\": \"college friend\"}");
    }

    @Test
    void anAddressThatIsNotInvitedGetsNoCodeAndTheSameAnswerWhetherItHasAnAccountOrNot() {
        HttpResponse<String> refused = accounts.start("stranger@example.com");
        assertThat(refused.statusCode()).isEqualTo(403);
        assertThat(refused.body()).contains("PointProof is invite-only for now.");
        assertThat(mail.lastCode("stranger@example.com")).as("no email was sent").isNull();

        assertThat(invite(" Asha@Example.com ").statusCode()).isEqualTo(201);
        assertThat(accounts.start("asha@example.com").statusCode()).isEqualTo(202);
        assertThat(accounts.verify("asha@example.com", mail.lastCode("asha@example.com")).statusCode())
                .isEqualTo(200);

        JsonNode list = Accounts.json(http.get("/admin/invites", TestHttp.ADMIN));
        assertThat(list.get("invite_only").asBoolean()).isTrue();
        assertThat(list.get("invites").get(0).get("email").asString()).isEqualTo("asha@example.com");
        assertThat(list.get("invites").get(0).get("note").asString()).isEqualTo("college friend");
        assertThat(invite("not an address").statusCode()).isEqualTo(400);
        assertThat(http.get("/admin/invites", TestHttp.WEB).statusCode()).isEqualTo(403);
    }

    @Test
    void removingAnInviteEndsTheSessionAtTheNextRefresh() {
        invite("ravi@example.com");
        JsonNode session = accounts.signIn("ravi@example.com");
        String refresh = session.get("refresh_token").asString();

        assertThat(http.delete("/admin/invites/ravi@example.com", TestHttp.ADMIN).statusCode()).isEqualTo(204);
        assertThat(http.delete("/admin/invites/ravi@example.com", TestHttp.ADMIN).statusCode()).isEqualTo(404);

        HttpResponse<String> r = http.post("/api/v1/auth/refresh", TestHttp.WEB,
                "{\"refresh_token\": \"" + refresh + "\"}");
        assertThat(r.statusCode()).isEqualTo(401);
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_token WHERE revoked_at IS NULL").query(Integer.class)
                .single()).isZero();
        assertThat(accounts.start("ravi@example.com").statusCode()).isEqualTo(403);
    }
}
