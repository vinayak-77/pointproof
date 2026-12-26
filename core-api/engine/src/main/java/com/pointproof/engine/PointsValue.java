package com.pointproof.engine;

import java.math.BigDecimal;

/**
 * What a balance of points is worth through one redemption (F10).
 *
 * @param rupees points x the redemption's value per point, rounded half up to paise (as for earned points)
 * @param maxPointsPerMonth the redemption's monthly limit, or null when unlimited; passed through so the caller can
 *     say that not every point can be used at once
 */
public record PointsValue(String redemptionKey, RedemptionType type, BigDecimal rupees, Long maxPointsPerMonth) {
}
