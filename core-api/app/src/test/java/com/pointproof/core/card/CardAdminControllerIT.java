package com.pointproof.core.card;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class CardAdminControllerIT {

    public static final String GOLD = """
            {"slug": "demo-bank-gold", "issuer": "Demo Bank", "name": "Demo Bank Gold", "network": "visa",
             "urls": [{"url": "https://www.demo-bank.example/cards/gold"},
                      {"url": "https://www.demo-bank.example/docs/gold-mitc.pdf", "kind_hint": "pdf"}]}""";

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    TestHttp http;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        http = new TestHttp(port);
    }

    long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    @Test
    void noTokenIs401() {
        assertThat(http.post("/admin/cards", null, GOLD).statusCode()).isEqualTo(401);
        assertThat(http.get("/admin/cards", "wrong-token").statusCode()).isEqualTo(401);
    }

    @Test
    void serviceTokenCannotUseAdminApi() {
        assertThat(http.post("/admin/cards", TestHttp.SERVICE, GOLD).statusCode()).isEqualTo(403);
    }

    @Test
    void adminTokenCannotUseInternalApi() {
        assertThat(http.post("/internal/jobs/1/start", TestHttp.ADMIN, "").statusCode()).isEqualTo(403);
    }

    @Test
    void createsCardWithOneFetchJobPerUrlInOneTransaction() {
        HttpResponse<String> response = http.post("/admin/cards", TestHttp.ADMIN, GOLD);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).contains("\"card_id\"", "\"refresh_id\"", "\"job_ids\"");
        assertThat(count("card")).isEqualTo(1);
        assertThat(count("card_source")).isEqualTo(2);
        assertThat(count("job")).isEqualTo(2);
        assertThat(count("outbox")).isEqualTo(2);
        assertThat(jdbc.sql("SELECT status FROM refresh").query(String.class).single()).isEqualTo("fetching");
        assertThat(jdbc.sql("SELECT DISTINCT stream FROM outbox").query(String.class).single())
                .isEqualTo("jobs:terms.fetch");
        assertThat(jdbc.sql("SELECT payload->>'url' FROM job ORDER BY id").query(String.class).list())
                .containsExactly("https://www.demo-bank.example/cards/gold",
                        "https://www.demo-bank.example/docs/gold-mitc.pdf");
    }

    @Test
    void disallowedUrlSavesNothing() {
        String body = GOLD.replace("https://www.demo-bank.example/docs/gold-mitc.pdf",
                "https://evil.example/gold.pdf");

        HttpResponse<String> response = http.post("/admin/cards", TestHttp.ADMIN, body);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("https://evil.example/gold.pdf");
        assertThat(count("card")).isZero();
        assertThat(count("job")).isZero();
        assertThat(count("outbox")).isZero();
    }

    @Test
    void duplicateSlugIs409() {
        http.post("/admin/cards", TestHttp.ADMIN, GOLD);
        assertThat(http.post("/admin/cards", TestHttp.ADMIN, GOLD).statusCode()).isEqualTo(409);
    }

    @Test
    void invalidSlugIs400() {
        assertThat(http.post("/admin/cards", TestHttp.ADMIN, GOLD.replace("demo-bank-gold", "Demo Gold"))
                .statusCode()).isEqualTo(400);
    }

    @Test
    void refreshWhileFetchingIs409() {
        http.post("/admin/cards", TestHttp.ADMIN, GOLD);
        long cardId = jdbc.sql("SELECT id FROM card").query(Long.class).single();

        assertThat(http.post("/admin/cards/" + cardId + "/refresh", TestHttp.ADMIN, "{}").statusCode())
                .isEqualTo(409);
    }

    @Test
    void refreshAfterPreviousFinishedQueuesNewJobs() {
        http.post("/admin/cards", TestHttp.ADMIN, GOLD);
        long cardId = jdbc.sql("SELECT id FROM card").query(Long.class).single();
        jdbc.sql("UPDATE refresh SET status = 'unchanged'").update();

        HttpResponse<String> response = http.post("/admin/cards/" + cardId + "/refresh", TestHttp.ADMIN, "{}");

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(count("job")).isEqualTo(4);
        assertThat(count("refresh")).isEqualTo(2);
    }

    @Test
    void listsCards() {
        http.post("/admin/cards", TestHttp.ADMIN, GOLD);
        HttpResponse<String> response = http.get("/admin/cards", TestHttp.ADMIN);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("demo-bank-gold", "\"latest_refresh\"");
    }

    @Test
    void healthStaysOpen() {
        assertThat(http.get("/actuator/health", null).statusCode()).isEqualTo(200);
    }
}
