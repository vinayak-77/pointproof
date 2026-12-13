package com.pointproof.engine;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One card purchase.
 *
 * @param merchantNorm normalised merchant key from the merchant catalogue
 * @param amount rupees
 */
public record Purchase(
        Category category,
        String merchantNorm,
        BigDecimal amount,
        LocalDate date,
        Channel channel,
        boolean international) {
}
