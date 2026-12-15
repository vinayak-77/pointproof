package com.pointproof.core.job;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JobRepository {

    private final JdbcClient jdbc;

    public JobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String type, String idempotencyKey, String payloadJson, Long refreshId) {
        return jdbc.sql("""
                INSERT INTO job (type, idempotency_key, payload, refresh_id)
                VALUES (:type, :key, CAST(:payload AS jsonb), :refresh) RETURNING id""")
                .param("type", type).param("key", idempotencyKey).param("payload", payloadJson)
                .param("refresh", refreshId)
                .query(Long.class).single();
    }

    public Optional<Job> find(long id) {
        return jdbc.sql("SELECT * FROM job WHERE id = :id").param("id", id).query(Job.class).optional();
    }

    public Optional<Job> findForUpdate(long id) {
        return jdbc.sql("SELECT * FROM job WHERE id = :id FOR UPDATE").param("id", id).query(Job.class).optional();
    }

    public Optional<Job> findByKey(String key) {
        return jdbc.sql("SELECT * FROM job WHERE idempotency_key = :key").param("key", key).query(Job.class).optional();
    }

    public List<Job> findByRefresh(long refreshId, String type) {
        return jdbc.sql("SELECT * FROM job WHERE refresh_id = :refresh AND type = :type ORDER BY id")
                .param("refresh", refreshId).param("type", type).query(Job.class).list();
    }

    public List<Job> findByStatus(String status) {
        return jdbc.sql("SELECT * FROM job WHERE status = :status ORDER BY updated_at DESC")
                .param("status", status).query(Job.class).list();
    }

    public void markRunning(long id) {
        jdbc.sql("UPDATE job SET status = 'running', updated_at = now() WHERE id = :id").param("id", id).update();
    }

    public void markSucceeded(long id, String resultJson) {
        jdbc.sql("""
                UPDATE job SET status = 'succeeded', result = CAST(:result AS jsonb), error = NULL, updated_at = now()
                WHERE id = :id""").param("id", id).param("result", resultJson).update();
    }

    public void markRetry(long id, int attempts, OffsetDateTime nextRunAt, String error) {
        jdbc.sql("""
                UPDATE job SET status = 'retry_wait', attempts = :attempts, next_run_at = :next, error = :error,
                updated_at = now() WHERE id = :id""")
                .param("id", id).param("attempts", attempts).param("next", nextRunAt)
                .param("error", error).update();
    }

    public void markFailed(long id, int attempts, String error) {
        jdbc.sql("""
                UPDATE job SET status = 'failed', attempts = :attempts, error = :error, next_run_at = NULL,
                updated_at = now() WHERE id = :id""")
                .param("id", id).param("attempts", attempts).param("error", error).update();
    }

    public void requeue(long id, boolean resetAttempts) {
        jdbc.sql("""
                UPDATE job SET status = 'queued', next_run_at = NULL, updated_at = now(),
                attempts = CASE WHEN :reset THEN 0 ELSE attempts END WHERE id = :id""")
                .param("id", id).param("reset", resetAttempts).update();
    }

    /** Retry-wait jobs whose backoff has passed, locked so two schedulers never re-queue the same job. */
    public List<Job> lockDueRetries(int limit) {
        return jdbc.sql("""
                SELECT * FROM job WHERE status = 'retry_wait' AND next_run_at <= now()
                ORDER BY next_run_at LIMIT :limit FOR UPDATE SKIP LOCKED""")
                .param("limit", limit).query(Job.class).list();
    }
}
