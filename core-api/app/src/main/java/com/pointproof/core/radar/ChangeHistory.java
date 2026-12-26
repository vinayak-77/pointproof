package com.pointproof.core.radar;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.RuleSource;
import com.pointproof.core.support.ApiException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * F9-S4: the public, dated history of a card's terms. One entry per version that was ever published, newest first,
 * with the types and summaries of the changes that led to it and, per rule, the bank's old and new sentence.
 */
@RestController
public class ChangeHistory {

    private final JdbcClient jdbc;
    private final CardRepository cards;
    private final ReviewRepository review;
    private final ChangeDetection changes;

    public ChangeHistory(JdbcClient jdbc, CardRepository cards, ReviewRepository review, ChangeDetection changes) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.review = review;
        this.changes = changes;
    }

    /** {@code change} is added, removed or changed; a quote is null on the side where the rule did not exist. */
    public record RuleChange(String ruleKey, String change, String oldQuote, String newQuote) {
    }

    public record Version(int version, OffsetDateTime publishedAt, boolean current, List<String> changeTypes,
            List<String> summaries, List<RuleChange> rules) {
    }

    public record History(String slug, String name, String issuer, List<Version> versions) {
    }

    private record Row(long id, int version, String status, OffsetDateTime publishedAt) {
    }

    @GetMapping("/api/v1/cards/{slug}/changes")
    public History history(@PathVariable String slug) {
        Card card = cards.findBySlug(slug).orElseThrow(() -> ApiException.notFound("card"));
        List<Row> rows = jdbc.sql("""
                SELECT id, version, status, published_at FROM rule_set
                WHERE card_id = :c AND status IN ('published', 'superseded') AND published_at IS NOT NULL
                ORDER BY version""").param("c", card.id()).query(Row.class).list();
        List<Version> out = new ArrayList<>();
        Map<String, String> before = Map.of();
        for (Row r : rows) {
            Map<String, String> now = quotes(r.id());
            List<RuleChange> rules = out.isEmpty() ? List.of() : compare(before, now);
            Set<String> types = new TreeSet<>();
            Set<String> summaries = new LinkedHashSet<>();
            for (ChangeDetection.Change c : changes.forRuleSet(r.id())) {
                types.add(c.changeType());
                if (!"cosmetic".equals(c.changeType()) && c.summary() != null && !c.summary().isBlank()) {
                    summaries.add(c.summary().strip());
                }
            }
            out.add(new Version(r.version(), r.publishedAt(), "published".equals(r.status()), List.copyOf(types),
                    List.copyOf(summaries), rules));
            before = now;
        }
        return new History(card.slug(), card.name(), card.issuer(), out.reversed());
    }

    /** One quote per rule key (the first, in citation order). */
    private Map<String, String> quotes(long ruleSetId) {
        Map<String, String> out = new LinkedHashMap<>();
        for (RuleSource s : review.sources(ruleSetId)) {
            out.putIfAbsent(s.ruleKey(), s.quote());
        }
        return out;
    }

    static List<RuleChange> compare(Map<String, String> before, Map<String, String> after) {
        List<RuleChange> out = new ArrayList<>();
        for (var e : after.entrySet()) {
            String old = before.get(e.getKey());
            if (old == null) {
                out.add(new RuleChange(e.getKey(), "added", null, e.getValue()));
            } else if (!normal(old).equals(normal(e.getValue()))) {
                out.add(new RuleChange(e.getKey(), "changed", old, e.getValue()));
            }
        }
        for (var e : before.entrySet()) {
            if (!after.containsKey(e.getKey())) {
                out.add(new RuleChange(e.getKey(), "removed", e.getValue(), null));
            }
        }
        return out;
    }

    private static String normal(String s) {
        return s.strip().replaceAll("\\s+", " ");
    }
}
