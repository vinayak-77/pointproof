package com.pointproof.engine;

import java.math.BigDecimal;

/** {@code factor} times the base earn. */
public record Multiplier(BigDecimal factor) implements Boost {
}
