package com.pointproof.core.chat;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.catalog.PublicCardController;
import com.pointproof.core.catalog.PublicCardController.PublishedRules;
import com.pointproof.core.plan.AdvisorService;
import com.pointproof.core.plan.AdvisorService.Advice;
import com.pointproof.core.recommend.MerchantCategoriser;
import com.pointproof.core.recommend.RecommendService;
import com.pointproof.core.recommend.RecommendService.Ask;
import com.pointproof.core.recommend.RecommendService.CardOption;
import com.pointproof.core.recommend.RecommendService.Recommendation;
import com.pointproof.core.support.ApiException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * F6-S1: the chat agent's tools, one endpoint each, for the AI service only (service token). Every figure comes from
 * the same services the app's own screens use (best card F5, advisor F12, card rules F4); none of them calls a model.
 * The user id comes from core-api itself (it started the turn), never from the model.
 */
@RestController
public class AgentToolsController {

    private final AccountService accounts;
    private final JdbcClient jdbc;
    private final MerchantCategoriser categoriser;
    private final RecommendService recommend;
    private final PublicCardController cards;
    private final TermChunks terms;
    private final AdvisorService advisor;

    public AgentToolsController(AccountService accounts, JdbcClient jdbc, MerchantCategoriser categoriser,
            RecommendService recommend, PublicCardController cards, TermChunks terms, AdvisorService advisor) {
        this.accounts = accounts;
        this.jdbc = jdbc;
        this.categoriser = categoriser;
        this.recommend = recommend;
        this.cards = cards;
        this.terms = terms;
        this.advisor = advisor;
    }

    public record WalletCard(long walletCardId, String slug, String name, String issuer, String nickname,
            boolean rulesVerified, String preferredRedemption) {
    }

    @GetMapping("/internal/agent/users/{userId}/wallet")
    public List<WalletCard> wallet(@PathVariable long userId) {
        accounts.me(userId);
        return jdbc.sql("""
                SELECT w.id AS wallet_card_id, c.slug, c.name, c.issuer, w.nickname,
                       EXISTS (SELECT 1 FROM rule_set r WHERE r.card_id = c.id AND r.status = 'published')
                         AS rules_verified,
                       w.preferred_redemption
                FROM wallet_card w JOIN card c ON c.id = w.card_id WHERE w.user_id = :u ORDER BY w.created_at, w.id""")
                .param("u", userId).query(WalletCard.class).list();
    }

    public record ClassifyAsk(String merchant) {
    }

    public record Classified(String merchant, String merchantName, String category, String source) {
    }

    /** Dictionary and admin categories only: an unknown merchant comes back with category null, never a guess. */
    @PostMapping("/internal/agent/users/{userId}/classify")
    public Classified classify(@PathVariable long userId, @RequestBody ClassifyAsk body) {
        accounts.me(userId);
        if (body.merchant() == null || body.merchant().isBlank()) {
            throw ApiException.badRequest("merchant is required", List.of());
        }
        MerchantCategoriser.Result r = categoriser.categorise(body.merchant());
        return new Classified(body.merchant(), r.name(),
                r.category() == null ? null : r.category().name().toLowerCase(Locale.ROOT),
                r.source().name().toLowerCase(Locale.ROOT));
    }

    @PostMapping("/internal/agent/users/{userId}/recommend")
    public Recommendation recommend(@PathVariable long userId, @RequestBody Ask body) {
        return recommend.recommend(userId, body);
    }

    public record CalculateAsk(String cardSlug, String merchant, String category, BigDecimal amount, String channel,
            Boolean international, LocalDate date) {
    }

    public record Calculated(String merchantName, String category, BigDecimal amount, CardOption card) {
    }

    /** One wallet card's reward for a purchase, with the same counters as the best-card answer. */
    @PostMapping("/internal/agent/users/{userId}/calculate")
    public Calculated calculate(@PathVariable long userId, @RequestBody CalculateAsk body) {
        if (body.cardSlug() == null || body.cardSlug().isBlank()) {
            throw ApiException.badRequest("card_slug is required", List.of());
        }
        Recommendation r = recommend.recommend(userId, new Ask(body.merchant(), body.category(), body.amount(),
                body.channel(), body.international(), body.date()));
        if (r.needsCategory()) {
            throw ApiException.badRequest("PointProof does not know this merchant; give a category",
                    List.of("merchant: " + body.merchant()));
        }
        CardOption option = r.cards().stream().filter(o -> o.card().slug().equals(body.cardSlug())).findFirst()
                .orElseThrow(() -> ApiException.notFound(
                        "a verified card " + body.cardSlug() + " in this wallet"));
        return new Calculated(r.merchantName(), r.category(), r.amount(), option);
    }

    @GetMapping("/internal/agent/cards/{slug}/rules")
    public PublishedRules rules(@PathVariable String slug) {
        return cards.rules(slug);
    }

    @GetMapping("/internal/agent/terms")
    public List<TermChunks.Passage> searchTerms(@RequestParam String q,
            @RequestParam(name = "card", required = false) String card) {
        return terms.search(q, card == null || card.isBlank() ? null : card, 4);
    }

    @GetMapping("/internal/agent/users/{userId}/compare")
    public Advice compare(@PathVariable long userId) {
        return advisor.advise(userId);
    }
}
