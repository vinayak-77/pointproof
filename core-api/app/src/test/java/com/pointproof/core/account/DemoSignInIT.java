package com.pointproof.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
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

/** The localhost demo's fixed code: one address only, and still a normal one-time code in every other way. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pointproof.auth.demo-email=Demo@PointProof.example", "pointproof.auth.demo-code=424242"})
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class DemoSignInIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    Accounts accounts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        accounts = new Accounts(new TestHttp(port), mail);
    }

    @Test
    void theDemoAddressAlwaysGetsTheDemoCode() {
        for (int i = 0; i < 2; i++) {
            accounts.start("demo@pointproof.example");
            assertThat(accounts.verify("demo@pointproof.example", "424242").statusCode()).isEqualTo(200);
        }
    }

    @Test
    void theDemoCodeStillNeedsToBeAskedFor() {
        assertThat(accounts.verify("demo@pointproof.example", "424242").statusCode()).isEqualTo(400);
    }

    @Test
    void anyOtherAddressGetsARandomCode() {
        // One address could draw 424242 by chance; three in a row will not.
        long fixed = java.util.stream.Stream.of("asha@example.com", "ravi@example.com", "meera@example.com")
                .filter(email -> {
                    accounts.start(email);
                    return mail.lastCode(email).equals("424242");
                }).count();
        assertThat(fixed).isLessThan(3);
    }
}
