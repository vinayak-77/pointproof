package com.pointproof.core.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the account purge daily at 03:30 India time. Off in tests, which call {@link AccountPurge} directly. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pointproof.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class AccountScheduler {

    private static final Logger log = LoggerFactory.getLogger(AccountScheduler.class);

    private final AccountPurge purge;

    public AccountScheduler(AccountPurge purge) {
        this.purge = purge;
    }

    // Every hour from then on: a computer that was asleep catches up, and a repeat on the same day does nothing.
    @Scheduled(cron = "0 30 3-23 * * *", zone = "Asia/Kolkata")
    void daily() {
        try {
            log.info("account purge: {} removed", purge.purgeDue());
        } catch (RuntimeException e) {
            log.error("account purge failed, will run again in an hour", e);
        }
    }
}
