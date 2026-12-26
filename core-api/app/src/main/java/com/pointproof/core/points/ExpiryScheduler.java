package com.pointproof.core.points;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Sends points expiry reminders daily at 09:00 India time, when people read them. Off in tests, which call
 * {@link ExpiryReminders} directly. Two copies running at once are harmless: the notification dedupe key decides.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pointproof.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class ExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExpiryScheduler.class);

    private final ExpiryReminders reminders;
    private final PointsService points;

    public ExpiryScheduler(ExpiryReminders reminders, PointsService points) {
        this.reminders = reminders;
        this.points = points;
    }

    // Every hour from then on: a computer that was asleep catches up, and a repeat on the same day does nothing.
    @Scheduled(cron = "0 0 9-23 * * *", zone = "Asia/Kolkata")
    void daily() {
        try {
            log.info("expiry reminders: {} sent", reminders.sendDue(points.today()));
        } catch (RuntimeException e) {
            log.error("expiry reminders failed, will run again in an hour", e);
        }
    }
}
