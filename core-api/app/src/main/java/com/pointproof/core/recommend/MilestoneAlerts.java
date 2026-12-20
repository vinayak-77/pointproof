package com.pointproof.core.recommend;

import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.engine.Benefit;
import com.pointproof.engine.Bonus;
import com.pointproof.engine.Milestone;
import com.pointproof.engine.MilestoneReached;
import com.pointproof.engine.Period;
import com.pointproof.engine.PeriodState;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.RewardUnit;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import com.pointproof.engine.Voucher;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * F8's first sender: when a spend the user records takes a card past a milestone (for example ₹1,50,000 in a
 * quarter), the user gets a MILESTONE notification. The engine decides whether the milestone was reached; the text
 * only restates the rule's own threshold and reward. One alert per card, milestone and period (dedupe key).
 */
@Component
public class MilestoneAlerts {

    private static final Logger log = LoggerFactory.getLogger(MilestoneAlerts.class);

    private final JdbcClient jdbc;
    private final RuleSetRepository ruleSets;
    private final SpendHistory history;
    private final NotificationService notifications;
    private final RuleSetParser parser = new RuleSetParser();
    private final RewardsEngine engine = new RewardsEngine();
    private final PeriodStates periodStates = new PeriodStates();

    public MilestoneAlerts(JdbcClient jdbc, RuleSetRepository ruleSets, SpendHistory history,
            NotificationService notifications) {
        this.jdbc = jdbc;
        this.ruleSets = ruleSets;
        this.history = history;
        this.notifications = notifications;
    }

    record CardRow(long cardId, String slug, String name, Integer statementDay, Integer anniversaryMonth,
            Integer anniversaryYear) {
    }

    /** Never fails the spend: a problem here is logged and the spend stays recorded. */
    public void afterSpend(long userId, long walletCardId, long spendId) {
        try {
            for (Alert a : alerts(userId, walletCardId, spendId)) {
                notifications.notify(userId, NotificationService.Type.MILESTONE, a.title(), a.body(), a.link(),
                        a.dedupeKey());
            }
        } catch (RuntimeException e) {
            log.warn("milestone check failed for wallet card {} spend {}: {}", walletCardId, spendId, e.toString());
        }
    }

    record Alert(String title, String body, String link, String dedupeKey) {
    }

    List<Alert> alerts(long userId, long walletCardId, long spendId) {
        var card = jdbc.sql("""
                SELECT w.card_id, c.slug, c.name, w.statement_day, w.anniversary_month, w.anniversary_year
                FROM wallet_card w JOIN card c ON c.id = w.card_id WHERE w.id = :w AND w.user_id = :u""")
                .param("w", walletCardId).param("u", userId).query(CardRow.class).optional();
        if (card.isEmpty()) {
            return List.of();
        }
        var published = ruleSets.findPublished(card.get().cardId());
        if (published.isEmpty()) {
            return List.of();
        }
        RuleSet rules = parser.parse(published.get().rules());
        if (rules.milestones().isEmpty()) {
            return List.of();
        }
        LocalDate spentOn = jdbc.sql("SELECT spent_on FROM spend WHERE id = :id").param("id", spendId)
                .query(LocalDate.class).single();
        List<Purchase> before = new ArrayList<>();
        Purchase spend = null;
        for (SpendHistory.Row row : history.rows(walletCardId, spentOn.minusDays(SpendService.KEEP_DAYS))) {
            if (row.id() == spendId) {
                spend = row.purchase();
                break;
            }
            before.add(row.purchase());
        }
        if (spend == null) {
            return List.of();
        }
        CardRow c = card.get();
        PeriodWindows windows = new PeriodWindows(c.statementDay(), c.anniversaryMonth());
        LocalDate opened = c.anniversaryYear() == null ? null : LocalDate.of(c.anniversaryYear(), c.anniversaryMonth(), 1);
        PeriodState state = periodStates.replay(rules, windows, opened, before, spend.date()).state();
        RewardResult result = engine.evaluate(rules, spend, state);

        List<Alert> out = new ArrayList<>();
        for (MilestoneReached reached : result.milestonesReached()) {
            Milestone m = rules.milestones().stream().filter(x -> x.key().equals(reached.key())).findFirst()
                    .orElseThrow();
            LocalDate start = windows.start(m.period(), spend.date());
            String period = m.period() == Period.CARD_SETUP_WINDOW ? "setup" : start.toString();
            out.add(new Alert(c.name() + ": milestone reached",
                    "Your recorded spends on " + c.name() + " reached " + Rupees.formatStated(m.spendThreshold())
                            + " " + periodWords(m) + ". The card's terms give " + reward(rules, m) + ".",
                    "/cards/" + c.slug(), "milestone:" + walletCardId + ":" + m.key() + ":" + period));
        }
        return out;
    }

    public static String periodWords(Milestone m) {
        return switch (m.period()) {
            case STATEMENT_CYCLE -> "in this statement cycle";
            case CALENDAR_MONTH -> "this month";
            case CALENDAR_QUARTER -> "this quarter";
            case CARD_YEAR -> "this card year";
            case CARD_SETUP_WINDOW -> "within " + m.windowDays() + " days of opening";
        };
    }

    public static String reward(RuleSet rules, Milestone m) {
        return switch (m.reward()) {
            case Bonus b -> rules.rewardUnit() == RewardUnit.POINTS
                    ? com.pointproof.core.points.Numbers.group(b.amount().longValueExact()) + " bonus points"
                    : Rupees.formatStated(b.amount()) + " bonus cashback";
            case Voucher v -> v.description() + " worth " + Rupees.formatStated(v.value());
            case Benefit b -> b.description();
        };
    }
}
