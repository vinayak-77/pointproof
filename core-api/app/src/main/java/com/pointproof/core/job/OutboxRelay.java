package com.pointproof.core.job;

import java.util.List;
import java.util.Map;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes outbox rows to Redis Streams (F2 D6). Rows are locked with SKIP LOCKED, so two relays running at once
 * never publish the same row. If Redis fails, the transaction rolls back and the rows are retried on the next run.
 * A crash between XADD and commit can publish a row twice; the worker's start call makes that harmless.
 */
@Component
public class OutboxRelay {

    static final int BATCH = 50;

    private final OutboxRepository outbox;
    private final JobRepository jobs;
    private final StringRedisTemplate redis;

    public OutboxRelay(OutboxRepository outbox, JobRepository jobs, StringRedisTemplate redis) {
        this.outbox = outbox;
        this.jobs = jobs;
        this.redis = redis;
    }

    /** Publishes one batch and returns how many rows it published. */
    @Transactional
    public int publishBatch() {
        List<OutboxRow> rows = outbox.lockUnpublished(BATCH);
        for (OutboxRow row : rows) {
            String type = jobs.find(row.jobId()).map(Job::type).orElse("unknown");
            redis.opsForStream().add(StreamRecords.newRecord().in(row.stream())
                    .ofMap(Map.of("job_id", Long.toString(row.jobId()), "type", type)));
            outbox.markPublished(row.id());
        }
        return rows.size();
    }
}
