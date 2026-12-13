package com.pointproof.engine;

import java.math.BigDecimal;

/** {@code percent} of the purchase amount, as a base rate or an accelerator. Cashback cards only. */
public record Percent(BigDecimal percent) implements EarnRate, Boost {
}
