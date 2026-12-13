package com.pointproof.engine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * Which purchases a rule applies to. Every field present must match (AND); if {@code any} is not empty, at least one
 * of its leaves must match; if {@code not} is present, it must not match. Absent sets and lists are empty;
 * {@code international}, {@code minAmount} and {@code not} are null when absent.
 */
public record Condition(
        Set<Category> categories,
        Set<String> merchants,
        Set<Channel> channels,
        Boolean international,
        BigDecimal minAmount,
        List<Condition> any,
        Condition not) {

    public Condition {
        categories = categories == null ? Set.of() : Set.copyOf(categories);
        merchants = merchants == null ? Set.of() : Set.copyOf(merchants);
        channels = channels == null ? Set.of() : Set.copyOf(channels);
        any = any == null ? List.of() : List.copyOf(any);
    }
}
