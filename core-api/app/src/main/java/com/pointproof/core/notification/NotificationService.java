package com.pointproof.core.notification;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.support.ApiException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * The one way any feature tells a user something (F8-S1), and the user's inbox (F8-S2). Every read and change is
 * scoped by the user's id: another user's notification is "not found".
 */
@Service
public class NotificationService {

    public enum Type { DEVALUATION, EXPIRY, MILESTONE, RENEWAL_VERDICT, STATEMENT_READY }

    public static final int PAGE_SIZE = 20;

    private final JdbcClient jdbc;
    private final AccountService accounts;

    public NotificationService(JdbcClient jdbc, AccountService accounts) {
        this.jdbc = jdbc;
        this.accounts = accounts;
    }

    public record Notification(long id, String type, String title, String body, String link,
            OffsetDateTime createdAt, OffsetDateTime readAt) {
    }

    public record Page(List<Notification> items, int page, boolean hasMore, long unread) {
    }

    /**
     * Adds a notification unless this user already has one with the same dedupe key; returns whether it was added.
     *
     * @param link a path inside the app ("/cards/demo-bank-gold"), or null; never another site
     */
    public boolean notify(long userId, Type type, String title, String body, String link, String dedupeKey) {
        Objects.requireNonNull(type, "type");
        if (title == null || title.isBlank() || body == null || dedupeKey == null || dedupeKey.isBlank()) {
            throw new IllegalArgumentException("title, body and dedupe key are required");
        }
        if (link != null && !isAppPath(link)) {
            throw new IllegalArgumentException("link must be a path inside the app: " + link);
        }
        return jdbc.sql("""
                INSERT INTO notification (user_id, type, title, body, link, dedupe_key)
                VALUES (:u, :t, :title, :body, :link, :key) ON CONFLICT (user_id, dedupe_key) DO NOTHING""")
                .param("u", userId).param("t", type.name()).param("title", cut(title, 120))
                .param("body", cut(body, 1000)).param("link", link).param("key", dedupeKey).update() == 1;
    }

    /** "/x" but not "//host" or "/\host", which browsers treat as another site. */
    static boolean isAppPath(String link) {
        return link.length() > 1 && link.charAt(0) == '/' && link.charAt(1) != '/' && link.charAt(1) != '\\';
    }

    public Page page(long userId, int page) {
        accounts.me(userId);
        int p = Math.max(0, page);
        List<Notification> rows = jdbc.sql("""
                SELECT id, type, title, body, link, created_at, read_at FROM notification WHERE user_id = :u
                ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset""")
                .param("u", userId).param("limit", PAGE_SIZE + 1).param("offset", p * PAGE_SIZE)
                .query(Notification.class).list();
        boolean more = rows.size() > PAGE_SIZE;
        return new Page(more ? rows.subList(0, PAGE_SIZE) : rows, p, more, unread(userId));
    }

    public long unread(long userId) {
        return jdbc.sql("SELECT count(*) FROM notification WHERE user_id = :u AND read_at IS NULL")
                .param("u", userId).query(Long.class).single();
    }

    public Notification find(long userId, long id) {
        accounts.me(userId);
        return jdbc.sql("""
                SELECT id, type, title, body, link, created_at, read_at FROM notification
                WHERE id = :id AND user_id = :u""").param("id", id).param("u", userId).query(Notification.class)
                .optional().orElseThrow(() -> ApiException.notFound("notification"));
    }

    /** Marks one as read; reading it again keeps the first read time. */
    public Notification markRead(long userId, long id) {
        accounts.me(userId);
        int found = jdbc.sql("""
                UPDATE notification SET read_at = coalesce(read_at, now()) WHERE id = :id AND user_id = :u""")
                .param("id", id).param("u", userId).update();
        if (found == 0) {
            throw ApiException.notFound("notification");
        }
        return find(userId, id);
    }

    /** Returns how many were marked. */
    public int markAllRead(long userId) {
        accounts.me(userId);
        return jdbc.sql("UPDATE notification SET read_at = now() WHERE user_id = :u AND read_at IS NULL")
                .param("u", userId).update();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
