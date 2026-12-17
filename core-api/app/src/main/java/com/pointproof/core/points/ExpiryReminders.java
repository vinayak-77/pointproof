package com.pointproof.core.points;

import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.recommend.Rupees;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * F10-S2: reminds a user 60, 30 and 7 days before a lot of points expires. Each run sends, for every lot inside 60
 * days, the reminder for the nearest threshold it has reached; the notification's dedupe key
 * {@code expiry:{lot}:{days}} makes that at most once per lot and threshold, however often the job runs or if two
 * copies run at once. A lot added with 5 days left gets the 7-day reminder only, not all three.
 */
@Component
public class ExpiryReminders {

    static final int[] THRESHOLDS = {7, 30, 60};
    private static final Logger log = LoggerFactory.getLogger(ExpiryReminders.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final JdbcClient jdbc;
    private final PointsService points;
    private final NotificationService notifications;

    public ExpiryReminders(JdbcClient jdbc, PointsService points, NotificationService notifications) {
        this.jdbc = jdbc;
        this.points = points;
        this.notifications = notifications;
    }

    record Due(long userId, long id, long walletCardId, long cardId, String slug, String name,
            String preferredRedemption, long points, LocalDate expiresOn) {
        PointsService.Row row() {
            return new PointsService.Row(id, walletCardId, cardId, slug, name, preferredRedemption, points, expiresOn);
        }
    }

    /** Sends the reminders due on {@code today}; returns how many new notifications were added. */
    public int sendDue(LocalDate today) {
        List<Due> due = jdbc.sql("""
                SELECT p.user_id, p.id, p.wallet_card_id, w.card_id, c.slug, c.name, w.preferred_redemption,
                       p.points, p.expires_on
                FROM points_lot p JOIN wallet_card w ON w.id = p.wallet_card_id JOIN card c ON c.id = w.card_id
                JOIN app_user u ON u.id = p.user_id
                WHERE u.deleted_at IS NULL AND p.expires_on >= :today AND p.expires_on <= :last
                ORDER BY p.expires_on, p.id""")
                .param("today", today).param("last", today.plusDays(THRESHOLDS[THRESHOLDS.length - 1]))
                .query(Due.class).list();
        int sent = 0;
        for (Due d : due) {
            try {
                PointsService.Lot lot = points.lot(d.row(), today);
                int threshold = threshold(lot.daysLeft());
                if (notifications.notify(d.userId(), NotificationService.Type.EXPIRY, title(lot), body(lot),
                        "/wallet", "expiry:" + lot.id() + ":" + threshold)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn("expiry reminder failed for points lot {}: {}", d.id(), e.toString());
            }
        }
        return sent;
    }

    /** The nearest threshold reached: 5 days left is the 7-day reminder, 45 days left the 60-day one. */
    static int threshold(long daysLeft) {
        for (int t : THRESHOLDS) {
            if (daysLeft <= t) {
                return t;
            }
        }
        throw new IllegalArgumentException("more than " + THRESHOLDS[THRESHOLDS.length - 1] + " days left");
    }

    static String title(PointsService.Lot lot) {
        return lot.card().name() + ": " + Numbers.group(lot.points()) + " points expire " + when(lot.daysLeft());
    }

    static String when(long daysLeft) {
        return daysLeft == 0 ? "today" : daysLeft == 1 ? "tomorrow" : "in " + daysLeft + " days";
    }

    /**
     * "12,000 points on Demo Bank Gold expire on 31 Jan 2027. Redeemed now they are worth ₹6,000.00 on the partner
     * portal, or ₹2,400.00 as statement credit." Every rupee figure is the engine's; the words only join them.
     */
    static String body(PointsService.Lot lot) {
        StringBuilder s = new StringBuilder()
                .append(Numbers.group(lot.points())).append(" points on ").append(lot.card().name())
                .append(" expire on ").append(DAY.format(lot.expiresOn())).append('.');
        if (lot.values().isEmpty()) {
            return s.append(' ').append(lot.unvalued()).toString();
        }
        List<String> parts = new ArrayList<>();
        for (PointsService.Value v : lot.values().subList(0, Math.min(3, lot.values().size()))) {
            parts.add(Rupees.format(v.rupees()) + " " + words(v.type()));
        }
        s.append(" Redeemed now they are worth ").append(String.join(", or ", parts)).append('.');
        PointsService.Value best = lot.values().getFirst();
        if (best.maxPointsPerMonth() != null && best.maxPointsPerMonth() < lot.points()) {
            s.append(" The card allows at most ").append(Numbers.group(best.maxPointsPerMonth()))
                    .append(" points a month ").append(words(best.type())).append('.');
        }
        return s.toString();
    }

    static String words(String type) {
        return switch (type) {
            case "statement_credit" -> "as statement credit";
            case "partner_portal" -> "on the partner portal";
            case "air_miles" -> "as air miles";
            case "vouchers" -> "as vouchers";
            case "cashback" -> "as cashback";
            default -> "as " + type.replace('_', ' ');
        };
    }
}
