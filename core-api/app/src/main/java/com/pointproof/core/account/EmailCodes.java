package com.pointproof.core.account;

import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.FixedWindowLimiter;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Email one-time codes (F3-S1): 6 digits, valid 10 minutes, 5 attempts. Only an HMAC of email and code is stored.
 * Only the newest code for an address counts; asking for a new one retires the old ones.
 */
@Component
public class EmailCodes {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");

    private final JdbcClient jdbc;
    private final AuthKeys keys;
    private final AuthProperties properties;
    private final EmailSender sender;
    private final FixedWindowLimiter limiter;
    private final Clock clock;

    public EmailCodes(JdbcClient jdbc, AuthKeys keys, AuthProperties properties, EmailSender sender,
            FixedWindowLimiter limiter, Clock clock) {
        this.jdbc = jdbc;
        this.keys = keys;
        this.properties = properties;
        this.sender = sender;
        this.limiter = limiter;
        this.clock = clock;
    }

    /** Normalises an address (trim, lower case) or throws 400. */
    public static String normalise(String email) {
        String e = email == null ? "" : email.strip().toLowerCase(java.util.Locale.ROOT);
        if (e.length() > 254 || !EMAIL.matcher(e).matches()) {
            throw ApiException.badRequest("enter a valid email address", List.of("email"));
        }
        return e;
    }

    @Transactional
    public void start(String email, String client) {
        limiter.hit("code-email", email, Duration.ofHours(1), properties.codesPerEmailPerHour(),
                "too many codes for this address, try again in an hour");
        limiter.hit("code-client", client, Duration.ofHours(1), 20, "too many codes from here, try again in an hour");
        // A row lock cannot protect the first request for a new address.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:email))").param("email", email).query(Object.class).single();
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        Instant now = clock.instant();
        jdbc.sql("UPDATE email_code SET used_at = :now WHERE email = :e AND used_at IS NULL")
                .param("now", at(now)).param("e", email).update();
        jdbc.sql("INSERT INTO email_code (email, code_hash, expires_at, created_at) VALUES (:e, :h, :x, :now)")
                .param("e", email).param("h", keys.hmac(email + ":" + code))
                .param("x", at(now.plus(properties.codeTtl()))).param("now", at(now)).update();
        sender.send(email, "Your PointProof sign-in code",
                "Your code is " + code + ". It works for " + properties.codeTtl().toMinutes()
                        + " minutes. If you did not ask for it, ignore this email.");
    }

    record Row(long id, String codeHash, OffsetDateTime expiresAt, int attempts) {
    }

    /** Checks the code; on success it can never be used again. Throws 400 or 429 otherwise. */
    @Transactional(noRollbackFor = ApiException.class)
    public void verify(String email, String code) {
        Optional<Row> latest = jdbc.sql("""
                SELECT id, code_hash, expires_at, attempts FROM email_code
                WHERE email = :e AND used_at IS NULL ORDER BY created_at DESC, id DESC LIMIT 1 FOR UPDATE""")
                .param("e", email).query(Row.class).optional();
        Row row = latest.orElseThrow(() -> ApiException.badRequest("this code has expired, ask for a new one",
                List.of("code")));
        if (!row.expiresAt().toInstant().isAfter(clock.instant())) {
            throw ApiException.badRequest("this code has expired, ask for a new one", List.of("code"));
        }
        if (row.attempts() >= properties.codeMaxAttempts()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "too many wrong codes, ask for a new one",
                    List.of("code"));
        }
        String presented = code == null ? "" : code.strip();
        boolean ok = presented.matches("\\d{6}") && MessageDigest.isEqual(
                keys.hmac(email + ":" + presented).getBytes(StandardCharsets.UTF_8),
                row.codeHash().getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            jdbc.sql("UPDATE email_code SET attempts = attempts + 1 WHERE id = :id").param("id", row.id()).update();
            int left = properties.codeMaxAttempts() - row.attempts() - 1;
            throw ApiException.badRequest("that code is not right",
                    List.of(left + (left == 1 ? " attempt" : " attempts") + " left"));
        }
        jdbc.sql("UPDATE email_code SET used_at = :now WHERE id = :id").param("now", at(clock.instant()))
                .param("id", row.id()).update();
    }

    private static OffsetDateTime at(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }
}
