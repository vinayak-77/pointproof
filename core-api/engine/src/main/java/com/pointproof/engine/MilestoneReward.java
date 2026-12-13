package com.pointproof.engine;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** What a milestone pays: a bonus in the card's unit, a voucher with a rupee value, or a benefit. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Bonus.class, name = "bonus"),
    @JsonSubTypes.Type(value = Voucher.class, name = "voucher"),
    @JsonSubTypes.Type(value = Benefit.class, name = "benefit")
})
public sealed interface MilestoneReward permits Bonus, Voucher, Benefit {
}
