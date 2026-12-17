package com.pointproof.core.card;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshRepository {

    private final JdbcClient jdbc;

    public RefreshRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long cardId, String requestedBy) {
        return jdbc.sql("INSERT INTO refresh (card_id, requested_by) VALUES (:card, :by) RETURNING id")
                .param("card", cardId).param("by", requestedBy).query(Long.class).single();
    }

    public Optional<Refresh> find(long id) {
        return jdbc.sql("SELECT * FROM refresh WHERE id = :id").param("id", id).query(Refresh.class).optional();
    }

    /** Locks the refresh row; the fan-in decision runs under this lock (F2 D4). */
    public Optional<Refresh> findForUpdate(long id) {
        return jdbc.sql("SELECT * FROM refresh WHERE id = :id FOR UPDATE").param("id", id)
                .query(Refresh.class).optional();
    }

    public Optional<Refresh> findInProgress(long cardId) {
        return jdbc.sql("""
                SELECT * FROM refresh WHERE card_id = :card AND status IN ('fetching', 'extracting')
                ORDER BY id DESC LIMIT 1""").param("card", cardId).query(Refresh.class).optional();
    }

    public List<Refresh> findByCard(long cardId, int limit) {
        return jdbc.sql("SELECT * FROM refresh WHERE card_id = :card ORDER BY id DESC LIMIT :limit")
                .param("card", cardId).param("limit", limit).query(Refresh.class).list();
    }

    public void updateStatus(long id, String status) {
        jdbc.sql("""
                UPDATE refresh SET status = :status,
                    finished_at = CASE WHEN :status IN ('unchanged', 'done', 'failed') THEN now() END
                WHERE id = :id""").param("id", id).param("status", status).update();
    }

    public void linkExtractJob(long id, long jobId) {
        jdbc.sql("UPDATE refresh SET extract_job_id = :job WHERE id = :id").param("id", id).param("job", jobId).update();
    }

    /** Every refresh waiting on this extract job (it can be shared when two refreshes saw the same documents). */
    public void finishExtracting(long extractJobId, String status) {
        jdbc.sql("""
                UPDATE refresh SET status = :status, finished_at = now()
                WHERE extract_job_id = :job AND status = 'extracting'""")
                .param("job", extractJobId).param("status", status).update();
    }
}
