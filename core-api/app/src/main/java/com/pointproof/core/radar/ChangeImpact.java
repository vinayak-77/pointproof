package com.pointproof.core.radar;

import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.plan.LoadedCard;
import com.pointproof.core.plan.ProfileService;
import com.pointproof.core.plan.WalletRules;
import com.pointproof.core.plan.YearPlanner;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.engine.InvalidRuleSetException;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * F9-S3: what a published change costs each holder. For every user holding the card, their F12 spending profile (the
 * last year's spends scaled to a year, or the questionnaire) is replayed through the engine under the old and the new
 * version; the difference in net value (rewards less any fee not waived) is the yearly impact. A loss of at least the
 * threshold sends one DEVALUATION notification. Runs after the publish commits, so a failure here never undoes it.
 */
@Component
public class ChangeImpact {

    private static final Logger log = LoggerFactory.getLogger(ChangeImpact.class);

    private final JdbcClient jdbc;
    private final RuleSetRepository ruleSets;
    private final WalletRules wallets;
    private final ProfileService profiles;
    private final YearPlanner planner;
    private final ChangeDetection changes;
    private final NotificationService notifications;
    private final PointsService points;
    private final BigDecimal threshold;
    private final RuleSetParser parser = new RuleSetParser();

    public ChangeImpact(JdbcClient jdbc, RuleSetRepository ruleSets, WalletRules wallets, ProfileService profiles,
            YearPlanner planner, ChangeDetection changes, NotificationService notifications, PointsService points,
            @Value("${pointproof.radar.notify-threshold:100}") BigDecimal threshold) {
        this.jdbc = jdbc;
        this.ruleSets = ruleSets;
        this.wallets = wallets;
        this.profiles = profiles;
        this.planner = planner;
        this.changes = changes;
        this.notifications = notifications;
        this.points = points;
        this.threshold = threshold;
    }

    public record Impact(long userId, long walletCardId, String profileSource, BigDecimal beforeNet,
            BigDecimal afterNet, BigDecimal yearlyChange, boolean notified) {
    }

    @TransactionalEventListener
    void onPublished(RulesPublished event) {
        try {
            List<Impact> impacts = run(event);
            log.info("card {} v{}: impact worked out for {} holders, {} told", event.cardId(), event.ruleSetId(),
                    impacts.size(), impacts.stream().filter(Impact::notified).count());
        } catch (RuntimeException e) {
            log.error("impact of rule set {} failed; publish stands", event.ruleSetId(), e);
        }
    }

    /** Works out and records every holder's impact; repeating it sends nothing twice. */
    public List<Impact> run(RulesPublished event) {
        if (event.previousId() == null) {
            return List.of(); // a first version changes nothing for anyone
        }
        RuleSetRow previous = ruleSets.find(event.previousId()).orElseThrow();
        RuleSet oldRules;
        try {
            oldRules = parser.parse(previous.rules());
        } catch (InvalidRuleSetException | IllegalArgumentException e) {
            log.warn("previous rule set {} cannot be read, no impact worked out", previous.id());
            return List.of();
        }
        List<Long> holders = jdbc.sql("""
                SELECT DISTINCT w.user_id FROM wallet_card w JOIN app_user u ON u.id = w.user_id
                WHERE w.card_id = :c AND u.deleted_at IS NULL ORDER BY w.user_id""")
                .param("c", event.cardId()).query(Long.class).list();
        LocalDate today = points.today();
        List<String> lines = summaryLines(event.ruleSetId());
        List<Impact> out = new ArrayList<>();
        for (long userId : holders) {
            ProfileService.Profile profile = profiles.profile(userId);
            if (profile.isEmpty()) {
                continue; // no spending known: nothing to measure the change against
            }
            List<Purchase> year = profile.year(today);
            for (LoadedCard now : wallets.load(userId).cards()) {
                if (now.cardId() != event.cardId() || now.ruleSetId() != event.ruleSetId()) {
                    continue;
                }
                LoadedCard before = new LoadedCard(now.walletCardId(), now.cardId(), now.slug(), now.name(),
                        now.issuer(), now.nickname(), now.statementDay(), now.anniversaryMonth(), now.anniversaryYear(),
                        now.preferredRedemption(), previous.id(), previous.version(), oldRules);
                BigDecimal beforeNet = planner.year(before, year).net();
                BigDecimal afterNet = planner.year(now, year).net();
                BigDecimal change = afterNet.subtract(beforeNet);
                boolean tell = change.negate().compareTo(threshold) >= 0;
                int inserted = jdbc.sql("""
                        INSERT INTO change_impact (rule_set_id, previous_id, user_id, wallet_card_id, profile_source,
                            before_net, after_net, yearly_change, notified)
                        VALUES (:r, :p, :u, :w, :s, :b, :a, :c, :n) ON CONFLICT (rule_set_id, wallet_card_id) DO NOTHING""")
                        .param("r", event.ruleSetId()).param("p", previous.id()).param("u", userId)
                        .param("w", now.walletCardId()).param("s", profile.source()).param("b", beforeNet)
                        .param("a", afterNet).param("c", change).param("n", tell).update();
                if (tell && inserted == 1) {
                    notifications.notify(userId, NotificationService.Type.DEVALUATION,
                            now.name() + ": terms changed, about " + Rupees.formatStated(change.negate()) + " a year less",
                            body(lines, change, profile.source()), "/cards/" + now.slug() + "/changes",
                            "devaluation:" + event.ruleSetId() + ":" + now.walletCardId());
                }
                out.add(new Impact(userId, now.walletCardId(), profile.source(), beforeNet, afterNet, change,
                        tell && inserted == 1));
            }
        }
        return out;
    }

    private List<String> summaryLines(long ruleSetId) {
        Set<String> lines = new LinkedHashSet<>();
        for (ChangeDetection.Change c : changes.forRuleSet(ruleSetId)) {
            if (!"cosmetic".equals(c.changeType()) && c.summary() != null && !c.summary().isBlank()) {
                lines.add(c.summary().strip());
            }
        }
        return lines.stream().limit(3).toList();
    }

    static String body(List<String> lines, BigDecimal change, String source) {
        String what = lines.isEmpty() ? "The bank changed this card's terms." : String.join(" ", lines.stream()
                .map(l -> l.endsWith(".") ? l : l + ".").toList());
        String basis = "questionnaire".equals(source) ? "your answers to the questionnaire"
                : "your spending over the last year";
        return what + " On " + basis + ", this costs you about " + Rupees.formatStated(change.negate())
                + " a year. See the old and new terms side by side.";
    }
}
