package com.pointproof.core.plan;

import com.pointproof.core.recommend.PeriodWindows;
import com.pointproof.core.recommend.RecommendService;
import com.pointproof.engine.Redemption;
import com.pointproof.engine.RewardUnit;
import com.pointproof.engine.RuleSet;
import java.time.LocalDate;

/**
 * One wallet card with its published rule set, parsed and ready for the engine (F11, F12). The redemption used to
 * turn points into rupees is the user's preferred type, else the cash-like one, exactly as the best-card answer does.
 */
public record LoadedCard(long walletCardId, long cardId, String slug, String name, String issuer, String nickname,
        Integer statementDay, Integer anniversaryMonth, Integer anniversaryYear, String preferredRedemption,
        long ruleSetId, int ruleVersion, RuleSet rules) {

    public PeriodWindows windows() {
        return new PeriodWindows(statementDay, anniversaryMonth);
    }

    /** The card open date as the 1st of its anniversary month and year; null when either is unknown. */
    public LocalDate openedOn() {
        return anniversaryYear == null || anniversaryMonth == null ? null
                : LocalDate.of(anniversaryYear, anniversaryMonth, 1);
    }

    /** Null on a cashback card. */
    public Redemption redemption() {
        return rules.rewardUnit() == RewardUnit.CASHBACK ? null
                : RecommendService.pickRedemption(rules, preferredRedemption);
    }

    /** The engine's key for this card's rupee value: the chosen redemption, or "cashback". */
    public String valueKey() {
        Redemption r = redemption();
        return r == null ? "cashback" : r.key();
    }
}
