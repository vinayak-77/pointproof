package com.pointproof.core.review;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RuleSetRepository {

    private final JdbcClient jdbc;

    public RuleSetRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long cardId, int version, String status, String rulesJson, int schemaVersion, Long jobId,
            String validationErrorsJson, String notStatedJson, String model, String promptVersion) {
        return jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, created_from_job,
                    validation_errors, not_stated, model, prompt_version)
                VALUES (:card, :version, :status, CAST(:rules AS jsonb), :schema, :job,
                    CAST(:errors AS jsonb), CAST(:notStated AS jsonb), :model, :prompt)
                RETURNING id""")
                .param("card", cardId).param("version", version).param("status", status).param("rules", rulesJson)
                .param("schema", schemaVersion).param("job", jobId).param("errors", validationErrorsJson)
                .param("notStated", notStatedJson).param("model", model).param("prompt", promptVersion)
                .query(Long.class).single();
    }

    /** Next version number for a card, counting every version ever created (drafts and rejected ones too). */
    public int nextVersion(long cardId) {
        return jdbc.sql("SELECT coalesce(max(version), 0) + 1 FROM rule_set WHERE card_id = :card")
                .param("card", cardId).query(Integer.class).single();
    }

    public Optional<RuleSetRow> find(long id) {
        return jdbc.sql("SELECT * FROM rule_set WHERE id = :id").param("id", id).query(RuleSetRow.class).optional();
    }

    public Optional<RuleSetRow> findForUpdate(long id) {
        return jdbc.sql("SELECT * FROM rule_set WHERE id = :id FOR UPDATE").param("id", id)
                .query(RuleSetRow.class).optional();
    }

    public Optional<RuleSetRow> findPublished(long cardId) {
        return jdbc.sql("SELECT * FROM rule_set WHERE card_id = :card AND status = 'published'")
                .param("card", cardId).query(RuleSetRow.class).optional();
    }

    public List<RuleSetRow> findPublishedForCards(List<Long> cardIds) {
        if (cardIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT * FROM rule_set WHERE card_id IN (:cards) AND status = 'published'")
                .param("cards", cardIds).query(RuleSetRow.class).list();
    }

    public List<RuleSetRow> findByStatuses(List<String> statuses) {
        return jdbc.sql("SELECT * FROM rule_set WHERE status IN (:statuses) ORDER BY created_at DESC, id DESC")
                .param("statuses", statuses).query(RuleSetRow.class).list();
    }

    public Optional<RuleSetRow> findOpenDraft(long cardId) {
        return jdbc.sql("""
                SELECT * FROM rule_set WHERE card_id = :card AND status IN ('draft', 'in_review')
                ORDER BY version DESC LIMIT 1""")
                .param("card", cardId).query(RuleSetRow.class).optional();
    }

    public void updateStatus(long id, String status) {
        jdbc.sql("UPDATE rule_set SET status = :status WHERE id = :id").param("id", id).param("status", status).update();
    }

    public void updateRules(long id, String rulesJson) {
        jdbc.sql("UPDATE rule_set SET rules = CAST(:rules AS jsonb) WHERE id = :id")
                .param("id", id).param("rules", rulesJson).update();
    }

    public void markPublished(long id, String reviewer) {
        jdbc.sql("""
                UPDATE rule_set SET status = 'published', published_at = now(), published_by = :reviewer
                WHERE id = :id""").param("id", id).param("reviewer", reviewer).update();
    }

    public void supersedePublished(long cardId) {
        jdbc.sql("UPDATE rule_set SET status = 'superseded' WHERE card_id = :card AND status = 'published'")
                .param("card", cardId).update();
    }
}
