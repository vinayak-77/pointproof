package com.pointproof.core.beta;

import com.pointproof.core.support.FixedWindowLimiter;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * R1-S2: per-user limits on the signed-in endpoints that cost the most to serve. Sign-in codes (F3) and reports (F4)
 * already have their own limits. Fixed windows in Redis, keyed by a hash of the user id.
 */
@Component
public class UserLimits {

    private final FixedWindowLimiter limiter;
    private final BetaProperties properties;

    public UserLimits(FixedWindowLimiter limiter, BetaProperties properties) {
        this.limiter = limiter;
        this.properties = properties;
    }

    public void recommend(long userId) {
        limiter.hit("recommend", "user:" + userId, Duration.ofHours(1), properties.recommendPerHour(),
                "too many questions in the last hour, try again soon");
    }

    public void statementUpload(long userId) {
        limiter.hit("statement-upload", "user:" + userId, Duration.ofDays(1), properties.statementsPerDay(),
                "too many statements today, try again tomorrow");
    }
}
