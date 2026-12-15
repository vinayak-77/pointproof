package com.pointproof.core.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the outbox relay every second and the retry scheduler every 5 seconds. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pointproof.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    private final OutboxRelay relay;
    private final JobLifecycleService lifecycle;

    public JobScheduler(OutboxRelay relay, JobLifecycleService lifecycle) {
        this.relay = relay;
        this.lifecycle = lifecycle;
    }

    @Scheduled(fixedDelay = 1000)
    void relay() {
        try {
            while (relay.publishBatch() == OutboxRelay.BATCH) {
                // keep going while full batches come back
            }
        } catch (RuntimeException e) {
            log.warn("outbox relay failed, will retry: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 5000)
    void retries() {
        try {
            lifecycle.requeueDueRetries();
        } catch (RuntimeException e) {
            log.warn("retry scheduler failed, will retry: {}", e.getMessage());
        }
    }
}
