package com.pointproof.core.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestContainersConfig;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class OutboxRelayIT {

    static final String STREAM = "jobs:terms.fetch";

    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired OutboxRelay relay;
    @Autowired JobQueue queue;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void clean() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
    }

    List<Long> enqueue(int n) {
        return tx.execute(s -> {
            List<Long> ids = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                ids.add(queue.enqueue(Job.FETCH, "fetch:test:" + i, "{}", null));
            }
            return ids;
        });
    }

    List<MapRecord<String, Object, Object>> streamEntries() {
        return redis.opsForStream().read(StreamOffset.fromStart(STREAM));
    }

    @Test
    void publishesUnpublishedRowsWithJobIdsAndMarksThem() {
        List<Long> ids = enqueue(3);

        assertThat(relay.publishBatch()).isEqualTo(3);

        assertThat(streamEntries()).extracting(r -> r.getValue().get("job_id"))
                .containsExactly(ids.stream().map(String::valueOf).toArray());
        assertThat(streamEntries()).allSatisfy(r -> assertThat(r.getValue().get("type")).isEqualTo(Job.FETCH));
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE published_at IS NULL").query(Long.class).single())
                .isZero();
        assertThat(relay.publishBatch()).isZero();
    }

    @Test
    void concurrentRelaysNeverPublishARowTwice() throws Exception {
        enqueue(100);
        CountDownLatch go = new CountDownLatch(1);
        Runnable drain = () -> {
            try {
                go.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            while (relay.publishBatch() > 0) {
                // drain
            }
        };
        CompletableFuture<Void> a = CompletableFuture.runAsync(drain);
        CompletableFuture<Void> b = CompletableFuture.runAsync(drain);
        go.countDown();
        CompletableFuture.allOf(a, b).get();

        List<MapRecord<String, Object, Object>> entries = streamEntries();
        Set<Object> jobIds = new HashSet<>();
        entries.forEach(r -> jobIds.add(r.getValue().get("job_id")));
        assertThat(entries).hasSize(100);
        assertThat(jobIds).hasSize(100);
    }
}
