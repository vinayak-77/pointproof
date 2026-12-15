package com.pointproof.core.job;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    private final JdbcClient jdbc;

    public OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long jobId, String stream) {
        return jdbc.sql("INSERT INTO outbox (job_id, stream) VALUES (:job, :stream) RETURNING id")
                .param("job", jobId).param("stream", stream).query(Long.class).single();
    }

    public List<OutboxRow> findUnpublished(int limit) {
        return jdbc.sql("SELECT * FROM outbox WHERE published_at IS NULL ORDER BY id LIMIT :limit")
                .param("limit", limit).query(OutboxRow.class).list();
    }

    /** Locks a batch so a concurrent relay skips these rows instead of publishing them twice (F2 D6). */
    public List<OutboxRow> lockUnpublished(int limit) {
        return jdbc.sql("SELECT * FROM outbox WHERE published_at IS NULL ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED")
                .param("limit", limit).query(OutboxRow.class).list();
    }

    public void markPublished(long id) {
        jdbc.sql("UPDATE outbox SET published_at = now() WHERE id = :id").param("id", id).update();
    }
}
