package com.pointproof.core.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestData;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class JobLifecycleServiceIT {

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired JobLifecycleService lifecycle;
    @Autowired JobRepository jobs;
    TestHttp http;
    long jobId;
    long refreshId;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        http.post("/admin/cards", TestHttp.ADMIN, TestData.GOLD_CARD);
        jobId = jdbc.sql("SELECT min(id) FROM job").query(Long.class).single();
        refreshId = jdbc.sql("SELECT id FROM refresh").query(Long.class).single();
    }

    Job job() {
        return jobs.find(jobId).orElseThrow();
    }

    String refreshStatus() {
        return jdbc.sql("SELECT status FROM refresh WHERE id = :id").param("id", refreshId).query(String.class)
                .single();
    }

    @Test
    void backoffDoublesFrom30Seconds() {
        assertThat(lifecycle.backoff(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(lifecycle.backoff(2)).isEqualTo(Duration.ofMinutes(1));
        assertThat(lifecycle.backoff(3)).isEqualTo(Duration.ofMinutes(2));
        assertThat(lifecycle.backoff(4)).isEqualTo(Duration.ofMinutes(4));
    }

    @Test
    void retryableFailuresWaitThenFailOnTheFifthAttempt() {
        for (int attempt = 1; attempt <= 4; attempt++) {
            lifecycle.start(jobId);
            lifecycle.failAttempt(jobId, "503 from bank", true);
            assertThat(job().status()).isEqualTo("retry_wait");
            assertThat(job().attempts()).isEqualTo(attempt);
            assertThat(job().nextRunAt()).isNotNull();
            jdbc.sql("UPDATE job SET status = 'queued' WHERE id = :id").param("id", jobId).update();
        }
        lifecycle.start(jobId);
        lifecycle.failAttempt(jobId, "503 from bank", true);

        assertThat(job().status()).isEqualTo("failed");
        assertThat(job().attempts()).isEqualTo(5);
        assertThat(job().error()).isEqualTo("503 from bank");
    }

    @Test
    void nonRetryableErrorFailsImmediately() {
        lifecycle.start(jobId);
        lifecycle.failAttempt(jobId, "blocked by robots.txt", false);
        assertThat(job().status()).isEqualTo("failed");
        assertThat(job().attempts()).isEqualTo(1);
    }

    @Test
    void bothFetchesFailingFailsTheRefresh() {
        for (Long id : jdbc.sql("SELECT id FROM job ORDER BY id").query(Long.class).list()) {
            lifecycle.start(id);
            lifecycle.failAttempt(id, "404", false);
        }
        assertThat(refreshStatus()).isEqualTo("failed");
    }

    @Test
    void succeedIsIdempotent() {
        lifecycle.start(jobId);
        lifecycle.succeed(jobId, "{\"changed\": false}");
        var updated = job().updatedAt();
        lifecycle.succeed(jobId, "{\"changed\": true}");

        assertThat(job().status()).isEqualTo("succeeded");
        assertThat(job().result()).contains("false");
        assertThat(job().updatedAt()).isEqualTo(updated);
    }

    @Test
    void startOnFinishedJobIs409() {
        lifecycle.start(jobId);
        lifecycle.succeed(jobId, "{}");
        HttpResponse<String> response = http.post("/internal/jobs/" + jobId + "/start", TestHttp.SERVICE, "");
        assertThat(response.statusCode()).isEqualTo(409);
    }

    @Test
    void internalCallbacksOverHttp() {
        HttpResponse<String> started = http.post("/internal/jobs/" + jobId + "/start", TestHttp.SERVICE, "");
        assertThat(started.statusCode()).isEqualTo(200);
        assertThat(started.body()).contains("\"status\":\"running\"", "\"url\":\"https://www.demo-bank.example");

        HttpResponse<String> failed = http.post("/internal/jobs/" + jobId + "/fail-attempt", TestHttp.SERVICE,
                "{\"error\": \"timeout\", \"retryable\": true}");
        assertThat(failed.body()).contains("\"status\":\"retry_wait\"", "\"attempts\":1");
    }

    @Test
    void retrySchedulerRequeuesDueJobsWithOneOutboxRow() {
        lifecycle.start(jobId);
        lifecycle.failAttempt(jobId, "timeout", true);
        jdbc.sql("UPDATE job SET next_run_at = now() - interval '1 second' WHERE id = :id").param("id", jobId)
                .update();
        long outboxBefore = jdbc.sql("SELECT count(*) FROM outbox WHERE job_id = :id").param("id", jobId)
                .query(Long.class).single();

        assertThat(lifecycle.requeueDueRetries()).isEqualTo(1);

        assertThat(job().status()).isEqualTo("queued");
        assertThat(job().attempts()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE job_id = :id").param("id", jobId)
                .query(Long.class).single()).isEqualTo(outboxBefore + 1);
        assertThat(lifecycle.requeueDueRetries()).isZero();
    }

    @Test
    void notYetDueRetryStaysWaiting() {
        lifecycle.start(jobId);
        lifecycle.failAttempt(jobId, "timeout", true);
        assertThat(lifecycle.requeueDueRetries()).isZero();
        assertThat(job().status()).isEqualTo("retry_wait");
    }

    @Test
    void deadLetterListAndAdminRetry() {
        lifecycle.start(jobId);
        lifecycle.failAttempt(jobId, "404 Not Found", false);

        HttpResponse<String> list = http.get("/admin/jobs?status=failed", TestHttp.ADMIN);
        assertThat(list.body()).contains("404 Not Found", "Demo Bank Gold", "\"attempts\":1");

        HttpResponse<String> retried = http.post("/admin/jobs/" + jobId + "/retry", TestHttp.ADMIN, "");
        assertThat(retried.statusCode()).isEqualTo(200);
        assertThat(job().status()).isEqualTo("queued");
        assertThat(job().attempts()).isZero();
        assertThat(http.post("/admin/jobs/" + jobId + "/retry", TestHttp.ADMIN, "").statusCode()).isEqualTo(409);
    }
}
