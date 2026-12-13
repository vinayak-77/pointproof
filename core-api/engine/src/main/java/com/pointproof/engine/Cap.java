package com.pointproof.engine;

import java.math.BigDecimal;

/**
 * A limit per reset period, in the card's reward unit (convert with {@link RuleSet#toUnits}).
 *
 * @param when null for a cap linked to an accelerator, or for a global cap
 */
public record Cap(String key, BigDecimal limit, Period period, CapScope appliesTo, Condition when) {
}
