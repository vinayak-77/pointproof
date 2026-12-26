package com.pointproof.core.plan;

import com.pointproof.engine.Fees;
import com.pointproof.engine.MilestoneReached;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.RewardsEngine;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * F12: what a card is worth over a projected year of purchases. Rewards come from replaying the year through the
 * engine; the annual fee is subtracted unless the year's spend that counts towards milestones meets the waiver.
 */
@Component
public class YearPlanner {

    private final Simulator simulator;
    private final RewardsEngine engine = new RewardsEngine();

    public YearPlanner(Simulator simulator) {
        this.simulator = simulator;
    }

    /** {@code ruleKeys} are the rules the year used (earn, accelerators, caps, milestones and the fee). */
    public record CardYear(LoadedCard card, BigDecimal rewards, BigDecimal annualFee, boolean feeWaived,
            BigDecimal net, Set<String> ruleKeys) {
    }

    public CardYear year(LoadedCard card, List<Purchase> purchases) {
        Simulator.Run run = simulator.fresh(card, purchases);
        Set<String> keys = new LinkedHashSet<>();
        for (RewardResult r : run.results()) {
            if (r != null) {
                keys.addAll(r.appliedRuleKeys());
                keys.addAll(r.capsHit());
                r.milestonesReached().stream().map(MilestoneReached::key).forEach(keys::add);
            }
        }
        Fees fees = card.rules().fees();
        BigDecimal fee = fees == null || fees.annualFee() == null ? BigDecimal.ZERO : fees.annualFee();
        boolean waived = false;
        if (fee.signum() > 0 && fees.waiverSpend() != null) {
            BigDecimal counting = purchases.stream().filter(p -> engine.countsTowardsMilestones(card.rules(), p))
                    .map(Purchase::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            waived = counting.compareTo(fees.waiverSpend()) >= 0;
        }
        if (fees != null && fee.signum() > 0) {
            keys.add(fees.key());
        }
        BigDecimal charged = waived ? BigDecimal.ZERO : fee;
        return new CardYear(card, run.total(), fee.setScale(2), waived, run.total().subtract(charged).setScale(2),
                keys);
    }
}
