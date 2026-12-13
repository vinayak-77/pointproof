package com.pointproof.engine;

import java.math.BigDecimal;

/** {@code points} for every {@code perAmount} rupees spent. Points cards only. */
public record PointsPerAmount(int points, BigDecimal perAmount) implements EarnRate {
}
