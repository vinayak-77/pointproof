package com.pointproof.core.radar;

import com.pointproof.core.card.RefreshService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.support.ApiException;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * F9-S1: every night, a refresh of each published card's terms. The {@code radar_run} row for the date is claimed
 * first, so a second instance (or a second run the same night) does nothing. An unchanged page ends at the hash
 * check (F2-S2); a changed one is extracted and diffed.
 */
@Component
public class Radar {

    private static final Logger log = LoggerFactory.getLogger(Radar.class);

    private final JdbcClient jdbc;
    private final RefreshService refreshes;

    public Radar(JdbcClient jdbc, RefreshService refreshes) {
        this.jdbc = jdbc;
        this.refreshes = refreshes;
    }

    /** Returns how many refreshes started; 0 when tonight's run was already claimed. */
    public int runNight(LocalDate date) {
        int claimed = jdbc.sql("INSERT INTO radar_run (run_date) VALUES (:d) ON CONFLICT DO NOTHING")
                .param("d", date).update();
        if (claimed == 0) {
            return 0;
        }
        List<Long> cards = jdbc.sql("""
                SELECT c.id FROM card c
                WHERE c.status = 'active'
                  AND EXISTS (SELECT 1 FROM rule_set r WHERE r.card_id = c.id AND r.status = 'published')
                  AND EXISTS (SELECT 1 FROM card_source s WHERE s.card_id = c.id AND s.removed_at IS NULL)
                ORDER BY c.id""").query(Long.class).list();
        int started = 0;
        for (long cardId : cards) {
            try {
                refreshes.refresh(cardId, "radar");
                started++;
            } catch (ApiException e) {
                log.info("radar: card {} skipped: {}", cardId, e.getMessage()); // a refresh is already running
            }
        }
        jdbc.sql("UPDATE radar_run SET refreshes = :n WHERE run_date = :d").param("n", started).param("d", date)
                .update();
        return started;
    }

    @Component
    @EnableScheduling
    @ConditionalOnProperty(name = "pointproof.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
    static class Nightly {

        private final Radar radar;
        private final PointsService points;

        Nightly(Radar radar, PointsService points) {
            this.radar = radar;
            this.points = points;
        }

        // Every hour from then on: a computer that was asleep catches up, and a repeat on the same day does nothing.
        @Scheduled(cron = "0 30 2-23 * * *", zone = "Asia/Kolkata")
        void run() {
            try {
                log.info("radar: {} refreshes started", radar.runNight(points.today()));
            } catch (RuntimeException e) {
                log.error("radar run failed", e);
            }
        }
    }
}
