package com.pointproof.core.pipeline;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SourceDocumentRepository {

    private final JdbcClient jdbc;

    public SourceDocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long cardId, long cardSourceId, String url, String kind, String sha256, String objectKey) {
        return jdbc.sql("""
                INSERT INTO source_document (card_id, card_source_id, url, kind, sha256, object_key)
                VALUES (:card, :source, :url, :kind, :sha, :key) RETURNING id""")
                .param("card", cardId).param("source", cardSourceId).param("url", url).param("kind", kind)
                .param("sha", sha256).param("key", objectKey).query(Long.class).single();
    }

    public Optional<SourceDocument> find(long id) {
        return jdbc.sql("SELECT * FROM source_document WHERE id = :id").param("id", id)
                .query(SourceDocument.class).optional();
    }

    public Optional<SourceDocument> latestForSource(long cardSourceId) {
        return jdbc.sql("""
                SELECT * FROM source_document WHERE card_source_id = :source
                ORDER BY fetched_at DESC, id DESC LIMIT 1""")
                .param("source", cardSourceId).query(SourceDocument.class).optional();
    }

    /** The latest document of every active source of a card, in source order. */
    public List<SourceDocument> latestForCard(long cardId) {
        return jdbc.sql("""
                SELECT DISTINCT ON (d.card_source_id) d.* FROM source_document d
                JOIN card_source s ON s.id = d.card_source_id AND s.removed_at IS NULL
                WHERE d.card_id = :card
                ORDER BY d.card_source_id, d.fetched_at DESC, d.id DESC""")
                .param("card", cardId).query(SourceDocument.class).list();
    }

    public List<SourceDocument> findAll(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT * FROM source_document WHERE id IN (:ids) ORDER BY id")
                .param("ids", ids).query(SourceDocument.class).list();
    }

    public void saveNormalisedText(long id, String text) {
        jdbc.sql("UPDATE source_document SET normalised_text = :text, normalised_at = now() WHERE id = :id")
                .param("id", id).param("text", text).update();
    }
}
