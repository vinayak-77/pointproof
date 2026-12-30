package com.pointproof.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.time.Instant;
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

/** F3-S1: email codes, Google sign-in, refresh rotation and sign-out. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class AuthIT {

    static final String EMAIL = "asha@example.com";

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

    @Test
    void concurrentRequestsLeaveOnePendingCode() throws Exception {
        var gate = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> request = () -> {
                gate.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return accounts.start(EMAIL).statusCode();
            };
            var first = pool.submit(request);
            var second = pool.submit(request);
            assertThat(first.get()).isEqualTo(202);
            assertThat(second.get()).isEqualTo(202);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM email_code WHERE email = :email AND used_at IS NULL")
                .param("email", EMAIL).query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    void usingTheReplacementCannotReviveAnEarlierCode() {
        String address = "replace@example.org";
        accounts.start(address);
        String original = mail.lastCode(address);
        accounts.start(address);
        assertThat(jdbc.sql("SELECT count(*) FROM email_code WHERE email = :email AND used_at IS NULL")
                .param("email", address).query(Long.class).single()).isEqualTo(1L);
        assertThat(accounts.verify(address, mail.lastCode(address)).statusCode()).isEqualTo(200);
        assertThat(accounts.verify(address, original).statusCode()).isEqualTo(400);
    }

    @Test
    void anEmailCodeSignsInAndTheSameEmailFindsTheSameAccount() {
        assertThat(accounts.start(" Asha@Example.com ").statusCode()).isEqualTo(202);
        String code = mail.lastCode(EMAIL);
        assertThat(code).matches("\\d{6}");
        assertThat(jdbc.sql("SELECT code_hash FROM email_code").query(String.class).single()).doesNotContain(code);

        HttpResponse<String> first = accounts.verify(EMAIL, code);
        assertThat(first.statusCode()).isEqualTo(200);
        JsonNode session = Accounts.json(first);
        assertThat(session.get("user").get("email").asString()).isEqualTo(EMAIL);

        HttpResponse<String> me = http.get("/api/v1/me", session.get("access_token").asString());
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(Accounts.json(me).get("id").asLong()).isEqualTo(session.get("user").get("id").asLong());

        // The code works once.
        assertThat(accounts.verify(EMAIL, code).statusCode()).isEqualTo(400);
        // Signing in again finds the same account.
        assertThat(accounts.signIn(EMAIL).get("user").get("id").asLong())
                .isEqualTo(session.get("user").get("id").asLong());
        assertThat(jdbc.sql("SELECT count(*) FROM app_user").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void fiveWrongCodesLockTheCodeEvenIfTheSixthIsRight() {
        accounts.start(EMAIL);
        String code = mail.lastCode(EMAIL);
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 4; i >= 0; i--) {
            HttpResponse<String> r = accounts.verify(EMAIL, wrong);
            assertThat(r.statusCode()).isEqualTo(400);
            assertThat(r.body()).contains(i + (i == 1 ? " attempt" : " attempts") + " left");
        }
        assertThat(accounts.verify(EMAIL, code).statusCode()).isEqualTo(429);
    }

    @Test
    void anExpiredCodeIsRefusedAndANewCodeRetiresTheOldOne() {
        accounts.start(EMAIL);
        String old = mail.lastCode(EMAIL);
        jdbc.sql("UPDATE email_code SET expires_at = now() - interval '1 second'").update();
        assertThat(accounts.verify(EMAIL, old).body()).contains("expired");

        accounts.start(EMAIL);
        String fresh = mail.lastCode(EMAIL);
        if (!fresh.equals(old)) {
            assertThat(accounts.verify(EMAIL, old).statusCode()).isEqualTo(400);
        }
        assertThat(accounts.verify(EMAIL, fresh).statusCode()).isEqualTo(200);
    }

    @Test
    void codeRequestsAreLimitedPerAddressAndBadAddressesRefused() {
        for (int i = 0; i < 5; i++) {
            assertThat(accounts.start(EMAIL).statusCode()).isEqualTo(202);
        }
        assertThat(accounts.start(EMAIL).statusCode()).isEqualTo(429);
        assertThat(accounts.verify(EMAIL, mail.lastCode(EMAIL)).statusCode()).isEqualTo(200);
        assertThat(accounts.start("not-an-email").statusCode()).isEqualTo(400);
    }

    @Test
    void signInEndpointsNeedTheWebToken() {
        assertThat(http.post("/api/v1/auth/email/start", null, "{\"email\": \"" + EMAIL + "\"}").statusCode())
                .isEqualTo(401);
        assertThat(http.post("/api/v1/auth/email/start", TestHttp.ADMIN, "{\"email\": \"" + EMAIL + "\"}")
                .statusCode()).isEqualTo(403);
        assertThat(http.get("/api/v1/me", "not-a-token").statusCode()).isEqualTo(401);
        assertThat(http.get("/api/v1/me", TestHttp.WEB).statusCode()).isEqualTo(403);
    }

    @Test
    void googleSignInAcceptsOnlyAVerifiedEmailForOurClient() {
        Instant later = Instant.now().plusSeconds(600);
        String good = TestAuthConfig.googleToken("Asha@Example.com", true, TestAuthConfig.GOOGLE_CLIENT,
                "https://accounts.google.com", later);
        HttpResponse<String> ok = google(good);
        assertThat(ok.statusCode()).isEqualTo(200);
        long id = Accounts.json(ok).get("user").get("id").asLong();
        // Same email by code: same account.
        assertThat(accounts.signIn(EMAIL).get("user").get("id").asLong()).isEqualTo(id);

        assertThat(google(TestAuthConfig.googleToken(EMAIL, false, TestAuthConfig.GOOGLE_CLIENT,
                "accounts.google.com", later)).statusCode()).isEqualTo(401);
        assertThat(google(TestAuthConfig.googleToken(EMAIL, true, "someone-else", "accounts.google.com", later))
                .statusCode()).isEqualTo(401);
        assertThat(google(TestAuthConfig.googleToken(EMAIL, true, TestAuthConfig.GOOGLE_CLIENT,
                "https://evil.example", later)).statusCode()).isEqualTo(401);
        assertThat(google(TestAuthConfig.googleToken(EMAIL, true, TestAuthConfig.GOOGLE_CLIENT,
                "accounts.google.com", Instant.now().minusSeconds(600))).statusCode()).isEqualTo(401);
        assertThat(google("garbage").statusCode()).isEqualTo(401);
    }

    @Test
    void refreshRotatesAndAReusedTokenEndsTheWholeSignIn() {
        JsonNode session = accounts.signIn(EMAIL);
        String first = session.get("refresh_token").asString();

        HttpResponse<String> rotated = refresh(first);
        assertThat(rotated.statusCode()).isEqualTo(200);
        String second = Accounts.json(rotated).get("refresh_token").asString();
        assertThat(second).isNotEqualTo(first);

        // Within the grace period a second use is a race, not theft: 409 and nothing revoked.
        assertThat(refresh(first).statusCode()).isEqualTo(409);
        // After it, reuse revokes the family: the newest token stops working too.
        jdbc.sql("UPDATE refresh_token SET used_at = now() - interval '1 minute' WHERE used_at IS NOT NULL").update();
        assertThat(refresh(first).statusCode()).isEqualTo(401);
        assertThat(refresh(second).statusCode()).isEqualTo(401);
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_token WHERE token_hash = :h")
                .param("h", RefreshTokens.hash(first)).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void signingOutRevokesTheRefreshToken() {
        String token = accounts.signIn(EMAIL).get("refresh_token").asString();
        assertThat(http.post("/api/v1/auth/logout", TestHttp.WEB, "{\"refresh_token\": \"" + token + "\"}")
                .statusCode()).isEqualTo(204);
        assertThat(refresh(token).statusCode()).isEqualTo(401);
        assertThat(refresh("unknown").statusCode()).isEqualTo(401);
    }

    HttpResponse<String> google(String idToken) {
        return http.post("/api/v1/auth/google", TestHttp.WEB, "{\"id_token\": \"" + idToken + "\"}");
    }

    HttpResponse<String> refresh(String token) {
        return http.post("/api/v1/auth/refresh", TestHttp.WEB, "{\"refresh_token\": \"" + token + "\"}");
    }
}
