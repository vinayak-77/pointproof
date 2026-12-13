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

    /**
     * True when the purchase satisfies every field present, one leaf of {@code any} (if any), and not {@code not}.
     * A purchase field that is null (for example a merchant not yet in the catalogue) never matches a non-empty set.
     */
    public boolean matches(Purchase purchase) {
        return isIn(purchase.category(), categories)
                && isIn(purchase.merchantNorm(), merchants)
                && isIn(purchase.channel(), channels)
                && (international == null || international == purchase.international())
                && (minAmount == null || purchase.amount().compareTo(minAmount) >= 0)
                && (any.isEmpty() || any.stream().anyMatch(leaf -> leaf.matches(purchase)))
                && (not == null || !not.matches(purchase));
    }

    /** Immutable sets throw on {@code contains(null)}, so a null value is checked first. */
    private static <T> boolean isIn(T value, Set<T> allowed) {
        return allowed.isEmpty() || (value != null && allowed.contains(value));
    }
}
