package com.pointproof.core.plan;

import com.pointproof.core.recommend.PeriodStates;
import com.pointproof.core.recommend.SpendHistory;
import com.pointproof.core.recommend.SpendService;
import com.pointproof.engine.MilestoneReached;
import com.pointproof.engine.PeriodState;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.Voucher;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Runs purchases through the rewards engine on one card and adds up their rupee value (F11, F12; F7 and F9 use it
 * too). Every rupee comes from the engine: the chosen redemption's value of the units earned, plus the stated value
 * of any voucher milestone the purchases reach. Benefits without a stated value add nothing.
 */
@Component
public class Simulator {

    private final SpendHistory history;
    private final PeriodStates periodStates = new PeriodStates();

    public Simulator(SpendHistory history) {
        this.history = history;
    }

    /** The engine's results for the extra purchases, their total value, and the state before the first of them. */
    public record Run(List<RewardResult> results, BigDecimal total, PeriodState before) {
    }

    /** The card's period state on {@code at}, from the spends recorded on it. */
    public PeriodState stateAt(LoadedCard card, LocalDate at) {
        return periodStates.replay(card.rules(), card.windows(), card.openedOn(), recorded(card, at), at).state();
    }

    /**
     * Replays the card's recorded spends up to {@code at}, then {@code extra} (all dated {@code at} or later, in the
     * order given), carrying caps and milestones forward.
     */
    public Run afterRecorded(LoadedCard card, LocalDate at, List<Purchase> extra) {
        List<Purchase> all = new ArrayList<>(recorded(card, at));
        int first = all.size();
        all.addAll(extra);
        LocalDate last = extra.stream().map(Purchase::date).max(LocalDate::compareTo).orElse(at);
        PeriodStates.Replay replay = periodStates.replay(card.rules(), card.windows(), card.openedOn(), all, last);
        PeriodState before = first == 0 ? PeriodState.empty()
                : replay.results().get(first - 1) == null ? PeriodState.empty() : replay.results().get(first - 1).newState();
        List<RewardResult> results = replay.results().subList(first, all.size());
        return new Run(List.copyOf(results), total(card, results), before);
    }

    /** Replays only {@code purchases}, from empty counters (a projected year, for example). */
    public Run fresh(LoadedCard card, List<Purchase> purchases) {
        LocalDate last = purchases.stream().map(Purchase::date).max(LocalDate::compareTo).orElse(LocalDate.MIN);
        PeriodStates.Replay replay = periodStates.replay(card.rules(), card.windows(), card.openedOn(), purchases, last);
        return new Run(List.copyOf(replay.results()), total(card, replay.results()), PeriodState.empty());
    }

    /** Rupee value of one engine result on this card, floored to paise. */
    public static BigDecimal rupees(LoadedCard card, RewardResult result) {
        if (result == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal value = result.valueByRedemption().getOrDefault(card.valueKey(), BigDecimal.ZERO)
                .setScale(2, RoundingMode.FLOOR);
        for (MilestoneReached m : result.milestonesReached()) {
            if (m.reward() instanceof Voucher v) {
                value = value.add(v.value());
            }
        }
        return value.setScale(2, RoundingMode.FLOOR);
    }

    private static BigDecimal total(LoadedCard card, List<RewardResult> results) {
        BigDecimal sum = BigDecimal.ZERO.setScale(2);
        for (RewardResult r : results) {
            sum = sum.add(rupees(card, r));
        }
        return sum;
    }

    private List<Purchase> recorded(LoadedCard card, LocalDate at) {
        return history.purchases(card.walletCardId(), at.minusDays(SpendService.KEEP_DAYS)).stream()
                .filter(p -> !p.date().isAfter(at)).toList();
    }
}
