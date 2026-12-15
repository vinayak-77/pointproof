package com.pointproof.core.card;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CardRepository {

    private final JdbcClient jdbc;

    public CardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String slug, String issuer, String name, String network, String variant) {
        return jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network, variant) VALUES (:slug, :issuer, :name, :network, :variant)
                RETURNING id""")
                .param("slug", slug).param("issuer", issuer).param("name", name).param("network", network)
                .param("variant", variant)
                .query(Long.class).single();
    }

    public Optional<Card> find(long id) {
        return jdbc.sql("SELECT * FROM card WHERE id = :id").param("id", id).query(Card.class).optional();
    }

    public Optional<Card> findBySlug(String slug) {
        return jdbc.sql("SELECT * FROM card WHERE slug = :slug").param("slug", slug).query(Card.class).optional();
    }

    public boolean slugExists(String slug) {
        return jdbc.sql("SELECT count(*) FROM card WHERE slug = :slug").param("slug", slug).query(Long.class).single() > 0;
    }

    public List<Card> findAll() {
        return jdbc.sql("SELECT * FROM card ORDER BY name").query(Card.class).list();
    }

    public long insertSource(long cardId, String url, String kindHint) {
        return jdbc.sql("INSERT INTO card_source (card_id, url, kind_hint) VALUES (:card, :url, :kind) RETURNING id")
                .param("card", cardId).param("url", url).param("kind", kindHint)
                .query(Long.class).single();
    }

    public List<CardSource> activeSources(long cardId) {
        return jdbc.sql("SELECT * FROM card_source WHERE card_id = :card AND removed_at IS NULL ORDER BY id")
                .param("card", cardId).query(CardSource.class).list();
    }

    public Optional<CardSource> findSource(long id) {
        return jdbc.sql("SELECT * FROM card_source WHERE id = :id").param("id", id).query(CardSource.class).optional();
    }
}
