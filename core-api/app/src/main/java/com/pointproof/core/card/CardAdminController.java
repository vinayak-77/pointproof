package com.pointproof.core.card;

import com.pointproof.core.card.CardRequests.CreateCard;
import com.pointproof.core.card.CardRequests.Created;
import com.pointproof.core.card.CardRequests.RefreshRequest;
import com.pointproof.core.card.CardRequests.RefreshStarted;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.core.support.ApiException;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/cards")
public class CardAdminController {

    private final RefreshService refreshService;
    private final CardRepository cards;
    private final RefreshRepository refreshes;
    private final RuleSetRepository ruleSets;

    public CardAdminController(RefreshService refreshService, CardRepository cards, RefreshRepository refreshes,
            RuleSetRepository ruleSets) {
        this.refreshService = refreshService;
        this.cards = cards;
        this.refreshes = refreshes;
        this.ruleSets = ruleSets;
    }

    public record CardSummary(Card card, Refresh latestRefresh, Integer publishedVersion, Long openDraftId) {
    }

    public record CardDetail(Card card, List<CardSource> sources, List<Refresh> refreshes, Integer publishedVersion,
            Long openDraftId) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@Valid @RequestBody CreateCard request) {
        return refreshService.createCard(request);
    }

    @PostMapping("/{id}/refresh")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RefreshStarted refresh(@PathVariable long id, @RequestBody(required = false) RefreshRequest request) {
        return refreshService.refresh(id, request == null ? null : request.requestedBy());
    }

    @GetMapping
    public List<CardSummary> list() {
        return cards.findAll().stream().map(card -> new CardSummary(card,
                refreshes.findByCard(card.id(), 1).stream().findFirst().orElse(null),
                ruleSets.findPublished(card.id()).map(RuleSetRow::version).orElse(null),
                ruleSets.findOpenDraft(card.id()).map(RuleSetRow::id).orElse(null))).toList();
    }

    @GetMapping("/{id}")
    public CardDetail get(@PathVariable long id) {
        Card card = cards.find(id).orElseThrow(() -> ApiException.notFound("card"));
        return new CardDetail(card, cards.activeSources(id), refreshes.findByCard(id, 20),
                ruleSets.findPublished(id).map(RuleSetRow::version).orElse(null),
                ruleSets.findOpenDraft(id).map(RuleSetRow::id).orElse(null));
    }
}
