package com.pointproof.engine;

import java.math.BigDecimal;

/**
 * One way to redeem points.
 *
 * @param maxPointsPerMonth null when unlimited
 * @param maxShareOfBooking null when unlimited
 */
public record Redemption(
        String key,
        RedemptionType type,
        BigDecimal valuePerPoint,
        Long maxPointsPerMonth,
        BigDecimal maxShareOfBooking) {
}
