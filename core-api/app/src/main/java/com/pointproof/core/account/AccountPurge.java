package com.pointproof.core.account;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.pointproof.core.support.Json;

/**
 * Hard-deletes accounts soft-deleted more than {@code deletionGraceDays} ago (F3-S4): notifications, points lots, spends, wallet cards, refresh tokens,
 * sign-in codes and the account row, then writes one {@code account_deletion_log} row per account (no email).
 * Later features add their tables here. Statements (F7) cascade to their transactions; their PDFs are already
 * gone (deleted after parsing, and by the store's one-day expiry).
 */
@Component
public class AccountPurge {

    private static final Logger log = LoggerFactory.getLogger(AccountPurge.class);

    private final JdbcClient jdbc;
    private final AuthProperties properties;
    private final Clock clock;
    private final Json json;

    public AccountPurge(JdbcClient jdbc, AuthProperties properties, Clock clock, Json json) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
        this.json = json;
    }

    record Due(long id, String email, OffsetDateTime deletedAt) {
    }

    /** Returns how many accounts were removed. */
    @Transactional
    public int purgeDue() {
        OffsetDateTime cutoff = clock.instant().atOffset(ZoneOffset.UTC).minusDays(properties.deletionGraceDays());
        List<Due> due = jdbc.sql("""
                SELECT id, email, deleted_at FROM app_user WHERE deleted_at IS NOT NULL AND deleted_at <= :c
                FOR UPDATE SKIP LOCKED""").param("c", cutoff).query(Due.class).list();
        for (Due user : due) {
            Map<String, Integer> rows = new LinkedHashMap<>();
            rows.put("chat_message", delete("""
                    DELETE FROM chat_message WHERE conversation_id IN
                      (SELECT id FROM chat_conversation WHERE user_id = :id)""", user.id()));
            rows.put("chat_conversation", delete("DELETE FROM chat_conversation WHERE user_id = :id", user.id()));
            rows.put("notification", delete("DELETE FROM notification WHERE user_id = :id", user.id()));
            rows.put("feedback", delete("DELETE FROM feedback WHERE user_id = :id", user.id()));
            rows.put("invite", jdbc.sql("DELETE FROM invite WHERE email = :e").param("e", user.email()).update());
            rows.put("change_impact", delete("DELETE FROM change_impact WHERE user_id = :id", user.id()));
            rows.put("statement", delete("DELETE FROM statement WHERE user_id = :id", user.id()));
            rows.put("spend_profile", delete("DELETE FROM spend_profile WHERE user_id = :id", user.id()));
            rows.put("points_lot", delete("DELETE FROM points_lot WHERE user_id = :id", user.id()));
            rows.put("spend", delete("DELETE FROM spend WHERE user_id = :id", user.id()));
            rows.put("wallet_card", delete("DELETE FROM wallet_card WHERE user_id = :id", user.id()));
            rows.put("refresh_token", delete("DELETE FROM refresh_token WHERE user_id = :id", user.id()));
            rows.put("email_code", jdbc.sql("DELETE FROM email_code WHERE email = :e").param("e", user.email())
                    .update());
            rows.put("app_user", delete("DELETE FROM app_user WHERE id = :id", user.id()));
            jdbc.sql("""
                    INSERT INTO account_deletion_log (user_id, requested_at, rows_deleted)
                    VALUES (:id, :r, CAST(:rows AS jsonb))""").param("id", user.id()).param("r", user.deletedAt())
                    .param("rows", json.write(rows)).update();
            log.info("account {} purged (deletion asked {}): {}", user.id(), user.deletedAt(), rows);
        }
        return due.size();
    }

    private int delete(String sql, long id) {
        return jdbc.sql(sql).param("id", id).update();
    }
}
