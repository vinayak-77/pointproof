package com.pointproof.core.job;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Job settings. {@code schedulingEnabled} turns the outbox relay and the retry scheduler on (off in tests, which
 * call them directly).
 */
@ConfigurationProperties("pointproof.jobs")
public record JobProperties(Boolean schedulingEnabled, Integer maxAttempts, Duration firstBackoff) {

    public JobProperties {
        schedulingEnabled = schedulingEnabled == null || schedulingEnabled;
        maxAttempts = maxAttempts == null ? 5 : maxAttempts;
        firstBackoff = firstBackoff == null ? Duration.ofSeconds(30) : firstBackoff;
    }
}
