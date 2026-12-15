package com.pointproof.core.pipeline;

import java.util.Optional;

/**
 * Finds a quoted sentence in a normalised document (F2-S4). Runs of whitespace count as one space on both sides, so
 * a quote still matches across a line break or a double space; everything else, including case and spaces inside
 * tokens such as {@code ₹ 1,500}, must match exactly. Offsets refer to the original text.
 */
public final class QuoteMatcher {

    private QuoteMatcher() {
    }

    public record Span(int start, int end) {
    }

    public static Optional<Span> find(String text, String quote) {
        if (text == null || quote == null) {
            return Optional.empty();
        }
        String needle = collapse(quote.strip(), null);
        if (needle.isEmpty()) {
            return Optional.empty();
        }
        int[] origin = new int[text.length()];
        String haystack = collapse(text, origin);
        int at = haystack.indexOf(needle);
        if (at < 0) {
            return Optional.empty();
        }
        int start = origin[at];
        int end = origin[at + needle.length() - 1] + 1;
        return Optional.of(new Span(start, end));
    }

    public static boolean contains(String text, String quote) {
        return find(text, quote).isPresent();
    }

    /** Collapses whitespace runs to one space; origin[i] is the index in the input of output character i. */
    private static String collapse(String s, int[] origin) {
        StringBuilder out = new StringBuilder(s.length());
        boolean inSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!inSpace) {
                    if (origin != null) {
                        origin[out.length()] = i;
                    }
                    out.append(' ');
                    inSpace = true;
                }
            } else {
                if (origin != null) {
                    origin[out.length()] = i;
                }
                out.append(c);
                inSpace = false;
            }
        }
        return out.toString();
    }
}
