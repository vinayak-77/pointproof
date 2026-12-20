package com.pointproof.core.plan;

import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.core.plan.TargetService.CardTargets;
import com.pointproof.core.plan.TargetService.Target;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * F11-S3: a MILESTONE notification when a target is within reach, and one more 30 days before its deadline if it is
 * still unmet and still worth it. Each is sent at most once per card, target and period (dedupe key).
 */
@Component
public class TargetNudges {

    private static final Logger log = LoggerFactory.getLogger(TargetNudges.class);
    static final int NEAR_PERCENT = 80; // remaining at most 20% of the target
    static final int NEAR_MIN_DAYS = 14;
    static final int LAST_CALL_DAYS = 30;

    private final WalletRules wallets;
    private final TargetService targets;
    private final NotificationService notifications;

    public TargetNudges(WalletRules wallets, TargetService targets, NotificationService notifications) {
        this.wallets = wallets;
        this.targets = targets;
        this.notifications = notifications;
    }

    /** Returns how many notifications were added. A failure for one user is logged and the others go on. */
    public int sendDue(LocalDate today) {
        int sent = 0;
        for (long userId : wallets.usersWithCards()) {
            try {
                sent += sendFor(userId, today);
            } catch (RuntimeException e) {
                log.warn("target nudges failed for user {}: {}", userId, e.toString());
            }
        }
        return sent;
    }

    int sendFor(long userId, LocalDate today) {
        int sent = 0;
        for (CardTargets card : targets.list(userId)) {
            for (Target t : card.targets()) {
                String base = "target:" + card.walletCardId() + ":" + t.key() + ":" + t.periodStart();
                for (String kind : due(t)) {
                    String title = kind.equals("near") ? nearTitle(card, t) : lastCallTitle(card, t);
                    sent += send(userId, base + ":" + kind, title, body(card, t)) ? 1 : 0;
                }
            }
        }
        return sent;
    }

    /**
     * Which nudges a target qualifies for today: "near" when at most 20% is left and at least 14 days remain;
     * "30d" when 30 days or fewer remain and moving the rest of the usual spending here still earns more.
     */
    static List<String> due(Target t) {
        if (t.blocked() != null || t.reached() || t.daysLeft() == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        if (t.percent() >= NEAR_PERCENT && t.daysLeft() >= NEAR_MIN_DAYS) {
            out.add("near");
        }
        boolean worthIt = t.worth() != null && t.worth().difference() != null && t.worth().difference().signum() > 0;
        if (t.daysLeft() <= LAST_CALL_DAYS && worthIt) {
            out.add("30d");
        }
        return out;
    }

    private boolean send(long userId, String key, String title, String body) {
        return notifications.notify(userId, NotificationService.Type.MILESTONE, title, body, "/wallet", key);
    }

    static String nearTitle(CardTargets card, Target t) {
        return card.card().name() + ": " + Rupees.formatStated(t.remaining()) + " more to reach "
                + (t.kind().equals("fee_waiver") ? "the fee waiver" : "a milestone");
    }

    static String lastCallTitle(CardTargets card, Target t) {
        return card.card().name() + ": " + t.daysLeft() + " days left for "
                + (t.kind().equals("fee_waiver") ? "the fee waiver" : "a milestone");
    }

    static String body(CardTargets card, Target t) {
        String s = "You have spent " + Rupees.formatStated(t.spent()) + " of " + Rupees.formatStated(t.threshold())
                + " on " + card.card().name() + " (" + t.label() + "). " + Rupees.formatStated(t.remaining())
                + " more by " + TargetService.day(t.deadline()) + " gets " + t.reward() + ".";
        if (t.worth() != null) {
            s += " " + t.worth().text();
        }
        return s;
    }
}
