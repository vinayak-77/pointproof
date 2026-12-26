package com.pointproof.core.plan;

import com.pointproof.core.points.PointsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Daily jobs for F11 and F12 at 09:15 India time (after the expiry reminders). Off in tests, which call the senders
 * directly; the notification dedupe keys make a second run harmless.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "pointproof.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class TargetScheduler {

    private static final Logger log = LoggerFactory.getLogger(TargetScheduler.class);

    private final TargetNudges nudges;
    private final VerdictService verdicts;
    private final PointsService points;

    public TargetScheduler(TargetNudges nudges, VerdictService verdicts, PointsService points) {
        this.nudges = nudges;
        this.verdicts = verdicts;
        this.points = points;
    }

    // Every hour from then on: a computer that was asleep catches up, and a repeat on the same day does nothing.
    @Scheduled(cron = "0 15 9-23 * * *", zone = "Asia/Kolkata")
    void daily() {
        try {
            log.info("target nudges: {} sent", nudges.sendDue(points.today()));
        } catch (RuntimeException e) {
            log.error("target nudges failed, will run again in an hour", e);
        }
        try {
            log.info("renewal verdicts: {} sent", verdicts.sendDue(points.today()));
        } catch (RuntimeException e) {
            log.error("renewal verdicts failed, will run again in an hour", e);
        }
    }
}
