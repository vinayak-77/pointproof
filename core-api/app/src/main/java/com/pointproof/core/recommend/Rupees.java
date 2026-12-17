package com.pointproof.core.recommend;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Rupees with Indian digit grouping and two decimals ("₹1,50,000.00"), for server-written sentences. */
public final class Rupees {

    private Rupees() {
    }

    /** Like {@link #format} but without ".00" for whole rupees ("₹1,50,000"), for amounts stated in rules. */
    public static String formatStated(BigDecimal amount) {
        String s = format(amount);
        return s.endsWith(".00") ? s.substring(0, s.length() - 3) : s;
    }

    public static String format(BigDecimal amount) {
        BigDecimal a = amount.setScale(2, RoundingMode.FLOOR);
        String sign = a.signum() < 0 ? "-" : "";
        String plain = a.abs().toPlainString();
        int dot = plain.indexOf('.');
        String whole = plain.substring(0, dot);
        StringBuilder grouped = new StringBuilder();
        if (whole.length() <= 3) {
            grouped.append(whole);
        } else {
            String head = whole.substring(0, whole.length() - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) {
                    grouped.append(',');
                }
                grouped.append(head.charAt(i));
            }
            grouped.append(',').append(whole.substring(whole.length() - 3));
        }
        return sign + "₹" + grouped + plain.substring(dot);
    }
}
