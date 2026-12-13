package com.pointproof.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** A card's reward rules, one version. Absent lists are empty. Build it with {@link RuleSetParser}. */
@JsonIgnoreProperties({"currency"})
public record RuleSet(
        int schemaVersion,
        String card,
        int version,
        RewardUnit rewardUnit,
        Earn earn,
        List<Accelerator> accelerators,
        List<Cap> caps,
        List<Exclusion> exclusions,
        List<Milestone> milestones,
        List<Redemption> redemption,
        Fees fees,
        Integer pointsValidityMonths,
        List<NotModelled> notModelled) {

    public RuleSet {
        accelerators = copy(accelerators);
        caps = copy(caps);
        exclusions = copy(exclusions);
        milestones = copy(milestones);
        redemption = copy(redemption);
        notModelled = copy(notModelled);
    }

    /**
     * Converts a cap limit or bonus written in the card's reward unit to engine units: points stay whole points
     * (the parser has checked they are whole); rupees of cashback become paise, floored so that a limit or bonus
     * is never rounded up.
     */
    public long toUnits(BigDecimal amountInRewardUnit) {
        return switch (rewardUnit) {
            case POINTS -> amountInRewardUnit.longValueExact();
            case CASHBACK -> amountInRewardUnit.movePointRight(2).setScale(0, RoundingMode.FLOOR).longValueExact();
        };
    }

    private static <T> List<T> copy(List<T> list) {
        return list == null ? List.of() : List.copyOf(list);
    }
}
