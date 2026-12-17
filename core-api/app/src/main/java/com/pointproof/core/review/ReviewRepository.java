package com.pointproof.core.review;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Rule sources, review items and review events of a draft. */
@Repository
public class ReviewRepository {

    private final JdbcClient jdbc;

    public ReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertSource(long ruleSetId, String ruleKey, Long documentId, String quote, Integer start,
            Integer end) {
        jdbc.sql("""
                INSERT INTO rule_source (rule_set_id, rule_key, source_document_id, quote, char_start, char_end)
                VALUES (:set, :key, :doc, :quote, :start, :end)""")
                .param("set", ruleSetId).param("key", ruleKey).param("doc", documentId).param("quote", quote)
                .param("start", start).param("end", end).update();
    }

    public List<RuleSource> sources(long ruleSetId) {
        return jdbc.sql("SELECT * FROM rule_source WHERE rule_set_id = :set ORDER BY id")
                .param("set", ruleSetId).query(RuleSource.class).list();
    }

    public void deleteSources(long ruleSetId) {
        jdbc.sql("DELETE FROM rule_source WHERE rule_set_id = :set").param("set", ruleSetId).update();
    }

    public long insertItem(long ruleSetId, String ruleKey, String issue, String detail) {
        return jdbc.sql("""
                INSERT INTO review_item (rule_set_id, rule_key, issue, detail)
                VALUES (:set, :key, :issue, :detail) RETURNING id""")
                .param("set", ruleSetId).param("key", ruleKey).param("issue", issue).param("detail", detail)
                .query(Long.class).single();
    }

    public List<ReviewItem> items(long ruleSetId) {
        return jdbc.sql("SELECT * FROM review_item WHERE rule_set_id = :set ORDER BY id")
                .param("set", ruleSetId).query(ReviewItem.class).list();
    }

    public Optional<ReviewItem> itemForUpdate(long id) {
        return jdbc.sql("SELECT * FROM review_item WHERE id = :id FOR UPDATE").param("id", id)
                .query(ReviewItem.class).optional();
    }

    public void decideItem(long id, String status, String reviewer) {
        jdbc.sql("UPDATE review_item SET status = :status, reviewer = :reviewer, decided_at = now() WHERE id = :id")
                .param("id", id).param("status", status).param("reviewer", reviewer).update();
    }

    public void reopenItem(long id) {
        jdbc.sql("UPDATE review_item SET status = 'open', reviewer = NULL, decided_at = NULL WHERE id = :id")
                .param("id", id).update();
    }

    public void deleteOpenItems(long ruleSetId, List<String> issues) {
        jdbc.sql("DELETE FROM review_item WHERE rule_set_id = :set AND status = 'open' AND issue IN (:issues)")
                .param("set", ruleSetId).param("issues", issues).update();
    }

    public int openCount(long ruleSetId) {
        return jdbc.sql("SELECT count(*) FROM review_item WHERE rule_set_id = :set AND status = 'open'")
                .param("set", ruleSetId).query(Integer.class).single();
    }

    public void insertEvent(long ruleSetId, String action, Long itemId, String reviewer, String beforeJson,
            String afterJson, String note) {
        jdbc.sql("""
                INSERT INTO review_event (rule_set_id, action, review_item_id, reviewer, before, after, note)
                VALUES (:set, :action, :item, :reviewer, CAST(:before AS jsonb), CAST(:after AS jsonb), :note)""")
                .param("set", ruleSetId).param("action", action).param("item", itemId).param("reviewer", reviewer)
                .param("before", beforeJson).param("after", afterJson).param("note", note).update();
    }

    public record EventRow(long id, long ruleSetId, String action, Long reviewItemId, String reviewer, String note) {
    }

    public List<EventRow> events(long ruleSetId) {
        return jdbc.sql("""
                SELECT id, rule_set_id, action, review_item_id, reviewer, note FROM review_event
                WHERE rule_set_id = :set ORDER BY id""").param("set", ruleSetId).query(EventRow.class).list();
    }

    public record PublicSource(String ruleKey, String quote, String url, OffsetDateTime fetchedAt) {
    }

    /** Sources found in a document, with the document URL (quotes that were never found are left out). */
    public List<PublicSource> publicSources(long ruleSetId) {
        return jdbc.sql("""
                SELECT s.rule_key, s.quote, d.url, d.fetched_at FROM rule_source s
                JOIN source_document d ON d.id = s.source_document_id
                WHERE s.rule_set_id = :set ORDER BY s.id""").param("set", ruleSetId).query(PublicSource.class).list();
    }
}
