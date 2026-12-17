package com.pointproof.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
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
class LlmCallIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    TestHttp http;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        http = new TestHttp(port);
    }

    String call(String purpose, long micros, boolean cacheHit) {
        return """
                {"job_id": null, "purpose": "%s", "model": "claude-sonnet-5-5", "input_tokens": 35000,
                 "output_tokens": 8000, "cache_read_tokens": 0, "cost_usd_micros": %d, "latency_ms": 41000,
                 "cache_hit": %s, "stop_reason": "end_turn"}""".formatted(purpose, micros, cacheHit);
    }

    @Test
    void totalIsTheAllTimeSumForOnePurpose() {
        assertThat(http.post("/internal/llm-calls", TestHttp.SERVICE, call("extract", 150_000, false)).statusCode())
                .isEqualTo(201);
        http.post("/internal/llm-calls", TestHttp.SERVICE, call("extract", 0, true));
        http.post("/internal/llm-calls", TestHttp.SERVICE, call("chat", 999, false));

        String body = http.get("/internal/llm-calls/total?purpose=extract", TestHttp.SERVICE).body();
        assertThat(body).contains("\"cost_usd_micros\":150000").contains("\"calls\":2");
        assertThat(http.get("/internal/llm-calls/total?purpose=eval", TestHttp.SERVICE).body())
                .contains("\"cost_usd_micros\":0");
    }

    @Test
    void negativeCostIsRefusedAndAdminTokenCannotLog() {
        assertThat(http.post("/internal/llm-calls", TestHttp.SERVICE, call("extract", -1, false)).statusCode())
                .isEqualTo(400);
        assertThat(http.post("/internal/llm-calls", TestHttp.ADMIN, call("extract", 1, false)).statusCode())
                .isEqualTo(403);
    }
}
