package com.pointproof.engine;

import java.math.BigDecimal;

/** @param waiverSpend card-year spend in rupees that waives the next fee; null when there is no waiver */
public record Fees(String key, BigDecimal annualFee, BigDecimal waiverSpend) {
}
