package com.pointproof.core.plan;

import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A user's usual spending: each category's share of what they recorded on all wallet cards in the last 90 days,
 * with the channel they used most for it (F11 "worth it?"). Used to split an amount the way they usually spend.
 */
@Component
public class SpendMix {

    static final int DAYS = 90;

    private final JdbcClient jdbc;

    public SpendMix(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One category's total and its most used channel. */
    public record Part(Category category, Channel channel, BigDecimal amount) {
    }

    record Row(String category, String channel, BigDecimal amount) {
    }

    /** Biggest category first; empty when the user recorded nothing in the last 90 days. */
    public List<Part> of(long userId, LocalDate today) {
        List<Row> rows = jdbc.sql("""
                SELECT category, channel, sum(amount) AS amount FROM spend
                WHERE user_id = :u AND spent_on > :from AND spent_on <= :to
                GROUP BY category, channel ORDER BY category, sum(amount) DESC, channel""")
                .param("u", userId).param("from", today.minusDays(DAYS)).param("to", today)
                .query(Row.class).list();
        List<Part> parts = new ArrayList<>();
        for (Row r : rows) {
            Category c = Category.valueOf(r.category().toUpperCase(Locale.ROOT));
            int i = indexOf(parts, c);
            if (i < 0) {
                parts.add(new Part(c, Channel.valueOf(r.channel().toUpperCase(Locale.ROOT)), r.amount()));
            } else {
                Part p = parts.get(i);
                parts.set(i, new Part(c, p.channel(), p.amount().add(r.amount())));
            }
        }
        parts.sort((a, b) -> b.amount().compareTo(a.amount()) != 0 ? b.amount().compareTo(a.amount())
                : a.category().compareTo(b.category()));
        return parts;
    }

    /**
     * Splits {@code amount} rupees into one purchase per category in proportion to the mix, in whole rupees; the
     * biggest category takes what rounding leaves over, so the parts always add up to the amount.
     */
    public static List<Purchase> split(List<Part> mix, BigDecimal amount, LocalDate on) {
        BigDecimal total = mix.stream().map(Part::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal whole = amount.setScale(0, RoundingMode.CEILING);
        List<Purchase> out = new ArrayList<>();
        BigDecimal given = BigDecimal.ZERO;
        for (int i = mix.size() - 1; i >= 1; i--) {
            Part p = mix.get(i);
            BigDecimal share = whole.multiply(p.amount()).divide(total, 0, RoundingMode.FLOOR);
            if (share.signum() > 0) {
                out.addFirst(new Purchase(p.category(), null, share, on, p.channel(), false));
                given = given.add(share);
            }
        }
        BigDecimal rest = whole.subtract(given);
        if (rest.signum() > 0) {
            Part top = mix.getFirst();
            out.addFirst(new Purchase(top.category(), null, rest, on, top.channel(), false));
        }
        return out;
    }

    private static int indexOf(List<Part> parts, Category c) {
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).category() == c) {
                return i;
            }
        }
        return -1;
    }
}
