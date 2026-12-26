package com.pointproof.core.review;

import com.pointproof.core.radar.ChangeDetection;
import com.pointproof.core.radar.RulesPublished;
import com.pointproof.core.review.GoldenExampleService.PurchaseInput;
import com.pointproof.core.review.GoldenExampleService.StateInput;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import com.pointproof.engine.ExplanationStep;
import com.pointproof.engine.InvalidRuleSetException;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishing a reviewed draft (F2-S6). Every review item must be decided and every golden example must give the
 * expected reward through the real engine; only then does the draft become the card's one published version.
 */
@Service
public class PublishService {

    static final int MIN_GOLDEN_EXAMPLES = 3;

    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final GoldenExampleService golden;
    private final Json json;
    private final ChangeDetection changes;
    private final ApplicationEventPublisher events;
    private final RuleSetParser parser = new RuleSetParser();
    private final RewardsEngine engine = new RewardsEngine();

    public PublishService(RuleSetRepository ruleSets, ReviewRepository review, GoldenExampleService golden,
            Json json, ChangeDetection changes, ApplicationEventPublisher events) {
        this.changes = changes;
        this.events = events;
        this.ruleSets = ruleSets;
        this.review = review;
        this.golden = golden;
        this.json = json;
    }

    public record Failure(String name, long expected, long actual, List<String> explanation) {
    }

    @Transactional
    public void publish(long id, String reviewer) {
        RuleSetRow row = ruleSets.findForUpdate(id).orElseThrow(() -> ApiException.notFound("draft"));
        if (!"in_review".equals(row.status())) {
            throw ApiException.conflict("draft " + id + " is " + row.status() + ", not in review");
        }
        List<Long> open = review.items(id).stream().filter(ReviewItem::open).map(ReviewItem::id).toList();
        if (!open.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "review items are still open",
                    open.stream().map(String::valueOf).toList(), Map.of("open_item_ids", open));
        }
        Optional<RuleSetRow> current = ruleSets.findPublished(row.cardId());
        if (current.isPresent() && current.get().version() > row.version()) {
            throw ApiException.conflict("version " + current.get().version()
                    + " is already published; an older draft cannot replace it");
        }
        List<GoldenExample> examples = golden.rows(row.cardId());
        if (examples.size() < MIN_GOLDEN_EXAMPLES) {
            throw ApiException.conflict("the card needs at least " + MIN_GOLDEN_EXAMPLES
                    + " golden examples before publishing; it has " + examples.size());
        }
        RuleSet rules;
        try {
            rules = parser.parse(row.rules());
        } catch (InvalidRuleSetException e) {
            throw ApiException.badRequest("stored rules are invalid", e.errors());
        }
        List<Failure> failures = new ArrayList<>();
        for (GoldenExample g : examples) {
            RewardResult result = engine.evaluate(rules,
                    GoldenExampleService.purchase(json.read(g.purchase(), PurchaseInput.class)),
                    GoldenExampleService.state(json.read(g.state(), StateInput.class)));
            if (result.earned() != g.expectedUnits()) {
                failures.add(new Failure(g.name(), g.expectedUnits(), result.earned(),
                        result.explanation().stream().map(PublishService::describe).toList()));
            }
        }
        if (!failures.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "golden examples failed",
                    failures.stream().map(Failure::name).toList(), Map.of("failures", failures));
        }
        try {
            ruleSets.supersedePublished(row.cardId());
            ruleSets.markPublished(id, reviewer);
        } catch (DuplicateKeyException e) {
            // Another draft of this card was published at the same moment; the partial unique index kept one.
            throw ApiException.conflict("another version of this card was published at the same time");
        }
        review.insertEvent(id, "publish", null, reviewer, null, null, null);
        // F9: the card's open term changes join this version's history; holders' impact runs after commit.
        changes.linkOpen(row.cardId(), id);
        events.publishEvent(new RulesPublished(row.cardId(), current.map(RuleSetRow::id).orElse(null), id));
    }

    private static String describe(ExplanationStep step) {
        return step.ruleKey() + ": " + step.description() + " (" + (step.delta() >= 0 ? "+" : "") + step.delta()
                + ")";
    }
}
