package com.pointproof.core.review;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.pipeline.DraftChecker;
import com.pointproof.core.pipeline.SourceDocument;
import com.pointproof.core.pipeline.SourceDocumentRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** The review queue (F2-S5): a person approves every rule of a draft, can fix it, and every action is recorded. */
@Service
public class ReviewService {

    static final List<String> CHECK_ISSUES =
            List.of(ReviewItem.QUOTE_MISMATCH, ReviewItem.MISSING_QUOTE, ReviewItem.LOW_CONFIDENCE);

    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final CardRepository cards;
    private final SourceDocumentRepository documents;
    private final DraftChecker checker;
    private final JdbcClient jdbc;
    private final Json json;

    public ReviewService(RuleSetRepository ruleSets, ReviewRepository review, CardRepository cards,
            SourceDocumentRepository documents, DraftChecker checker, JdbcClient jdbc, Json json) {
        this.ruleSets = ruleSets;
        this.review = review;
        this.cards = cards;
        this.documents = documents;
        this.checker = checker;
        this.jdbc = jdbc;
        this.json = json;
    }

    public record DraftSummary(long id, long cardId, String cardSlug, String cardName, int version, String status,
            int openItems, OffsetDateTime createdAt) {
    }

    public record DocumentView(long id, String url, String kind, OffsetDateTime fetchedAt, String normalisedText) {
    }

    public record DraftDetail(Card card, long id, int version, String status, JsonNode rules,
            JsonNode validationErrors, JsonNode notStated, String model, String promptVersion,
            List<ReviewItem> items, List<RuleSource> sources, List<DocumentView> documents) {
    }

    public List<DraftSummary> drafts() {
        return jdbc.sql("""
                SELECT r.id, r.card_id, c.slug AS card_slug, c.name AS card_name, r.version, r.status,
                       (SELECT count(*) FROM review_item i WHERE i.rule_set_id = r.id AND i.status = 'open')
                           AS open_items,
                       r.created_at
                FROM rule_set r JOIN card c ON c.id = r.card_id
                WHERE r.status IN ('in_review', 'rejected_by_validation')
                ORDER BY r.created_at DESC, r.id DESC""").query(DraftSummary.class).list();
    }

    public DraftDetail draft(long id) {
        RuleSetRow row = ruleSets.find(id).orElseThrow(() -> ApiException.notFound("draft"));
        Card card = cards.find(row.cardId()).orElseThrow();
        List<DocumentView> docs = documents.latestForCard(row.cardId()).stream()
                .map(d -> new DocumentView(d.id(), d.url(), d.kind(), d.fetchedAt(), d.normalisedText())).toList();
        List<Long> cited = review.sources(id).stream().map(RuleSource::sourceDocumentId).filter(Objects::nonNull)
                .filter(docId -> docs.stream().noneMatch(d -> d.id() == docId)).distinct().toList();
        List<DocumentView> all = new ArrayList<>(docs);
        for (SourceDocument d : documents.findAll(cited)) { // older documents a quote still points at
            all.add(new DocumentView(d.id(), d.url(), d.kind(), d.fetchedAt(), d.normalisedText()));
        }
        return new DraftDetail(card, row.id(), row.version(), row.status(), json.read(row.rules()),
                json.read(row.validationErrors()), json.read(row.notStated()), row.model(), row.promptVersion(),
                review.items(id), review.sources(id), all);
    }

    @Transactional
    public ReviewItem decide(long itemId, boolean approve, String reviewer, String note) {
        ReviewItem item = review.itemForUpdate(itemId).orElseThrow(() -> ApiException.notFound("review item"));
        RuleSetRow row = lockInReview(item.ruleSetId());
        if (!item.open()) {
            throw ApiException.conflict("item " + itemId + " is already " + item.status());
        }
        if (approve && ReviewItem.NEW_RULE.equals(item.issue())) {
            List<ReviewItem> blocking = review.items(row.id()).stream()
                    .filter(i -> i.open() && i.ruleKey().equals(item.ruleKey())
                            && (ReviewItem.QUOTE_MISMATCH.equals(i.issue())
                                    || ReviewItem.MISSING_QUOTE.equals(i.issue())))
                    .toList();
            if (!blocking.isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "fix or approve the quote problem of " + item.ruleKey() + " first",
                        blocking.stream().map(i -> i.issue() + " #" + i.id()).toList());
            }
        }
        String status = approve ? "approved" : "rejected";
        review.decideItem(itemId, status, reviewer);
        review.insertEvent(row.id(), approve ? "approve_item" : "reject_item", itemId, reviewer, null, null, note);
        return review.itemForUpdate(itemId).orElseThrow();
    }

    /**
     * Replaces the draft's rules (it is not published, so editing in place is allowed) and runs every check again.
     * Items of rules that changed reopen; decisions on unchanged rules stand.
     */
    @Transactional
    public DraftDetail edit(long id, String reviewer, JsonNode newRules, JsonNode citations, String note) {
        RuleSetRow row = lockInReview(id);
        Card card = cards.find(row.cardId()).orElseThrow();
        if (newRules == null || !newRules.isObject()) {
            throw ApiException.badRequest("rules must be a JSON object", List.of());
        }
        ObjectNode rules = (ObjectNode) newRules.deepCopy();
        rules.put("card", card.slug());
        rules.put("version", row.version());
        List<DraftChecker.Citation> cites = citations != null && citations.isArray()
                ? citations(citations)
                : review.sources(id).stream().map(s -> new DraftChecker.Citation(s.ruleKey(), s.quote())).toList();
        DraftChecker.Outcome outcome = checker.check(card.id(), rules, cites);
        if (!outcome.valid()) {
            throw ApiException.badRequest("edited rules are invalid", outcome.errors());
        }
        JsonNode before = json.read(row.rules());
        Set<String> changed = changedKeys(before, rules);

        ruleSets.updateRules(id, rules.toString());
        review.deleteSources(id);
        for (DraftChecker.Source s : outcome.sources()) {
            review.insertSource(id, s.ruleKey(), s.documentId(), s.quote(), s.start(), s.end());
        }
        List<ReviewItem> existing = review.items(id);
        review.deleteOpenItems(id, CHECK_ISSUES);
        for (DraftChecker.Item item : outcome.items()) {
            if (ReviewItem.NEW_RULE.equals(item.issue())) {
                if (changed.contains(item.ruleKey())) {
                    reopenOrInsertNewRule(id, existing, item.ruleKey());
                }
                continue;
            }
            boolean alreadyDecided = existing.stream().anyMatch(e -> !e.open()
                    && e.ruleKey().equals(item.ruleKey()) && e.issue().equals(item.issue())
                    && Objects.equals(e.detail(), item.detail()));
            if (changed.contains(item.ruleKey()) || !alreadyDecided) {
                review.insertItem(id, item.ruleKey(), item.issue(), item.detail());
            }
        }
        Set<String> keys = new HashSet<>(outcome.ruleKeys());
        jdbc.sql("""
                DELETE FROM review_item WHERE rule_set_id = :set AND status = 'open' AND issue = 'new_rule'
                AND rule_key NOT IN (:keys)""").param("set", id).param("keys", keys.isEmpty() ? List.of("") : keys)
                .update();
        review.insertEvent(id, "edit_rules", null, reviewer, row.rules(), rules.toString(), note);
        return draft(id);
    }

    @Transactional
    public void rejectDraft(long id, String reviewer, String note) {
        RuleSetRow row = lockInReview(id);
        ruleSets.updateStatus(row.id(), "rejected");
        review.insertEvent(row.id(), "reject_draft", null, reviewer, null, null, note);
    }

    private void reopenOrInsertNewRule(long id, List<ReviewItem> existing, String key) {
        var item = existing.stream().filter(e -> e.ruleKey().equals(key) && ReviewItem.NEW_RULE.equals(e.issue()))
                .findFirst();
        if (item.isEmpty()) {
            review.insertItem(id, key, ReviewItem.NEW_RULE, null);
        } else if (!item.get().open()) {
            review.reopenItem(item.get().id());
        }
    }

    RuleSetRow lockInReview(long id) {
        RuleSetRow row = ruleSets.findForUpdate(id).orElseThrow(() -> ApiException.notFound("draft"));
        if (!"in_review".equals(row.status())) {
            throw ApiException.conflict("draft " + id + " is " + row.status() + ", not in review");
        }
        return row;
    }

    /** Keys whose rule JSON differs between two versions, including added and removed keys. */
    static Set<String> changedKeys(JsonNode before, JsonNode after) {
        Map<String, JsonNode> a = byKey(before);
        Map<String, JsonNode> b = byKey(after);
        Set<String> changed = new HashSet<>();
        for (String key : a.keySet()) {
            if (!a.get(key).equals(b.get(key))) {
                changed.add(key);
            }
        }
        for (String key : b.keySet()) {
            if (!a.containsKey(key)) {
                changed.add(key);
            }
        }
        // Card-level fields every rule depends on: a change there reopens everything.
        for (String field : List.of("reward_unit", "currency", "schema_version")) {
            if (!Objects.equals(before.get(field), after.get(field))) {
                changed.addAll(a.keySet());
                changed.addAll(b.keySet());
            }
        }
        return changed;
    }

    private static Map<String, JsonNode> byKey(JsonNode rules) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        out.put(rules.path("earn").path("key").asString(""), rules.path("earn"));
        for (String list : List.of("accelerators", "caps", "exclusions", "milestones", "redemption",
                "not_modelled")) {
            for (JsonNode item : rules.path(list)) {
                out.put(item.path("key").asString(""), item);
            }
        }
        if (rules.has("fees")) {
            out.put(rules.path("fees").path("key").asString(""), rules.path("fees"));
        }
        out.remove("");
        return out;
    }

    private static List<DraftChecker.Citation> citations(JsonNode node) {
        List<DraftChecker.Citation> out = new ArrayList<>();
        for (JsonNode c : node) {
            out.add(new DraftChecker.Citation(c.path("rule_key").asString(""), c.path("quote").asString("")));
        }
        return out;
    }
}
