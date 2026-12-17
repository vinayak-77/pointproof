package com.pointproof.core.report;

import com.pointproof.core.support.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counters in Redis (F4 decision): one per client per clock hour and one for everyone per day.
 * The client address is hashed before it is used as a key, so Redis never holds a raw IP address.
 */
@Component
public class ReportRateLimiter {

    private final StringRedisTemplate redis;
    private final ReportProperties properties;
    private final Clock clock;

    public ReportRateLimiter(StringRedisTemplate redis, ReportProperties properties, Clock clock) {
        this.redis = redis;
        this.properties = properties;
        this.clock = clock;
    }

    /** Counts one report, or throws 429 when a limit is already reached. */
    public void acquire(String client) {
        Instant now = clock.instant();
        long hour = now.getEpochSecond() / 3600;
        long day = now.getEpochSecond() / 86_400;
        if (count("report:client:" + hash(client) + ":" + hour, Duration.ofHours(1)) > properties.perClientPerHour()
                || count("report:all:" + day, Duration.ofDays(1)) > properties.totalPerDay()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "too many reports, try again later", List.of());
        }
    }

    private long count(String key, Duration ttl) {
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1) {
            redis.expire(key, ttl.plusMinutes(5));
        }
        return value == null ? 0 : value;
    }

    static String hash(String client) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(client.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
