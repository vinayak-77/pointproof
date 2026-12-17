package com.pointproof.core.catalog;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Read-only queries for the public catalogue and card pages (F4). */
@Repository
public class CatalogRepository {

    private final JdbcClient jdbc;

    public CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record CatalogCard(String slug, String name, String issuer, String network, String variant,
            Integer publishedVersion, OffsetDateTime publishedAt, OffsetDateTime lastCheckedAt) {
    }

    private static final String SELECT = """
            SELECT c.slug, c.name, c.issuer, c.network, c.variant,
                   r.version AS published_version, r.published_at,
                   (SELECT max(f.finished_at) FROM refresh f
                    WHERE f.card_id = c.id AND f.status IN ('unchanged', 'done')) AS last_checked_at
            FROM card c LEFT JOIN rule_set r ON r.card_id = c.id AND r.status = 'published'
            WHERE c.status = 'active'
            """;

    /**
     * Active cards, optionally filtered by words that must each appear in the issuer or name (case ignored).
     * Published cards first, then by issuer and name.
     */
    public List<CatalogCard> search(String query) {
        List<String> words = query == null ? List.of()
                : List.of(query.toLowerCase().trim().split("\\s+")).stream().filter(w -> !w.isBlank()).limit(5)
                        .toList();
        StringBuilder sql = new StringBuilder(SELECT);
        for (int i = 0; i < words.size(); i++) {
            sql.append(" AND lower(c.issuer || ' ' || c.name) LIKE :w").append(i).append(" ESCAPE '\\'");
        }
        sql.append(" ORDER BY (r.version IS NULL), c.issuer, c.name LIMIT 100");
        var statement = jdbc.sql(sql.toString());
        for (int i = 0; i < words.size(); i++) {
            statement = statement.param("w" + i, "%" + escapeLike(words.get(i)) + "%");
        }
        return statement.query(CatalogCard.class).list();
    }

    public Optional<CatalogCard> find(String slug) {
        return jdbc.sql(SELECT + " AND c.slug = :slug").param("slug", slug).query(CatalogCard.class).optional();
    }

    static String escapeLike(String word) {
        return word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
