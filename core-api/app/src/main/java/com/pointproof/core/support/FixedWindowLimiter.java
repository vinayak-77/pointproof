package com.pointproof.core.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counters in Redis, for sign-in codes (F3). The subject (an email or an address) is hashed before it
 * becomes part of a key, so Redis never holds it in clear. Same pattern as the F4 report limiter (F4 D5).
 */
@Component
public class FixedWindowLimiter {

    private final StringRedisTemplate redis;
    private final Clock clock;

    public FixedWindowLimiter(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** Counts one use of {@code name} by {@code subject}; throws 429 with {@code message} past {@code limit}. */
    public void hit(String name, String subject, Duration window, int limit, String message) {
        long slot = clock.instant().getEpochSecond() / window.toSeconds();
        String key = "limit:" + name + ":" + hash(subject) + ":" + slot;
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1) {
            redis.expire(key, window.plusMinutes(5));
        }
        if (value != null && value > limit) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, message, List.of());
        }
    }

    /** How many uses {@code subject} has made of {@code name} in the current window, without counting one. */
    public long used(String name, String subject, Duration window) {
        long slot = clock.instant().getEpochSecond() / window.toSeconds();
        String value = redis.opsForValue().get("limit:" + name + ":" + hash(subject) + ":" + slot);
        return value == null ? 0 : Long.parseLong(value);
    }

    static String hash(String subject) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(subject.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
