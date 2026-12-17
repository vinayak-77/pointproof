package com.pointproof.core.report;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.pipeline.RuleKeys;
import com.pointproof.core.review.ReviewItem;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Report a problem" on a public card page (F4-S2). A report is a {@code user_report} review item on the published
 * rule set, so it lands in the same review tooling and audit trail as everything else. Resolving it never edits the
 * published rules: a fix goes through a refresh or a new draft, as every rule change does.
 */
@Service
@EnableConfigurationProperties(ReportProperties.class)
public class ReportService {

    static final int MAX_NOTE = 500;

    private final CardRepository cards;
    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final ReportRateLimiter limiter;
    private final JdbcClient jdbc;
    private final Json json;

    public ReportService(CardRepository cards, RuleSetRepository ruleSets, ReviewRepository review,
            ReportRateLimiter limiter, JdbcClient jdbc, Json json) {
        this.cards = cards;
        this.ruleSets = ruleSets;
        this.review = review;
        this.limiter = limiter;
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Report(long id, String cardSlug, String cardName, int version, String ruleSetStatus,
            String ruleKey, String note, String status, String reviewer, OffsetDateTime createdAt,
            OffsetDateTime decidedAt) {
    }

    @Transactional
    public long create(String slug, String ruleKey, String note, String client) {
        Card card = cards.findBySlug(slug).orElseThrow(() -> ApiException.notFound("card"));
        RuleSetRow published = ruleSets.findPublished(card.id())
                .orElseThrow(() -> ApiException.notFound("published rules for " + slug));
        String text = note == null ? "" : note.strip();
        if (text.isEmpty() || text.length() > MAX_NOTE) {
            throw ApiException.badRequest("note must be 1 to " + MAX_NOTE + " characters", List.of("note"));
        }
        if (!RuleKeys.of(json.read(published.rules())).contains(ruleKey)) {
            throw ApiException.badRequest("no rule " + ruleKey + " on this card", List.of("rule_key"));
        }
        limiter.acquire(client);
        return review.insertItem(published.id(), ruleKey, ReviewItem.USER_REPORT, text);
    }

    public List<Report> list(String status) {
        return jdbc.sql("""
                SELECT i.id, c.slug AS card_slug, c.name AS card_name, r.version, r.status AS rule_set_status,
                       i.rule_key, i.detail AS note, i.status, i.reviewer, i.created_at, i.decided_at
                FROM review_item i JOIN rule_set r ON r.id = i.rule_set_id JOIN card c ON c.id = r.card_id
                WHERE i.issue = 'user_report' AND (:status = 'all' OR i.status = :status)
                ORDER BY i.created_at DESC, i.id DESC LIMIT 200""")
                .param("status", status).query(Report.class).list();
    }

    /** Accepted: the report was right and a fix is on its way. Dismissed: the published rule stands. */
    @Transactional
    public Report resolve(long id, boolean accepted, String reviewer, String note) {
        ReviewItem item = review.itemForUpdate(id)
                .filter(i -> ReviewItem.USER_REPORT.equals(i.issue()))
                .orElseThrow(() -> ApiException.notFound("report"));
        if (!item.open()) {
            throw ApiException.conflict("report " + id + " is already " + item.status());
        }
        review.decideItem(id, accepted ? "approved" : "rejected", reviewer);
        review.insertEvent(item.ruleSetId(), "resolve_report", id, reviewer, null, null,
                (accepted ? "accepted" : "dismissed") + (note == null || note.isBlank() ? "" : ": " + note.strip()));
        return list("all").stream().filter(r -> r.id() == id).findFirst().orElseThrow();
    }
}
