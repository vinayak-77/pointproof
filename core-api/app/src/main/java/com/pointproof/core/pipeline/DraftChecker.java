package com.pointproof.core.pipeline;

import com.pointproof.core.review.ReviewItem;
import com.pointproof.engine.InvalidRuleSetException;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The checks every draft goes through (F2-S4), on arrival from extraction and again after a reviewer edits it:
 * schema and cross-field validation, the quote check against the documents the model read, and sanity checks.
 * It decides what to store; callers persist it.
 */
@Component
public class DraftChecker {

    private final RuleSetParser parser = new RuleSetParser();
    private final SourceDocumentRepository documents;

    public DraftChecker(SourceDocumentRepository documents) {
        this.documents = documents;
    }

    public record Citation(String ruleKey, String quote) {
    }

    public record Source(String ruleKey, Long documentId, String quote, Integer start, Integer end) {
    }

    public record Item(String ruleKey, String issue, String detail) {
    }

    /** errors is non-empty when the rules are invalid; then sources and items are empty. */
    public record Outcome(List<String> errors, RuleSet rules, List<String> ruleKeys, List<Source> sources,
            List<Item> items) {

        public boolean valid() {
            return errors.isEmpty();
        }
    }

    public Outcome check(long cardId, JsonNode rulesJson, List<Citation> citations) {
        RuleSet rules;
        try {
            rules = parser.parse(rulesJson.toString());
        } catch (InvalidRuleSetException e) {
            return new Outcome(e.errors(), null, List.of(), List.of(), List.of());
        }
        List<String> keys = RuleKeys.of(rulesJson);
        List<SourceDocument> docs = documents.latestForCard(cardId).stream()
                .filter(d -> d.normalisedText() != null).toList();
        List<Source> sources = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        Set<String> cited = new HashSet<>();

        for (Citation c : citations) {
            if (!keys.contains(c.ruleKey())) {
                items.add(new Item(c.ruleKey(), ReviewItem.LOW_CONFIDENCE, "citation for unknown rule"));
                continue;
            }
            cited.add(c.ruleKey());
            Optional<Source> found = locate(docs, c);
            if (found.isPresent()) {
                sources.add(found.get());
            } else {
                sources.add(new Source(c.ruleKey(), null, c.quote(), null, null));
                items.add(new Item(c.ruleKey(), ReviewItem.QUOTE_MISMATCH, "Quote not found in the documents"));
            }
        }
        for (String key : keys) {
            items.add(new Item(key, ReviewItem.NEW_RULE, null));
            if (!cited.contains(key)) {
                items.add(new Item(key, ReviewItem.MISSING_QUOTE, "No quote supports this rule"));
            }
        }
        List<String> texts = docs.stream().map(SourceDocument::normalisedText).toList();
        for (SanityChecker.Issue issue : SanityChecker.check(rules, texts)) {
            items.add(new Item(issue.ruleKey(), ReviewItem.LOW_CONFIDENCE, issue.detail()));
        }
        return new Outcome(List.of(), rules, keys, sources, items);
    }

    private static Optional<Source> locate(List<SourceDocument> docs, Citation c) {
        for (SourceDocument d : docs) {
            Optional<QuoteMatcher.Span> span = QuoteMatcher.find(d.normalisedText(), c.quote());
            if (span.isPresent()) {
                return Optional.of(new Source(c.ruleKey(), d.id(), c.quote(), span.get().start(), span.get().end()));
            }
        }
        return Optional.empty();
    }
}
