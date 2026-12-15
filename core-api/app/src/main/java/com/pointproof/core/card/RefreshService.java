package com.pointproof.core.card;

import com.pointproof.core.card.CardRequests.CreateCard;
import com.pointproof.core.card.CardRequests.Created;
import com.pointproof.core.card.CardRequests.RefreshStarted;
import com.pointproof.core.job.Job;
import com.pointproof.core.job.JobQueue;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers cards and starts refreshes: one fetch job per source URL, all in one transaction (F2-S1). */
@Service
public class RefreshService {

    private final CardRepository cards;
    private final RefreshRepository refreshes;
    private final JobQueue queue;
    private final IssuerAllowList allowList;
    private final Json json;

    public RefreshService(CardRepository cards, RefreshRepository refreshes, JobQueue queue, IssuerAllowList allowList,
            Json json) {
        this.cards = cards;
        this.refreshes = refreshes;
        this.queue = queue;
        this.allowList = allowList;
        this.json = json;
    }

    @Transactional
    public Created createCard(CreateCard request) {
        List<String> rejected = request.urls().stream().map(CardRequests.SourceUrl::url)
                .filter(u -> !allowList.isAllowed(u)).toList();
        if (!rejected.isEmpty()) {
            throw ApiException.badRequest("URLs must be https on an allow-listed issuer domain", rejected);
        }
        long distinct = request.urls().stream().map(CardRequests.SourceUrl::url).distinct().count();
        if (distinct != request.urls().size()) {
            throw ApiException.badRequest("duplicate URL", List.of());
        }
        if (cards.slugExists(request.slug())) {
            throw ApiException.conflict("a card with slug " + request.slug() + " already exists");
        }
        long cardId = cards.insert(request.slug(), request.issuer(), request.name(), request.network(),
                request.variant());
        for (CardRequests.SourceUrl source : request.urls()) {
            cards.insertSource(cardId, source.url(), source.kindHint());
        }
        RefreshStarted started = startRefresh(cardId, by(request.requestedBy()));
        return new Created(cardId, started.refreshId(), started.jobIds());
    }

    @Transactional
    public RefreshStarted refresh(long cardId, String requestedBy) {
        cards.find(cardId).orElseThrow(() -> ApiException.notFound("card"));
        refreshes.findInProgress(cardId).ifPresent(r -> {
            throw ApiException.conflict("refresh " + r.id() + " is still " + r.status());
        });
        return startRefresh(cardId, by(requestedBy));
    }

    private RefreshStarted startRefresh(long cardId, String requestedBy) {
        List<CardSource> sources = cards.activeSources(cardId);
        if (sources.isEmpty()) {
            throw ApiException.badRequest("the card has no active source URLs", List.of());
        }
        long refreshId = refreshes.insert(cardId, requestedBy);
        List<Long> jobIds = new ArrayList<>();
        for (CardSource source : sources) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("card_id", cardId);
            payload.put("card_source_id", source.id());
            payload.put("url", source.url());
            payload.put("kind_hint", source.kindHint());
            payload.put("refresh_id", refreshId);
            jobIds.add(queue.enqueue(Job.FETCH, "fetch:" + refreshId + ":" + source.id(), json.write(payload),
                    refreshId));
        }
        return new RefreshStarted(refreshId, jobIds);
    }

    private static String by(String requestedBy) {
        return requestedBy == null || requestedBy.isBlank() ? "admin" : requestedBy;
    }
}
