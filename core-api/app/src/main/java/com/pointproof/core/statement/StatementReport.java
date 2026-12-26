package com.pointproof.core.statement;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.plan.LoadedCard;
import com.pointproof.core.plan.Simulator;
import com.pointproof.core.plan.WalletRules;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * F7-S5: what the statement's purchases earned on the card used, against the best wallet card for each purchase.
 * Every wallet card replays all the statement's debits in date order from its own state the day before the
 * statement starts, so caps and milestones carry forward on each card (D7). Credits earn nothing.
 */
@Service
public class StatementReport {

    static final List<String> NOTES = List.of(
            "Each card is replayed as if every purchase on this statement had been made on it, caps included.",
            "Refunds and other credits are left out.",
            "Values use each card's chosen redemption, else its cash-like one.");

    private final AccountService accounts;
    private final StatementService statements;
    private final WalletRules wallets;
    private final Simulator simulator;

    public StatementReport(AccountService accounts, StatementService statements, WalletRules wallets,
            Simulator simulator) {
        this.accounts = accounts;
        this.statements = statements;
        this.wallets = wallets;
        this.simulator = simulator;
    }

    public record CardTotal(long walletCardId, String name, BigDecimal total) {
    }

    /** {@code bestCard} earns most on this category's purchases. */
    public record CategoryGap(String category, BigDecimal spent, BigDecimal earned, BigDecimal best, BigDecimal gap,
            String bestCard) {
    }

    public record Line(long txnId, BigDecimal earned, BigDecimal best, String bestCard) {
    }

    /** {@code message} explains an empty report (not parsed yet, or the card's rules are not verified). */
    public record Report(long statementId, StatementService.CardRef card, BigDecimal spent, BigDecimal earned,
            BigDecimal bestPossible, BigDecimal gap, String summary, List<CategoryGap> categories,
            List<CardTotal> cards, List<Line> lines, List<String> notes, String message) {
    }

    public Report report(long userId, long statementId) {
        accounts.me(userId);
        StatementService.Summary s = statements.summary(userId, statementId);
        if (!"ready".equals(s.status())) {
            return empty(s, "The report is ready once the statement has been read.");
        }
        List<StatementService.Txn> debits = statements.transactions(statementId).stream()
                .filter(t -> "debit".equals(t.kind())).toList();
        WalletRules.Wallet wallet = wallets.load(userId);
        LoadedCard used = wallet.cards().stream().filter(c -> c.walletCardId() == s.card().walletCardId())
                .findFirst().orElse(null);
        if (used == null) {
            return empty(s, "This card's rules are not verified yet, so PointProof cannot work out what it earned.");
        }
        if (debits.isEmpty()) {
            return empty(s, "This statement has no purchases.");
        }
        List<Purchase> purchases = debits.stream().map(StatementReport::purchase).toList();
        var start = purchases.stream().map(Purchase::date).min(java.time.LocalDate::compareTo).orElseThrow()
                .minusDays(1);

        Map<Long, List<BigDecimal>> perCard = new LinkedHashMap<>();
        List<CardTotal> totals = new ArrayList<>();
        for (LoadedCard c : wallet.cards()) {
            Simulator.Run run = simulator.afterRecorded(c, start, purchases);
            List<BigDecimal> values = run.results().stream().map(r -> Simulator.rupees(c, r)).toList();
            perCard.put(c.walletCardId(), values);
            totals.add(new CardTotal(c.walletCardId(), c.name(), run.total()));
        }
        totals.sort((a, b) -> b.total().compareTo(a.total()));

        BigDecimal spent = BigDecimal.ZERO.setScale(2);
        BigDecimal earned = BigDecimal.ZERO.setScale(2);
        BigDecimal best = BigDecimal.ZERO.setScale(2);
        List<Line> lines = new ArrayList<>();
        Map<String, BigDecimal[]> byCategory = new LinkedHashMap<>(); // spent, earned, best
        Map<String, Map<Long, BigDecimal>> categoryCards = new LinkedHashMap<>();
        for (int i = 0; i < debits.size(); i++) {
            StatementService.Txn t = debits.get(i);
            BigDecimal here = perCard.get(used.walletCardId()).get(i);
            long bestId = used.walletCardId();
            BigDecimal top = here;
            for (LoadedCard c : wallet.cards()) {
                BigDecimal v = perCard.get(c.walletCardId()).get(i);
                if (v.compareTo(top) > 0) {
                    top = v;
                    bestId = c.walletCardId();
                }
            }
            spent = spent.add(t.amount());
            earned = earned.add(here);
            best = best.add(top);
            lines.add(new Line(t.id(), here, top, name(wallet, bestId)));
            String cat = category(t);
            BigDecimal[] sums = byCategory.computeIfAbsent(cat, k -> new BigDecimal[] {BigDecimal.ZERO.setScale(2),
                    BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2)});
            sums[0] = sums[0].add(t.amount());
            sums[1] = sums[1].add(here);
            sums[2] = sums[2].add(top);
            Map<Long, BigDecimal> cards = categoryCards.computeIfAbsent(cat, k -> new LinkedHashMap<>());
            for (LoadedCard c : wallet.cards()) {
                cards.merge(c.walletCardId(), perCard.get(c.walletCardId()).get(i), BigDecimal::add);
            }
        }
        List<CategoryGap> categories = new ArrayList<>();
        for (var e : byCategory.entrySet()) {
            BigDecimal[] sums = e.getValue();
            long bestCard = categoryCards.get(e.getKey()).entrySet().stream()
                    .max((a, b) -> a.getValue().compareTo(b.getValue()) != 0 ? a.getValue().compareTo(b.getValue())
                            : Boolean.compare(a.getKey() == used.walletCardId(), b.getKey() == used.walletCardId()))
                    .orElseThrow().getKey();
            categories.add(new CategoryGap(e.getKey(), sums[0], sums[1], sums[2], sums[2].subtract(sums[1]),
                    name(wallet, bestCard)));
        }
        categories.sort((a, b) -> b.gap().compareTo(a.gap()) != 0 ? b.gap().compareTo(a.gap())
                : b.spent().compareTo(a.spent()));
        BigDecimal gap = best.subtract(earned);
        String summary = gap.signum() == 0
                ? used.name() + " earned " + Rupees.format(earned) + ", the most any of your cards could have."
                : used.name() + " earned " + Rupees.format(earned) + ". Using your best card for each purchase would "
                        + "have earned " + Rupees.format(best) + ", " + Rupees.format(gap) + " more.";
        return new Report(statementId, s.card(), spent, earned, best, gap, summary, categories, totals, lines, NOTES,
                null);
    }

    private static Report empty(StatementService.Summary s, String message) {
        return new Report(s.id(), s.card(), null, null, null, null, null, List.of(), List.of(), List.of(), NOTES,
                message);
    }

    static Purchase purchase(StatementService.Txn t) {
        return new Purchase(Category.valueOf(category(t).toUpperCase(Locale.ROOT)), t.merchant(), t.amount(),
                t.date(), Channel.OFFLINE, t.international());
    }

    private static String category(StatementService.Txn t) {
        return t.category() == null ? "other" : t.category();
    }

    private static String name(WalletRules.Wallet wallet, long walletCardId) {
        return wallet.cards().stream().filter(c -> c.walletCardId() == walletCardId).findFirst().orElseThrow()
                .name();
    }
}
