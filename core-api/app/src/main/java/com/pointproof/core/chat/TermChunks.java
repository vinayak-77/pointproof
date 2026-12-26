package com.pointproof.core.chat;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F6-S3: card terms split into passages for {@code search_terms}. When a source document's normalised text is saved,
 * its passages replace those of older documents from the same card source, so search only ever sees the latest
 * wording. Search is Postgres full-text (English stemming, any word may match, ranked); see F6 D3 for why there is no
 * vector search yet.
 */
@Component
public class TermChunks {

    static final int TARGET = 700;
    static final int MAX = 1200;
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.+)$");
    private static final Pattern PAGE = Pattern.compile("^\\[page \\d+]$");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    private final JdbcClient jdbc;

    public TermChunks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Chunk(String section, String text) {
    }

    public record Passage(long id, String cardSlug, String cardName, String section, String text, String url,
            OffsetDateTime fetchedAt) {
    }

    /**
     * Splits text into passages of whole paragraphs, about {@link #TARGET} characters each and never more than
     * {@link #MAX}. A heading starts a new passage and names the section of the passages under it.
     */
    static List<Chunk> chunk(String text) {
        List<Chunk> out = new ArrayList<>();
        String section = null;
        StringBuilder current = new StringBuilder();
        for (String block : text.split("\\n\\s*\\n")) {
            String para = block.strip();
            if (para.isEmpty() || PAGE.matcher(para).matches()) {
                continue;
            }
            Matcher heading = HEADING.matcher(para.lines().findFirst().orElse(""));
            if (heading.matches()) {
                flush(out, section, current);
                section = heading.group(1).strip();
                para = para.lines().skip(1).reduce((a, b) -> a + "\n" + b).orElse("").strip();
                if (para.isEmpty()) {
                    continue;
                }
            }
            for (String piece : pieces(para)) {
                if (current.length() > 0 && current.length() + piece.length() + 2 > TARGET) {
                    flush(out, section, current);
                }
                if (current.length() > 0) {
                    current.append("\n\n");
                }
                current.append(piece);
            }
        }
        flush(out, section, current);
        return out;
    }

    /** A paragraph longer than MAX is cut at spaces. */
    private static List<String> pieces(String para) {
        List<String> out = new ArrayList<>();
        String rest = para;
        while (rest.length() > MAX) {
            int cut = rest.lastIndexOf(' ', MAX);
            if (cut <= 0) {
                cut = MAX;
            }
            out.add(rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        if (!rest.isEmpty()) {
            out.add(rest);
        }
        return out;
    }

    private static void flush(List<Chunk> out, String section, StringBuilder current) {
        if (current.length() > 0) {
            out.add(new Chunk(section, current.toString()));
            current.setLength(0);
        }
    }

    /** Replaces the passages of every document from the same card source with this document's. */
    @Transactional
    public int replace(long documentId, String text) {
        record Doc(long cardId, long cardSourceId) {
        }
        Doc doc = jdbc.sql("SELECT card_id, card_source_id FROM source_document WHERE id = :id").param("id", documentId)
                .query(Doc.class).single();
        jdbc.sql("""
                DELETE FROM term_chunk WHERE source_document_id IN
                  (SELECT id FROM source_document WHERE card_source_id = :s)""").param("s", doc.cardSourceId()).update();
        List<Chunk> chunks = chunk(text);
        for (int i = 0; i < chunks.size(); i++) {
            jdbc.sql("""
                    INSERT INTO term_chunk (card_id, source_document_id, position, section, text)
                    VALUES (:card, :doc, :pos, :section, :text)""")
                    .param("card", doc.cardId()).param("doc", documentId).param("pos", i)
                    .param("section", chunks.get(i).section()).param("text", chunks.get(i).text()).update();
        }
        return chunks.size();
    }

    /** The words of a question as an OR query: "lounge access" matches passages with either word, best first. */
    static String orQuery(String query) {
        Set<String> words = new LinkedHashSet<>();
        Matcher m = WORD.matcher(query.toLowerCase(Locale.ROOT));
        while (m.find() && words.size() < 12) {
            words.add(m.group());
        }
        return String.join(" | ", words);
    }

    public List<Passage> search(String query, String cardSlug, int limit) {
        String tsquery = orQuery(query == null ? "" : query);
        if (tsquery.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT t.id, c.slug AS card_slug, c.name AS card_name, t.section, t.text, d.url, d.fetched_at
                FROM term_chunk t JOIN card c ON c.id = t.card_id JOIN source_document d ON d.id = t.source_document_id
                WHERE t.search @@ to_tsquery('english', :q) AND (CAST(:slug AS text) IS NULL OR c.slug = :slug)
                ORDER BY ts_rank(t.search, to_tsquery('english', :q)) DESC, t.id
                LIMIT :limit""")
                .param("q", tsquery).param("slug", cardSlug).param("limit", limit).query(Passage.class).list();
    }
}
