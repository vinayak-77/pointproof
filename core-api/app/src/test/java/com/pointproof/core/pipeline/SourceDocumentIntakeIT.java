package com.pointproof.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.job.JobLifecycleService;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Hashes;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestData;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
class SourceDocumentIntakeIT {

    static final String SHA_A = "a".repeat(64);
    static final String SHA_B = "b".repeat(64);
    static final String SHA_C = "c".repeat(64);

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired JobLifecycleService lifecycle;
    TestHttp http;
    long cardId;
    List<long[]> fetches; // {jobId, cardSourceId}

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        http = new TestHttp(port);
        http.post("/admin/cards", TestHttp.ADMIN, TestData.GOLD_CARD);
        cardId = jdbc.sql("SELECT id FROM card").query(Long.class).single();
        fetches = loadFetches();
    }

    List<long[]> loadFetches() {
        return jdbc.sql("""
                SELECT id, (payload->>'card_source_id')::bigint AS source FROM job
                WHERE type = 'terms.fetch' AND status = 'queued' ORDER BY id""")
                .query((rs, n) -> new long[] {rs.getLong("id"), rs.getLong("source")}).list();
    }

    HttpResponse<String> postDocument(long[] fetch, String sha) {
        String body = """
                {"job_id": %d, "card_source_id": %d, "url": "https://www.demo-bank.example/gold", "kind": "html",
                 "sha256": "%s", "object_key": "raw/%s"}""".formatted(fetch[0], fetch[1], sha, sha);
        return http.post("/internal/source-documents", TestHttp.SERVICE, body);
    }

    /** What the worker does for one fetch job: start, report the document, succeed with the result. */
    void runFetch(long[] fetch, String sha) {
        lifecycle.start(fetch[0]);
        HttpResponse<String> response = postDocument(fetch, sha);
        assertThat(response.statusCode()).isEqualTo(200);
        lifecycle.succeed(fetch[0], response.body());
    }

    int extractJobs() {
        return jdbc.sql("SELECT count(*) FROM job WHERE type = 'terms.extract'").query(Integer.class).single();
    }

    String refreshStatus() {
        return jdbc.sql("SELECT status FROM refresh ORDER BY id DESC LIMIT 1").query(String.class).single();
    }

    int documentCount() {
        return jdbc.sql("SELECT count(*) FROM source_document").query(Integer.class).single();
    }

    void succeedLatestExtract() {
        long id = jdbc.sql("SELECT max(id) FROM job WHERE type = 'terms.extract'").query(Long.class).single();
        lifecycle.start(id);
        lifecycle.succeed(id, "{}");
    }

    void startNewRefresh() {
        assertThat(http.post("/admin/cards/" + cardId + "/refresh", TestHttp.ADMIN, "{}").statusCode())
                .isEqualTo(202);
        fetches = loadFetches();
    }

    @Test
    void sameHashTwiceIsUnchangedAndStoresNoNewRow() {
        HttpResponse<String> first = postDocument(fetches.get(0), SHA_A);
        HttpResponse<String> second = postDocument(fetches.get(0), SHA_A);

        assertThat(first.body()).contains("\"changed\":true");
        assertThat(second.body()).contains("\"changed\":false");
        assertThat(documentCount()).isEqualTo(1);
    }

    @Test
    void newBytesWithTheSameTextAreUnchangedButNewTextIsNot() {
        postDocument(fetches.get(0), SHA_A);
        long id = jdbc.sql("SELECT id FROM source_document").query(Long.class).single();
        http.put("/internal/source-documents/" + id + "/text", TestHttp.SERVICE,
                "{\"text\": \"Earn 4 points per ₹150\"}");

        assertThat(postDocument(fetches.get(0), SHA_B, "Earn 4 points per ₹150").body())
                .contains("\"changed\":false");
        assertThat(documentCount()).isEqualTo(1);
        assertThat(postDocument(fetches.get(0), SHA_C, "Earn 2 points per ₹150").body())
                .contains("\"changed\":true");
    }

    HttpResponse<String> postDocument(long[] fetch, String sha, String text) {
        String body = """
                {"job_id": %d, "card_source_id": %d, "url": "https://www.demo-bank.example/gold", "kind": "html",
                 "sha256": "%s", "object_key": "raw/%s", "text_sha256": "%s"}"""
                .formatted(fetch[0], fetch[1], sha, sha, Hashes.sha256(text));
        return http.post("/internal/source-documents", TestHttp.SERVICE, body);
    }

    @Test
    void wrongSourceForTheJobIsRefused() {
        long[] mismatched = {fetches.get(0)[0], fetches.get(1)[1]};
        assertThat(postDocument(mismatched, SHA_A).statusCode()).isEqualTo(400);
        assertThat(http.post("/internal/source-documents", TestHttp.ADMIN, "{}").statusCode()).isEqualTo(403);
    }

    @Test
    void oneChangedOneUnchangedQueuesExactlyOneExtractAfterTheLastFetch() {
        runFetch(fetches.get(0), SHA_A);
        runFetch(fetches.get(1), SHA_B);
        succeedLatestExtract();
        startNewRefresh();

        runFetch(fetches.get(0), SHA_A); // unchanged
        assertThat(extractJobs()).isEqualTo(1);
        runFetch(fetches.get(1), SHA_C); // changed

        assertThat(extractJobs()).isEqualTo(2);
        assertThat(refreshStatus()).isEqualTo("extracting");
        String payload = jdbc.sql("SELECT payload::text FROM job WHERE type = 'terms.extract' ORDER BY id DESC LIMIT 1")
                .query(String.class).single();
        assertThat(payload).contains(SHA_A).contains(SHA_C).doesNotContain(SHA_B);
    }

    @Test
    void bothUnchangedAfterASuccessfulExtractIsUnchanged() {
        runFetch(fetches.get(0), SHA_A);
        runFetch(fetches.get(1), SHA_B);
        succeedLatestExtract();
        startNewRefresh();

        runFetch(fetches.get(0), SHA_A);
        runFetch(fetches.get(1), SHA_B);

        assertThat(refreshStatus()).isEqualTo("unchanged");
        assertThat(extractJobs()).isEqualTo(1);
    }

    @Test
    void unchangedDocumentsWhoseExtractFailedAreExtractedAgain() {
        runFetch(fetches.get(0), SHA_A);
        runFetch(fetches.get(1), SHA_B);
        long extract = jdbc.sql("SELECT id FROM job WHERE type = 'terms.extract'").query(Long.class).single();
        lifecycle.start(extract);
        lifecycle.failAttempt(extract, "budget reached", false);
        assertThat(refreshStatus()).isEqualTo("failed");
        startNewRefresh();

        runFetch(fetches.get(0), SHA_A);
        runFetch(fetches.get(1), SHA_B);

        assertThat(refreshStatus()).isEqualTo("extracting");
        assertThat(extractJobs()).isEqualTo(1); // the same job, queued again
        assertThat(jdbc.sql("SELECT status FROM job WHERE id = :id").param("id", extract).query(String.class)
                .single()).isEqualTo("queued");
    }

    @Test
    void concurrentLastCallbacksQueueExactlyOneExtract() throws Exception {
        lifecycle.start(fetches.get(0)[0]);
        lifecycle.start(fetches.get(1)[0]);
        String r0 = postDocument(fetches.get(0), SHA_A).body();
        String r1 = postDocument(fetches.get(1), SHA_B).body();
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Object>> tasks = List.of(
                    () -> { barrier.await(); return lifecycle.succeed(fetches.get(0)[0], r0); },
                    () -> { barrier.await(); return lifecycle.succeed(fetches.get(1)[0], r1); });
            for (var f : pool.invokeAll(tasks)) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(extractJobs()).isEqualTo(1);
        assertThat(refreshStatus()).isEqualTo("extracting");
    }

    @Test
    void onePermanentFailureAndOneChangedStillQueuesTheExtract() {
        lifecycle.start(fetches.get(0)[0]);
        lifecycle.failAttempt(fetches.get(0)[0], "404 from bank", false);
        runFetch(fetches.get(1), SHA_B);

        assertThat(extractJobs()).isEqualTo(1);
        String payload = jdbc.sql("SELECT payload::text FROM job WHERE type = 'terms.extract'").query(String.class)
                .single();
        assertThat(payload).contains(SHA_B).doesNotContain(SHA_A).contains("\"card_slug\": \"demo-bank-gold\"");
    }

    @Test
    void normalisedTextIsSaved() {
        HttpResponse<String> created = postDocument(fetches.get(0), SHA_A);
        long id = jdbc.sql("SELECT id FROM source_document").query(Long.class).single();

        assertThat(created.statusCode()).isEqualTo(200);
        assertThat(http.put("/internal/source-documents/" + id + "/text", TestHttp.SERVICE,
                "{\"text\": \"## Rewards\\nEarn 4 Reward Points per ₹150 spent\"}").statusCode()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT normalised_text FROM source_document").query(String.class).single())
                .contains("₹150");
        assertThat(http.put("/internal/source-documents/999999/text", TestHttp.SERVICE, "{\"text\": \"x\"}")
                .statusCode()).isEqualTo(404);
    }
}
