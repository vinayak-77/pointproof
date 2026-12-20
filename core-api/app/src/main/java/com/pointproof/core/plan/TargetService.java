package com.pointproof.core.plan;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.recommend.MilestoneAlerts;
import com.pointproof.core.recommend.PeriodWindows;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.core.recommend.SpendHistory;
import com.pointproof.engine.Benefit;
import com.pointproof.engine.Bonus;
import com.pointproof.engine.Fees;
import com.pointproof.engine.Milestone;
import com.pointproof.engine.Period;
import com.pointproof.engine.PeriodState;
import com.pointproof.engine.PointsValue;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RewardUnit;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.Voucher;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * F11: how far each wallet card is from its milestones and its annual fee waiver, and whether chasing what is left
 * pays. Progress comes from replaying the spends the user recorded through the engine; "worth it?" runs the remaining
 * amount, split like the user's usual spending, through this card and through each other wallet card.
 */
@Service
public class TargetService {

    static final String SET_ANNIVERSARY = "Set your card anniversary to track this.";
    static final String RECORD_SPENDS = "Record a few spends to see whether this is worth it.";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final AccountService accounts;
    private final WalletRules wallets;
    private final Simulator simulator;
    private final SpendMix mixes;
    private final SpendHistory history;
    private final PointsService points;
    private final RewardsEngine engine = new RewardsEngine();

    public TargetService(AccountService accounts, WalletRules wallets, Simulator simulator, SpendMix mixes,
            SpendHistory history, PointsService points) {
        this.accounts = accounts;
        this.wallets = wallets;
        this.simulator = simulator;
        this.mixes = mixes;
        this.history = history;
        this.points = points;
    }

    public record CardRef(String slug, String name, String issuer) {
    }

    /**
     * The rupee comparison for the remaining amount. {@code text} is always set; the figures are null when there is
     * nothing to compare (no usual spending recorded). {@code difference} is {@code here} minus {@code other}.
     */
    public record Worth(BigDecimal amount, BigDecimal here, BigDecimal feeSaved, String otherCard, BigDecimal other,
            BigDecimal difference, String text) {
    }

    /**
     * One milestone or the fee waiver. {@code blocked} explains why there is no progress (anniversary not set);
     * the other figures are then null. {@code percent} is spent over threshold, 0 to 100, for the bar.
     */
    public record Target(String key, String kind, String label, String ruleKey, BigDecimal threshold,
            BigDecimal spent, BigDecimal remaining, int percent, boolean reached, LocalDate periodStart,
            LocalDate deadline, Long daysLeft, String reward, BigDecimal rewardValue, Worth worth, String blocked) {
    }

    /** {@code message} is set when the card has no targets to show, saying why. */
    public record CardTargets(long walletCardId, CardRef card, String nickname, List<Target> targets, String message) {
    }

    public List<CardTargets> list(long userId) {
        accounts.me(userId);
        LocalDate today = points.today();
        WalletRules.Wallet wallet = wallets.load(userId);
        List<SpendMix.Part> mix = mixes.of(userId, today);
        List<CardTargets> out = new ArrayList<>();
        for (LoadedCard card : wallet.cards()) {
            out.add(forCard(card, wallet.cards(), mix, today));
        }
        for (WalletRules.Unvalued u : wallet.unvalued()) {
            out.add(new CardTargets(u.walletCardId(), new CardRef(u.slug(), u.name(), u.issuer()), u.nickname(),
                    List.of(), "This card's rules are not verified yet, so PointProof cannot track its targets."));
        }
        return out;
    }

    CardTargets forCard(LoadedCard card, List<LoadedCard> wallet, List<SpendMix.Part> mix, LocalDate today) {
        CardRef ref = new CardRef(card.slug(), card.name(), card.issuer());
        PeriodState state = simulator.stateAt(card, today);
        List<Target> targets = new ArrayList<>();
        for (Milestone m : card.rules().milestones()) {
            Target t = milestone(card, m, state, wallet, mix, today);
            if (t != null) {
                targets.add(t);
            }
        }
        Fees fees = card.rules().fees();
        if (fees != null && fees.waiverSpend() != null && fees.annualFee() != null && fees.annualFee().signum() > 0) {
            targets.add(waiver(card, fees, wallet, mix, today));
        }
        String message = targets.isEmpty() ? "This card's rules have no milestones or fee waiver to track." : null;
        return new CardTargets(card.walletCardId(), ref, card.nickname(), targets, message);
    }

    private Target milestone(LoadedCard card, Milestone m, PeriodState state, List<LoadedCard> wallet,
            List<SpendMix.Part> mix, LocalDate today) {
        String label = Rupees.formatStated(m.spendThreshold()) + " " + MilestoneAlerts.periodWords(m);
        String reward = MilestoneAlerts.reward(card.rules(), m);
        BigDecimal rewardValue = rewardValue(card, m);
        boolean needsMonth = m.period() == Period.CARD_YEAR || m.period() == Period.CARD_SETUP_WINDOW;
        if ((needsMonth && card.anniversaryMonth() == null)
                || (m.period() == Period.CARD_SETUP_WINDOW && card.openedOn() == null)) {
            return blocked(m.key(), "milestone", label, m.key(), m.spendThreshold(), reward, rewardValue);
        }
        LocalDate start;
        LocalDate deadline;
        if (m.period() == Period.CARD_SETUP_WINDOW) {
            start = card.openedOn();
            deadline = start.plusDays(m.windowDays()).minusDays(1);
            if (deadline.isBefore(today)) {
                return null; // the setup window is over: nothing left to track
            }
        } else {
            start = card.windows().start(m.period(), today);
            deadline = periodEnd(card.windows(), m.period(), start);
        }
        BigDecimal spent = state.milestoneSpent(m.key());
        return build(card, m.key(), "milestone", label, m.key(), m.spendThreshold(), spent, start, deadline, reward,
                rewardValue, null, wallet, mix, today);
    }

    private Target waiver(LoadedCard card, Fees fees, List<LoadedCard> wallet, List<SpendMix.Part> mix,
            LocalDate today) {
        String label = "Annual fee waiver at " + Rupees.formatStated(fees.waiverSpend()) + " a card year";
        String reward = "the next annual fee of " + Rupees.formatStated(fees.annualFee()) + " waived";
        if (card.anniversaryMonth() == null) {
            return blocked("fee-waiver", "fee_waiver", label, fees.key(), fees.waiverSpend(), reward,
                    fees.annualFee());
        }
        LocalDate start = card.windows().start(Period.CARD_YEAR, today);
        LocalDate deadline = periodEnd(card.windows(), Period.CARD_YEAR, start);
        BigDecimal spent = BigDecimal.ZERO;
        for (Purchase p : history.purchases(card.walletCardId(), start)) {
            if (!p.date().isAfter(today) && engine.countsTowardsMilestones(card.rules(), p)) {
                spent = spent.add(p.amount());
            }
        }
        return build(card, "fee-waiver", "fee_waiver", label, fees.key(), fees.waiverSpend(), spent, start, deadline,
                reward, fees.annualFee(), fees, wallet, mix, today);
    }

    private Target build(LoadedCard card, String key, String kind, String label, String ruleKey, BigDecimal threshold,
            BigDecimal spent, LocalDate start, LocalDate deadline, String reward, BigDecimal rewardValue, Fees fees,
            List<LoadedCard> wallet, List<SpendMix.Part> mix, LocalDate today) {
        BigDecimal remaining = threshold.subtract(spent).max(BigDecimal.ZERO);
        boolean reached = remaining.signum() == 0;
        int percent = reached ? 100 : spent.multiply(BigDecimal.valueOf(100))
                .divide(threshold, 0, RoundingMode.FLOOR).intValue();
        long daysLeft = ChronoUnit.DAYS.between(today, deadline);
        Worth worth = reached ? null : worth(card, remaining, spent, fees, wallet, mix, today);
        return new Target(key, kind, label, ruleKey, scale(threshold), scale(spent), scale(remaining), percent,
                reached, start, deadline, daysLeft, reward, rewardValue == null ? null : scale(rewardValue), worth,
                null);
    }

    private static Target blocked(String key, String kind, String label, String ruleKey, BigDecimal threshold,
            String reward, BigDecimal rewardValue) {
        return new Target(key, kind, label, ruleKey, scale(threshold), null, null, 0, false, null, null, null,
                reward, rewardValue == null ? null : scale(rewardValue), null, SET_ANNIVERSARY);
    }

    /**
     * Puts {@code remaining} rupees of the user's usual spending (only the categories that count towards this
     * card's milestones, so the amount really reaches the target) on this card, then on each other wallet card.
     */
    Worth worth(LoadedCard card, BigDecimal remaining, BigDecimal spent, Fees fees, List<LoadedCard> wallet,
            List<SpendMix.Part> mix, LocalDate today) {
        List<SpendMix.Part> counting = mix.stream().filter(p -> engine.countsTowardsMilestones(card.rules(),
                new Purchase(p.category(), null, BigDecimal.ONE, today, p.channel(), false))).toList();
        if (counting.isEmpty()) {
            return new Worth(scale(remaining), null, null, null, null, null, RECORD_SPENDS);
        }
        List<Purchase> purchases = SpendMix.split(counting, remaining, today);
        BigDecimal amount = purchases.stream().map(Purchase::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal here = simulator.afterRecorded(card, today, purchases).total();
        BigDecimal feeSaved = BigDecimal.ZERO;
        if (fees != null && spent.add(amount).compareTo(fees.waiverSpend()) >= 0) {
            feeSaved = fees.annualFee();
        }
        LoadedCard best = null;
        BigDecimal other = null;
        for (LoadedCard c : wallet) {
            if (c.walletCardId() == card.walletCardId()) {
                continue;
            }
            BigDecimal v = simulator.afterRecorded(c, today, purchases).total();
            if (other == null || v.compareTo(other) > 0) {
                other = v;
                best = c;
            }
        }
        BigDecimal total = here.add(feeSaved);
        String fee = feeSaved.signum() > 0 ? ", counting the " + Rupees.formatStated(feeSaved) + " fee waived" : "";
        if (best == null) {
            return new Worth(scale(amount), scale(here), scale(feeSaved), null, null, null,
                    Rupees.formatStated(amount) + " of your usual spending on this card earns "
                            + Rupees.format(total) + fee + ".");
        }
        BigDecimal difference = total.subtract(other);
        String compared = switch (difference.signum()) {
            case 1 -> Rupees.format(difference) + " more than " + best.name();
            case -1 -> Rupees.format(difference.negate()) + " less than " + best.name();
            default -> "the same as " + best.name();
        };
        return new Worth(scale(amount), scale(here), scale(feeSaved), best.name(), scale(other), scale(difference),
                "Moving " + Rupees.formatStated(amount) + " of your usual spending here earns " + compared + fee + ".");
    }

    /** What a milestone reward is worth in rupees on this card; null for a benefit with no stated value. */
    BigDecimal rewardValue(LoadedCard card, Milestone m) {
        return switch (m.reward()) {
            case Bonus b when card.rules().rewardUnit() == RewardUnit.CASHBACK -> b.amount();
            case Bonus b -> engine.valuePoints(card.rules(), b.amount().longValueExact()).stream()
                    .filter(v -> v.redemptionKey().equals(card.valueKey())).map(PointsValue::rupees).findFirst()
                    .orElse(null);
            case Voucher v -> v.value();
            case Benefit b -> null;
        };
    }

    /** The last day of the period that starts on {@code start}. */
    static LocalDate periodEnd(PeriodWindows windows, Period period, LocalDate start) {
        LocalDate d = start.plusDays(27);
        while (windows.start(period, d).equals(start)) {
            d = d.plusDays(1);
        }
        return d.minusDays(1);
    }

    static String day(LocalDate date) {
        return DAY.format(date);
    }

    private static BigDecimal scale(BigDecimal v) {
        return v.setScale(2, RoundingMode.FLOOR);
    }
}
