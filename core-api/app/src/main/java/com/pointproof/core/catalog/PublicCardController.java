package com.pointproof.core.catalog;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.catalog.CatalogRepository.CatalogCard;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.ReviewRepository.PublicSource;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Public, read-only: the card catalogue and each card's published rules with the sentence each one comes from
 * (F4). No numbers are computed here; the rules are shown as the bank states them.
 */
@RestController
public class PublicCardController {

    private final CardRepository cards;
    private final CatalogRepository catalog;
    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final Json json;

    public PublicCardController(CardRepository cards, CatalogRepository catalog, RuleSetRepository ruleSets,
            ReviewRepository review, Json json) {
        this.cards = cards;
        this.catalog = catalog;
        this.ruleSets = ruleSets;
        this.review = review;
        this.json = json;
    }

    public record Source(String ruleKey, String quote, String url, OffsetDateTime fetchedAt) {
    }

    public record PublishedRules(String card, String name, String issuer, int version, OffsetDateTime publishedAt,
            JsonNode rules, List<Source> sources) {
    }

    public record Published(int version, OffsetDateTime publishedAt, JsonNode rules, List<Source> sources) {
    }

    /** A card page: {@code published} is null while no rule set has been verified and published. */
    public record CardPage(CatalogCard card, Published published) {
    }

    @GetMapping("/api/v1/cards")
    public List<CatalogCard> list(@RequestParam(required = false) String q) {
        return catalog.search(q);
    }

    @GetMapping("/api/v1/cards/{slug}")
    public CardPage page(@PathVariable String slug) {
        CatalogCard card = catalog.find(slug).orElseThrow(() -> ApiException.notFound("card"));
        Card stored = cards.findBySlug(slug).orElseThrow();
        Published published = ruleSets.findPublished(stored.id())
                .map(row -> new Published(row.version(), row.publishedAt(), json.read(row.rules()), sources(row)))
                .orElse(null);
        return new CardPage(card, published);
    }

    @GetMapping("/api/v1/cards/{slug}/rules")
    public PublishedRules rules(@PathVariable String slug) {
        Card card = cards.findBySlug(slug).orElseThrow(() -> ApiException.notFound("card"));
        RuleSetRow row = ruleSets.findPublished(card.id())
                .orElseThrow(() -> ApiException.notFound("published rules for " + slug));
        return new PublishedRules(card.slug(), card.name(), card.issuer(), row.version(), row.publishedAt(),
                json.read(row.rules()), sources(row));
    }

    private List<Source> sources(RuleSetRow row) {
        return review.publicSources(row.id()).stream()
                .map((PublicSource s) -> new Source(s.ruleKey(), s.quote(), s.url(), s.fetchedAt())).toList();
    }
}
