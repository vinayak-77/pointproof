package com.pointproof.core.radar;

import com.pointproof.core.job.Job;
import com.pointproof.core.job.JobQueue;
import com.pointproof.core.pipeline.SourceDocument;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * F9-S2: when a source's new text is saved and the previous version's text is known, a {@code terms.diff} job is
 * queued. The AI service diffs the two texts by section, labels each changed passage and sends them back here. An
 * admin closes cosmetic ones; the rest are linked to the next published version of the card (F9-S4).
 */
@Service
public class ChangeDetection {

    static final Set<String> TYPES = Set.of("earn_rate", "cap", "exclusion", "fee", "milestone", "redemption",
            "cosmetic", "unclassified");
    static final int MAX_CHANGES = 200;
    static final int MAX_TEXT = 4000;

    private final JdbcClient jdbc;
    private final JobQueue queue;
    private final Json json;

    public ChangeDetection(JdbcClient jdbc, JobQueue queue, Json json) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.json = json;
    }

    /** Queues the diff of {@code doc} against the previous document of the same source, once. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void queueDiff(SourceDocument doc) {
        var previous = jdbc.sql("""
                SELECT id FROM source_document
                WHERE card_source_id = :s AND id < :id AND sha256 <> :sha AND normalised_text IS NOT NULL
                ORDER BY fetched_at DESC, id DESC LIMIT 1""")
                .param("s", doc.cardSourceId()).param("id", doc.id()).param("sha", doc.sha256())
                .query(Long.class).optional();
        if (previous.isEmpty()) {
            return; // the first version of this document: nothing to compare with
        }
        String key = "diff:" + previous.get() + ":" + doc.id();
        if (queue.existing(key).isPresent()) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("card_id", doc.cardId());
        payload.put("source_document_id", doc.id());
        payload.put("previous_document_id", previous.get());
        queue.enqueue(Job.DIFF, key, json.write(payload), null);
    }

    public record Passage(String section, String oldText, String newText, String changeType, String summary) {
    }

    public record Changes(Long jobId, Long sourceDocumentId, Long previousDocumentId, String model,
            List<Passage> changes) {
    }

    /** Stores the AI service's passages. Sending the same document again changes nothing. */
    @Transactional
    public Map<String, Object> store(Changes body) {
        List<String> problems = validate(body);
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("these changes are not valid", problems);
        }
        long cardId = jdbc.sql("""
                SELECT d.card_id FROM source_document d JOIN source_document p ON p.id = :p AND p.card_id = d.card_id
                WHERE d.id = :d""").param("d", body.sourceDocumentId()).param("p", body.previousDocumentId())
                .query(Long.class).optional()
                .orElseThrow(() -> ApiException.badRequest("unknown documents", List.of("source_document_id")));
        int stored = 0;
        for (int i = 0; i < body.changes().size(); i++) {
            Passage p = body.changes().get(i);
            stored += jdbc.sql("""
                    INSERT INTO term_change (card_id, source_document_id, previous_document_id, job_id, ord, section,
                        old_text, new_text, change_type, summary, model)
                    VALUES (:c, :d, :p, :j, :o, :sec, :old, :new, :t, :sum, :m)
                    ON CONFLICT (source_document_id, ord) DO NOTHING""")
                    .param("c", cardId).param("d", body.sourceDocumentId()).param("p", body.previousDocumentId())
                    .param("j", body.jobId()).param("o", i + 1).param("sec", cut(p.section(), 200))
                    .param("old", cut(p.oldText(), MAX_TEXT)).param("new", cut(p.newText(), MAX_TEXT))
                    .param("t", p.changeType()).param("sum", cut(p.summary(), 300)).param("m", cut(body.model(), 60))
                    .update();
        }
        return Map.of("card_id", cardId, "stored", stored, "received", body.changes().size());
    }

    static List<String> validate(Changes body) {
        List<String> problems = new ArrayList<>();
        if (body == null || body.sourceDocumentId() == null || body.previousDocumentId() == null) {
            return List.of("source_document_id and previous_document_id: required");
        }
        if (body.changes() == null) {
            return List.of("changes: required (empty when nothing changed)");
        }
        if (body.changes().size() > MAX_CHANGES) {
            problems.add("changes: at most " + MAX_CHANGES);
        }
        for (int i = 0; i < body.changes().size() && problems.size() < 20; i++) {
            Passage p = body.changes().get(i);
            if (p == null || (blank(p.oldText()) && blank(p.newText()))) {
                problems.add("changes[" + i + "]: old_text or new_text required");
            } else if (!TYPES.contains(p.changeType())) {
                problems.add("changes[" + i + "].change_type: one of " + String.join(", ", TYPES.stream().sorted()
                        .toList()));
            }
        }
        return problems;
    }

    public record Change(long id, long cardId, String cardSlug, String cardName, String section, String oldText,
            String newText, String changeType, String summary, String model, String status, String closedBy,
            Long ruleSetId, OffsetDateTime createdAt) {
    }

    private static final String SELECT = """
            SELECT t.id, t.card_id, c.slug AS card_slug, c.name AS card_name, t.section, t.old_text, t.new_text,
                   t.change_type, t.summary, t.model, t.status, t.closed_by, t.rule_set_id, t.created_at
            FROM term_change t JOIN card c ON c.id = t.card_id
            """;

    public List<Change> list(String status) {
        String s = status == null || status.isBlank() ? "open" : status;
        if (!Set.of("open", "closed", "published").contains(s)) {
            throw ApiException.badRequest("status: open, closed or published", List.of());
        }
        return jdbc.sql(SELECT + " WHERE t.status = :s ORDER BY t.created_at DESC, t.id LIMIT 500").param("s", s)
                .query(Change.class).list();
    }

    /** An admin closes a passage that changes nothing that matters (usually a cosmetic one). */
    @Transactional
    public Change close(long id, String reviewer) {
        int n = jdbc.sql("UPDATE term_change SET status = 'closed', closed_by = :r WHERE id = :id AND status = 'open'")
                .param("id", id).param("r", reviewer).update();
        Change c = jdbc.sql(SELECT + " WHERE t.id = :id").param("id", id).query(Change.class).optional()
                .orElseThrow(() -> ApiException.notFound("change"));
        if (n == 0 && !"closed".equals(c.status())) {
            throw ApiException.conflict("change " + id + " is " + c.status());
        }
        return c;
    }

    /** On publish: the card's open passages become part of the new version's history. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int linkOpen(long cardId, long ruleSetId) {
        return jdbc.sql("""
                UPDATE term_change SET status = 'published', rule_set_id = :r WHERE card_id = :c AND status = 'open'""")
                .param("c", cardId).param("r", ruleSetId).update();
    }

    public List<Change> forRuleSet(long ruleSetId) {
        return jdbc.sql(SELECT + " WHERE t.rule_set_id = :r ORDER BY t.source_document_id, t.id")
                .param("r", ruleSetId).query(Change.class).list();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
