package com.pointproof.core.account;

import com.pointproof.core.support.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opaque refresh tokens with rotation (F3 D3). Each sign-in starts a family; every refresh marks the presented token
 * used and issues the next one in the same family. A used token presented again after the grace period means it was
 * copied: the whole family is revoked and both holders must sign in again.
 */
@Component
public class RefreshTokens {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokens.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final AuthProperties properties;
    private final Clock clock;

    public RefreshTokens(JdbcClient jdbc, AuthProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    public record Issued(String token, Instant expiresAt) {
    }

    record Row(long id, long userId, UUID familyId, OffsetDateTime expiresAt, OffsetDateTime usedAt,
            OffsetDateTime revokedAt) {
    }

    public Issued startFamily(long userId) {
        return insert(userId, UUID.randomUUID());
    }

    /** Rotates the token: returns the user id and the next token, or throws 401 (or 409 for a race, see D3). */
    @Transactional(noRollbackFor = ApiException.class)
    public Rotated rotate(String token) {
        Row row = find(token).orElseThrow(RefreshTokens::unauthorised);
        Instant now = clock.instant();
        if (row.revokedAt() != null) {
            throw unauthorised();
        }
        if (row.usedAt() != null) {
            if (row.usedAt().toInstant().plus(properties.refreshReuseGrace()).isAfter(now)) {
                // Two requests from the same browser refreshed at once; the other one already got the new token.
                throw new ApiException(HttpStatus.CONFLICT, "refresh token was just rotated", List.of());
            }
            revokeFamily(row.familyId());
            log.warn("refresh token reused after rotation: revoked family {} of user {}", row.familyId(),
                    row.userId());
            throw unauthorised();
        }
        if (!row.expiresAt().toInstant().isAfter(now)) {
            throw unauthorised();
        }
        jdbc.sql("UPDATE refresh_token SET used_at = :now WHERE id = :id").param("now", at(now))
                .param("id", row.id()).update();
        return new Rotated(row.userId(), insert(row.userId(), row.familyId()));
    }

    public record Rotated(long userId, Issued next) {
    }

    /** Sign-out: revokes the token's whole family. Unknown tokens are ignored. */
    public void revoke(String token) {
        find(token).ifPresent(row -> revokeFamily(row.familyId()));
    }

    public void revokeAll(long userId) {
        jdbc.sql("UPDATE refresh_token SET revoked_at = now() WHERE user_id = :u AND revoked_at IS NULL")
                .param("u", userId).update();
    }

    private void revokeFamily(UUID familyId) {
        jdbc.sql("UPDATE refresh_token SET revoked_at = now() WHERE family_id = :f AND revoked_at IS NULL")
                .param("f", familyId).update();
    }

    private Optional<Row> find(String token) {
        if (token == null || token.isBlank() || token.length() > 200) {
            return Optional.empty();
        }
        return jdbc.sql("""
                SELECT id, user_id, family_id, expires_at, used_at, revoked_at FROM refresh_token
                WHERE token_hash = :h FOR UPDATE""").param("h", hash(token)).query(Row.class).optional();
    }

    private Issued insert(long userId, UUID familyId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expires = clock.instant().plus(properties.refreshTtl());
        jdbc.sql("""
                INSERT INTO refresh_token (user_id, family_id, token_hash, expires_at)
                VALUES (:u, :f, :h, :e)""").param("u", userId).param("f", familyId).param("h", hash(token))
                .param("e", at(expires)).update();
        return new Issued(token, expires);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static ApiException unauthorised() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "sign in again", List.of());
    }
}
