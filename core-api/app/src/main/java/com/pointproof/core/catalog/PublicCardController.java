package com.pointproof.core.catalog;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Public, read-only: a card's published rules with the sentence each one comes from. F3 builds on it. */
@RestController
public class PublicCardController {

    private final CardRepository cards;
    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final Json json;

    public PublicCardController(CardRepository cards, RuleSetRepository ruleSets, ReviewRepository review,
            Json json) {
        this.cards = cards;
        this.ruleSets = ruleSets;
        this.review = review;
        this.json = json;
    }

    public record Source(String ruleKey, String quote, String url) {
    }

    public record PublishedRules(String card, String name, String issuer, int version, OffsetDateTime publishedAt,
            JsonNode rules, List<Source> sources) {
    }

    @GetMapping("/api/v1/cards/{slug}/rules")
    public PublishedRules rules(@PathVariable String slug) {
        Card card = cards.findBySlug(slug).orElseThrow(() -> ApiException.notFound("card"));
        RuleSetRow row = ruleSets.findPublished(card.id())
                .orElseThrow(() -> ApiException.notFound("published rules for " + slug));
        List<Source> sources = review.publicSources(row.id()).stream()
                .map(s -> new Source(s.ruleKey(), s.quote(), s.url())).toList();
        return new PublishedRules(card.slug(), card.name(), card.issuer(), row.version(), row.publishedAt(),
                json.read(row.rules()), sources);
    }
}
