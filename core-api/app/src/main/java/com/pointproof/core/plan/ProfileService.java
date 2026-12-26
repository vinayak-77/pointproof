package com.pointproof.core.plan;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.support.ApiException;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * F12-S1: a user's yearly spending by category. From the questionnaire when they filled it in, otherwise from the
 * spends recorded in the last 12 months, scaled to a year when they cover fewer months.
 */
@Service
public class ProfileService {

    static final BigDecimal MAX_MONTHLY = new BigDecimal("10000000");
    static final int DAYS = 365;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final PointsService points;

    public ProfileService(JdbcClient jdbc, AccountService accounts, PointsService points) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.points = points;
    }

    /** Monthly rupees for the six questionnaire categories; a missing value means 0. */
    public record Questionnaire(BigDecimal dining, BigDecimal groceries, BigDecimal onlineShopping, BigDecimal travel,
            BigDecimal fuel, BigDecimal other) {
    }

    public record Line(String category, String channel, BigDecimal monthly, BigDecimal yearly) {
    }

    /**
     * {@code source} is "questionnaire", "spends" or "none". {@code monthsCovered} is how many months of recorded
     * spends were scaled to a year (0 for the questionnaire). Lines are biggest first.
     */
    public record Profile(String source, int monthsCovered, List<Line> lines, BigDecimal yearlyTotal,
            Questionnaire questionnaire) {

        public boolean isEmpty() {
            return lines.isEmpty();
        }

        /** Twelve monthly purchases per category, on the 10th of each of the next twelve months. */
        public List<Purchase> year(LocalDate today) {
            return purchases(lines, today);
        }
    }

    public static List<Purchase> purchases(List<Line> lines, LocalDate today) {
        List<Purchase> out = new ArrayList<>();
        LocalDate first = today.withDayOfMonth(1).plusMonths(1);
        for (int month = 0; month < 12; month++) {
            LocalDate on = first.plusMonths(month).withDayOfMonth(10);
            for (Line l : lines) {
                if (l.monthly().signum() > 0) {
                    out.add(new Purchase(Category.valueOf(l.category().toUpperCase(Locale.ROOT)), null, l.monthly(), on,
                            Channel.valueOf(l.channel().toUpperCase(Locale.ROOT)), false));
                }
            }
        }
        return out;
    }

    public Profile profile(long userId) {
        accounts.me(userId);
        var saved = jdbc.sql("""
                SELECT dining, groceries, online_shopping, travel, fuel, other FROM spend_profile WHERE user_id = :u""")
                .param("u", userId).query(Questionnaire.class).optional();
        if (saved.isPresent()) {
            return fromQuestionnaire(saved.get());
        }
        return fromSpends(userId, points.today());
    }

    public Profile save(long userId, Questionnaire q) {
        accounts.me(userId);
        List<String> problems = new ArrayList<>();
        Questionnaire clean = new Questionnaire(check(q.dining(), "dining", problems),
                check(q.groceries(), "groceries", problems), check(q.onlineShopping(), "online_shopping", problems),
                check(q.travel(), "travel", problems), check(q.fuel(), "fuel", problems),
                check(q.other(), "other", problems));
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this spending is not valid", problems);
        }
        jdbc.sql("""
                INSERT INTO spend_profile (user_id, dining, groceries, online_shopping, travel, fuel, other)
                VALUES (:u, :d, :g, :o, :t, :f, :x)
                ON CONFLICT (user_id) DO UPDATE SET dining = :d, groceries = :g, online_shopping = :o, travel = :t,
                    fuel = :f, other = :x, updated_at = now()""")
                .param("u", userId).param("d", clean.dining()).param("g", clean.groceries())
                .param("o", clean.onlineShopping()).param("t", clean.travel()).param("f", clean.fuel())
                .param("x", clean.other()).update();
        return fromQuestionnaire(clean);
    }

    /** Removes the questionnaire, so the profile comes from recorded spends again. */
    public Profile clear(long userId) {
        accounts.me(userId);
        jdbc.sql("DELETE FROM spend_profile WHERE user_id = :u").param("u", userId).update();
        return fromSpends(userId, points.today());
    }

    static Profile fromQuestionnaire(Questionnaire q) {
        List<Line> lines = new ArrayList<>();
        add(lines, "dining", "offline", q.dining());
        add(lines, "groceries", "offline", q.groceries());
        add(lines, "online_shopping", "online", q.onlineShopping());
        add(lines, "travel", "online", q.travel());
        add(lines, "fuel", "offline", q.fuel());
        add(lines, "other", "offline", q.other());
        sort(lines);
        return new Profile(lines.isEmpty() ? "none" : "questionnaire", 0, lines, total(lines), q);
    }

    record SpendRow(String category, String channel, BigDecimal amount, LocalDate first) {
    }

    Profile fromSpends(long userId, LocalDate today) {
        List<SpendRow> rows = jdbc.sql("""
                SELECT category, channel, sum(amount) AS amount, min(spent_on) AS first FROM spend
                WHERE user_id = :u AND spent_on > :from AND spent_on <= :to
                GROUP BY category, channel ORDER BY category, sum(amount) DESC, channel""")
                .param("u", userId).param("from", today.minusDays(DAYS)).param("to", today)
                .query(SpendRow.class).list();
        if (rows.isEmpty()) {
            return new Profile("none", 0, List.of(), BigDecimal.ZERO.setScale(2), null);
        }
        LocalDate first = rows.stream().map(SpendRow::first).min(LocalDate::compareTo).orElseThrow();
        int months = monthsCovered(first, today);
        List<Line> lines = new ArrayList<>();
        for (SpendRow r : rows) {
            Line existing = lines.stream().filter(l -> l.category().equals(r.category())).findFirst().orElse(null);
            if (existing == null) {
                lines.add(new Line(r.category(), r.channel(), BigDecimal.ZERO, r.amount()));
            } else {
                lines.set(lines.indexOf(existing), new Line(r.category(), existing.channel(), BigDecimal.ZERO,
                        existing.yearly().add(r.amount())));
            }
        }
        List<Line> scaled = new ArrayList<>();
        for (Line l : lines) {
            BigDecimal yearly = l.yearly().multiply(TWELVE).divide(BigDecimal.valueOf(months), 2, RoundingMode.FLOOR);
            scaled.add(new Line(l.category(), l.channel(), yearly.divide(TWELVE, 2, RoundingMode.FLOOR), yearly));
        }
        sort(scaled);
        return new Profile("spends", months, scaled, total(scaled), null);
    }

    /** Months from the first recorded spend to today, rounded up, from 1 to 12. */
    static int monthsCovered(LocalDate first, LocalDate today) {
        long days = ChronoUnit.DAYS.between(first, today) + 1;
        int months = (int) Math.ceil(days / 30.4375);
        return Math.max(1, Math.min(12, months));
    }

    private static void add(List<Line> lines, String category, String channel, BigDecimal monthly) {
        if (monthly != null && monthly.signum() > 0) {
            BigDecimal m = monthly.setScale(2, RoundingMode.FLOOR);
            lines.add(new Line(category, channel, m, m.multiply(TWELVE)));
        }
    }

    private static void sort(List<Line> lines) {
        lines.sort((a, b) -> b.yearly().compareTo(a.yearly()) != 0 ? b.yearly().compareTo(a.yearly())
                : a.category().compareTo(b.category()));
    }

    private static BigDecimal total(List<Line> lines) {
        return lines.stream().map(Line::yearly).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
    }

    private static BigDecimal check(BigDecimal v, String field, List<String> problems) {
        if (v == null) {
            return BigDecimal.ZERO.setScale(2);
        }
        if (v.signum() < 0 || v.compareTo(MAX_MONTHLY) > 0 || v.stripTrailingZeros().scale() > 2) {
            problems.add(field + ": rupees a month, from 0 to 1,00,00,000");
            return BigDecimal.ZERO;
        }
        return v.setScale(2, RoundingMode.UNNECESSARY);
    }
}
