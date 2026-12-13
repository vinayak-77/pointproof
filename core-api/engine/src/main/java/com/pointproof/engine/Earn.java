package com.pointproof.engine;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

/**
 * The base earn rate. In JSON the rate's fields sit flat beside {@code key} and {@code rounding}, so the rate is built
 * here from {@code type} instead of by Jackson's type-based polymorphism.
 *
 * @param minTxnAmount purchases below this amount in rupees earn nothing; null when the card has no minimum
 */
public record Earn(String key, EarnRate rate, Rounding rounding, BigDecimal minTxnAmount) {

    @JsonCreator
    static Earn fromJson(
            @JsonProperty("key") String key,
            @JsonProperty("type") String type,
            @JsonProperty("points") Integer points,
            @JsonProperty("per_amount") BigDecimal perAmount,
            @JsonProperty("percent") BigDecimal percent,
            @JsonProperty("rounding") Rounding rounding,
            @JsonProperty("min_txn_amount") BigDecimal minTxnAmount) {
        EarnRate rate = switch (type) {
            case "points_per_amount" -> new PointsPerAmount(points, perAmount);
            case "percent" -> new Percent(percent);
            default -> throw new IllegalArgumentException("Unknown earn type: " + type);
        };
        return new Earn(key, rate, rounding, minTxnAmount);
    }
}
