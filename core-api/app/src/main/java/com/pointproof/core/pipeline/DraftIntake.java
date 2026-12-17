package com.pointproof.core.pipeline;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.card.RefreshRepository;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Turns an extraction into a draft rule set version with its review queue (F2-S4). */
@Service
public class DraftIntake {

    private final CardRepository cards;
    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final RefreshRepository refreshes;
    private final DraftChecker checker;
    private final JdbcClient jdbc;
    private final Json json;

    public DraftIntake(CardRepository cards, RuleSetRepository ruleSets, ReviewRepository review,
            RefreshRepository refreshes, DraftChecker checker, JdbcClient jdbc, Json json) {
        this.cards = cards;
        this.ruleSets = ruleSets;
        this.review = review;
        this.refreshes = refreshes;
        this.checker = checker;
        this.jdbc = jdbc;
        this.json = json;
    }

    public record DraftRequest(Long jobId, long cardId, Long refreshId, JsonNode extraction, String model,
            String promptVersion) {
    }

    public record DraftResult(long ruleSetId, int version, String status) {
    }

    @Transactional
    public DraftResult accept(DraftRequest request) {
        Card card = cards.find(request.cardId()).orElseThrow(() -> ApiException.notFound("card"));
        // Lock the card row: versions are numbered one at a time even if two drafts arrive together.
        jdbc.sql("SELECT id FROM card WHERE id = :id FOR UPDATE").param("id", card.id()).query(Long.class).single();
        Optional<DraftResult> earlier = fromSameJob(request.jobId());
        if (earlier.isPresent()) {
            return earlier.get(); // a retried callback: the draft already exists
        }
        JsonNode extraction = request.extraction();
        if (extraction == null || !extraction.path("rule_set").isObject()) {
            throw ApiException.badRequest("extraction.rule_set is required", List.of());
        }
        int version = ruleSets.nextVersion(card.id());
        ObjectNode rules = (ObjectNode) extraction.get("rule_set").deepCopy();
        rules.put("card", card.slug());
        rules.put("version", version);
        String notStated = json.write(extraction.path("not_stated").isArray() ? extraction.get("not_stated") : null);
        int schemaVersion = rules.path("schema_version").asInt(0);

        DraftChecker.Outcome outcome = checker.check(card.id(), rules, citations(extraction.path("citations")));
        if (!outcome.valid()) {
            long id = ruleSets.insert(card.id(), version, "rejected_by_validation", rules.toString(), schemaVersion,
                    request.jobId(), json.write(outcome.errors()), notStated, request.model(),
                    request.promptVersion());
            if (request.refreshId() != null) {
                refreshes.updateStatus(request.refreshId(), "failed");
            }
            return new DraftResult(id, version, "rejected_by_validation");
        }
        long id = ruleSets.insert(card.id(), version, "in_review", rules.toString(), schemaVersion, request.jobId(),
                null, notStated, request.model(), request.promptVersion());
        for (DraftChecker.Source s : outcome.sources()) {
            review.insertSource(id, s.ruleKey(), s.documentId(), s.quote(), s.start(), s.end());
        }
        for (DraftChecker.Item item : outcome.items()) {
            review.insertItem(id, item.ruleKey(), item.issue(), item.detail());
        }
        if (request.refreshId() != null) {
            refreshes.updateStatus(request.refreshId(), "done");
        }
        return new DraftResult(id, version, "in_review");
    }

    static List<DraftChecker.Citation> citations(JsonNode node) {
        List<DraftChecker.Citation> out = new ArrayList<>();
        for (JsonNode c : node) {
            String key = c.path("rule_key").asString("");
            String quote = c.path("quote").asString("");
            if (!key.isBlank()) {
                out.add(new DraftChecker.Citation(key, quote));
            }
        }
        return out;
    }

    private Optional<DraftResult> fromSameJob(Long jobId) {
        if (jobId == null) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT id AS rule_set_id, version, status FROM rule_set WHERE created_from_job = :job")
                .param("job", jobId).query(DraftResult.class).optional();
    }
}
