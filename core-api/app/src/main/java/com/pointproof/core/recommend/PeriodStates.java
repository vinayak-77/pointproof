package com.pointproof.core.recommend;

import com.pointproof.engine.Cap;
import com.pointproof.engine.Milestone;
import com.pointproof.engine.Period;
import com.pointproof.engine.PeriodState;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.RuleSet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the engine's {@link PeriodState} for one wallet card on one date by replaying the spends the user recorded,
 * oldest first, through the same engine (F5-S3). Before each spend, and once more at the asked date, every cap and
 * milestone counter whose period has rolled over is reset, and so is the statement cycle's eligible spend.
 *
 * <p>Replaying instead of storing running totals means a deleted spend, a changed statement day or a new rule
 * version is always reflected, with nothing to migrate. A wallet holds few spends a month, so it is cheap.
 */
public final class PeriodStates {

    private final RewardsEngine engine = new RewardsEngine();

    /**
     * The state on {@code at}, how many recorded spends fall in the current statement cycle, and the engine's result
     * for each spend in the order given ({@code null} for a spend dated after {@code at}, which is not replayed).
     */
    public record Replay(PeriodState state, LocalDate cycleStart, int spendsThisCycle, List<RewardResult> results) {
    }

    /**
     * @param spends this card's recorded purchases, oldest first; any dated after {@code at} are ignored
     * @param cardOpenedOn null when unknown
     */
    public Replay replay(RuleSet rules, PeriodWindows windows, LocalDate cardOpenedOn, List<Purchase> spends,
            LocalDate at) {
        Map<String, Period> periods = new LinkedHashMap<>();
        for (Cap cap : rules.caps()) {
            periods.put("cap:" + cap.key(), cap.period());
        }
        for (Milestone milestone : rules.milestones()) {
            periods.put("milestone:" + milestone.key(), milestone.period());
        }
        Roller roller = new Roller(windows, periods);
        PeriodState state = new PeriodState(Map.of(), Map.of(), BigDecimal.ZERO, cardOpenedOn);
        List<RewardResult> results = new ArrayList<>(spends.size());
        for (Purchase spend : spends) {
            if (spend.date().isAfter(at)) {
                results.add(null);
                continue;
            }
            state = roller.roll(state, spend.date());
            RewardResult result = engine.evaluate(rules, spend, state);
            results.add(result);
            state = result.newState();
        }
        state = roller.roll(state, at);
        LocalDate cycleStart = windows.start(Period.STATEMENT_CYCLE, at);
        int thisCycle = (int) spends.stream()
                .filter(s -> !s.date().isBefore(cycleStart) && !s.date().isAfter(at)).count();
        return new Replay(state, cycleStart, thisCycle, results);
    }

    /** Remembers the period each counter belongs to, and empties it when a new period starts. */
    private static final class Roller {

        private final PeriodWindows windows;
        private final Map<String, Period> periods;
        private final Map<String, LocalDate> started = new HashMap<>();
        private LocalDate cycleStarted;

        Roller(PeriodWindows windows, Map<String, Period> periods) {
            this.windows = windows;
            this.periods = periods;
        }

        PeriodState roll(PeriodState state, LocalDate date) {
            Map<String, Long> capUsed = new HashMap<>(state.capUsed());
            Map<String, BigDecimal> milestoneSpend = new HashMap<>(state.milestoneSpend());
            for (Map.Entry<String, Period> e : periods.entrySet()) {
                LocalDate start = windows.start(e.getValue(), date);
                LocalDate before = started.put(e.getKey(), start);
                if (before != null && !before.equals(start)) {
                    String key = e.getKey().substring(e.getKey().indexOf(':') + 1);
                    if (e.getKey().startsWith("cap:")) {
                        capUsed.remove(key);
                    } else {
                        milestoneSpend.remove(key);
                    }
                }
            }
            BigDecimal cycle = state.cycleEligibleSpend();
            LocalDate cycleStart = windows.start(Period.STATEMENT_CYCLE, date);
            if (cycleStarted != null && !cycleStarted.equals(cycleStart)) {
                cycle = BigDecimal.ZERO;
            }
            cycleStarted = cycleStart;
            return new PeriodState(capUsed, milestoneSpend, cycle, state.cardOpenedOn());
        }
    }
}
