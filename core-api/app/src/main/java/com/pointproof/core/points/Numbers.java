package com.pointproof.core.points;

/** Whole numbers with Indian digit grouping ("12,34,567"), for server-written sentences. */
final class Numbers {

    private Numbers() {
    }

    static String group(long n) {
        String digits = Long.toString(Math.abs(n));
        StringBuilder out = new StringBuilder();
        if (digits.length() <= 3) {
            out.append(digits);
        } else {
            String head = digits.substring(0, digits.length() - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) {
                    out.append(',');
                }
                out.append(head.charAt(i));
            }
            out.append(',').append(digits.substring(digits.length() - 3));
        }
        return (n < 0 ? "-" : "") + out;
    }
}
