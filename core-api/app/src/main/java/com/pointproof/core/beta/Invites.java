package com.pointproof.core.beta;

import com.pointproof.core.account.EmailCodes;
import com.pointproof.core.support.ApiException;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * R1-S2: the beta is invite-only. When {@code pointproof.beta.invite-only} is on, an address must be in the
 * {@code invite} table to get a sign-in code, sign in with Google or refresh a session. The refusal is the same
 * whether or not the address has an account, so it tells nobody who uses PointProof.
 */
@Service
@EnableConfigurationProperties(BetaProperties.class)
public class Invites {

    static final String CLOSED = "PointProof is invite-only for now.";

    private final JdbcClient jdbc;
    private final BetaProperties properties;

    public Invites(JdbcClient jdbc, BetaProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public record Invite(String email, String invitedBy, String note, OffsetDateTime createdAt) {
    }

    /** Throws 403 when the beta is invite-only and {@code email} (already normalised) is not invited. */
    public void check(String email) {
        if (properties.inviteOnly() && !invited(email)) {
            throw new ApiException(HttpStatus.FORBIDDEN, CLOSED, List.of());
        }
    }

    public boolean invited(String email) {
        return jdbc.sql("SELECT count(*) FROM invite WHERE email = :e").param("e", email).query(Long.class)
                .single() > 0;
    }

    public List<Invite> list() {
        return jdbc.sql("SELECT email, invited_by, note, created_at FROM invite ORDER BY created_at DESC, email")
                .query(Invite.class).list();
    }

    public Invite add(String email, String invitedBy, String note) {
        String e = EmailCodes.normalise(email);
        if (invitedBy == null || invitedBy.isBlank() || invitedBy.length() > 100) {
            throw ApiException.badRequest("invited_by: required, at most 100 characters", List.of("invited_by"));
        }
        if (note != null && note.length() > 200) {
            throw ApiException.badRequest("note: at most 200 characters", List.of("note"));
        }
        jdbc.sql("""
                INSERT INTO invite (email, invited_by, note) VALUES (:e, :by, :note)
                ON CONFLICT (email) DO UPDATE SET note = EXCLUDED.note""")
                .param("e", e).param("by", invitedBy.strip()).param("note", note).update();
        return jdbc.sql("SELECT email, invited_by, note, created_at FROM invite WHERE email = :e").param("e", e)
                .query(Invite.class).single();
    }

    /** Removing an invite also stops the address's sessions at their next refresh (at most the access token's life). */
    public void remove(String email) {
        int n = jdbc.sql("DELETE FROM invite WHERE email = :e").param("e", EmailCodes.normalise(email)).update();
        if (n == 0) {
            throw ApiException.notFound("invite");
        }
    }

    public boolean inviteOnly() {
        return properties.inviteOnly();
    }
}
