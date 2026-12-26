package com.pointproof.core.beta;

import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.FixedWindowLimiter;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R1-S3: a short message from any page, from a signed-in user or a visitor. Stored with the page path only (never
 * the query string, which can carry search words); limited per user or per visitor per day, and for everyone.
 */
@Service
public class Feedback {

    static final int MAX_MESSAGE = 2000;
    static final int ALL_PER_DAY = 300;
    private static final Pattern PAGE = Pattern.compile("^/[A-Za-z0-9/_\\-.\\[\\]]{0,199}$");

    private final JdbcClient jdbc;
    private final FixedWindowLimiter limiter;
    private final BetaProperties properties;

    public Feedback(JdbcClient jdbc, FixedWindowLimiter limiter, BetaProperties properties) {
        this.jdbc = jdbc;
        this.limiter = limiter;
        this.properties = properties;
    }

    public record Item(long id, Long userId, String userEmail, String page, String message, String status,
            String closedBy, OffsetDateTime createdAt) {
    }

    /** {@code who} is "user:{id}" or "client:{address}"; it is hashed inside the limiter. */
    @Transactional
    public long create(Long userId, String who, String page, String message) {
        String m = message == null ? "" : message.strip();
        String p = page == null ? "" : page.strip();
        int q = p.indexOf('?');
        if (q >= 0) {
            p = p.substring(0, q);
        }
        if (m.isEmpty() || m.length() > MAX_MESSAGE) {
            throw ApiException.badRequest("message: 1 to " + MAX_MESSAGE + " characters", List.of("message"));
        }
        if (!PAGE.matcher(p).matches()) {
            throw ApiException.badRequest("page: a path on this site, like /wallet", List.of("page"));
        }
        limiter.hit("feedback", who, Duration.ofDays(1), properties.feedbackPerDay(),
                "you have sent a lot of feedback today, thank you; try again tomorrow");
        limiter.hit("feedback-all", "all", Duration.ofDays(1), ALL_PER_DAY, "feedback is full for today");
        return jdbc.sql("INSERT INTO feedback (user_id, page, message) VALUES (:u, :p, :m) RETURNING id")
                .param("u", userId).param("p", p).param("m", m).query(Long.class).single();
    }

    private static final String SELECT = """
            SELECT f.id, f.user_id, u.email AS user_email, f.page, f.message, f.status, f.closed_by, f.created_at
            FROM feedback f LEFT JOIN app_user u ON u.id = f.user_id
            """;

    public List<Item> list(String status) {
        String s = status == null || status.isBlank() ? "open" : status;
        if (!Set.of("open", "closed").contains(s)) {
            throw ApiException.badRequest("status: open or closed", List.of());
        }
        return jdbc.sql(SELECT + " WHERE f.status = :s ORDER BY f.created_at DESC, f.id DESC LIMIT 500")
                .param("s", s).query(Item.class).list();
    }

    @Transactional
    public Item close(long id, String reviewer) {
        jdbc.sql("UPDATE feedback SET status = 'closed', closed_by = :r WHERE id = :id AND status = 'open'")
                .param("id", id).param("r", reviewer).update();
        return jdbc.sql(SELECT + " WHERE f.id = :id").param("id", id).query(Item.class).optional()
                .orElseThrow(() -> ApiException.notFound("feedback"));
    }
}
