package com.pointproof.core.recommend;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.support.ApiException;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Purchases a user says they made with one of their wallet cards (F5-S3, "I paid with this card"). They feed the
 * cap and milestone counters in {@link PeriodStates}. Every query is scoped by the user's id. The merchant text is
 * not stored, only its key.
 */
@Service
public class SpendService {

    public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000");
    /** Long enough for a card year and a quarter; older spends never change a current counter. */
    static final int KEEP_DAYS = 400;

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final MerchantCategoriser categoriser;
    private final Clock clock;

    public SpendService(JdbcClient jdbc, AccountService accounts, MerchantCategoriser categoriser, Clock clock) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.categoriser = categoriser;
        this.clock = clock;
    }

    public record NewSpend(Long walletCardId, BigDecimal amount, String category, String merchant, String channel,
            Boolean international, LocalDate spentOn) {
    }

    public record Spend(long id, long walletCardId, String cardName, BigDecimal amount, String category,
            String merchantNorm, String channel, boolean international, LocalDate spentOn,
            OffsetDateTime createdAt) {
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(INDIA));
    }

    public Spend record(long userId, NewSpend s) {
        accounts.me(userId);
        List<String> problems = new ArrayList<>();
        if (s.walletCardId() == null) {
            problems.add("wallet_card_id: required");
        }
        checkAmount(s.amount(), problems);
        Category category = parse(Category.class, s.category(), "category", problems);
        Channel channel = parse(Channel.class, s.channel(), "channel", problems);
        LocalDate today = today();
        LocalDate on = s.spentOn() == null ? today : s.spentOn();
        if (on.isAfter(today) || on.isBefore(today.minusDays(KEEP_DAYS))) {
            problems.add("spent_on: from " + today.minusDays(KEEP_DAYS) + " to " + today);
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this spend is not valid", problems);
        }
        boolean own = jdbc.sql("SELECT count(*) FROM wallet_card WHERE id = :id AND user_id = :u")
                .param("id", s.walletCardId()).param("u", userId).query(Integer.class).single() == 1;
        if (!own) {
            throw ApiException.notFound("wallet card");
        }
        String merchantNorm = s.merchant() == null || s.merchant().isBlank() ? null
                : categoriser.categorise(s.merchant()).merchantNorm();
        long id = jdbc.sql("""
                INSERT INTO spend (user_id, wallet_card_id, amount, category, merchant_norm, channel, international,
                    spent_on)
                VALUES (:u, :w, :a, :c, :m, :ch, :i, :on) RETURNING id""")
                .param("u", userId).param("w", s.walletCardId()).param("a", s.amount())
                .param("c", lower(category)).param("m", merchantNorm).param("ch", lower(channel))
                .param("i", Boolean.TRUE.equals(s.international())).param("on", on).query(Long.class).single();
        return find(userId, id);
    }

    public List<Spend> list(long userId) {
        accounts.me(userId);
        return jdbc.sql(SELECT + " ORDER BY s.spent_on DESC, s.id DESC LIMIT 100").param("u", userId)
                .query(Spend.class).list();
    }

    public void remove(long userId, long id) {
        accounts.me(userId);
        if (jdbc.sql("DELETE FROM spend WHERE id = :id AND user_id = :u").param("id", id).param("u", userId)
                .update() == 0) {
            throw ApiException.notFound("spend");
        }
    }

    /** One wallet card's spends from {@code from} on, oldest first, as engine purchases. */
    List<Purchase> purchases(long walletCardId, LocalDate from) {
        record Row(BigDecimal amount, String category, String merchantNorm, String channel, boolean international,
                LocalDate spentOn) {
        }
        return jdbc.sql("""
                SELECT amount, category, merchant_norm, channel, international, spent_on FROM spend
                WHERE wallet_card_id = :w AND spent_on >= :from ORDER BY spent_on, id""")
                .param("w", walletCardId).param("from", from).query(Row.class).list().stream()
                .map(r -> new Purchase(Category.valueOf(r.category().toUpperCase(Locale.ROOT)), r.merchantNorm(),
                        r.amount(), r.spentOn(), Channel.valueOf(r.channel().toUpperCase(Locale.ROOT)),
                        r.international()))
                .toList();
    }

    private static final String SELECT = """
            SELECT s.id, s.wallet_card_id, c.name AS card_name, s.amount, s.category, s.merchant_norm, s.channel,
                   s.international, s.spent_on, s.created_at
            FROM spend s JOIN wallet_card w ON w.id = s.wallet_card_id JOIN card c ON c.id = w.card_id
            WHERE s.user_id = :u""";

    private Spend find(long userId, long id) {
        return jdbc.sql(SELECT + " AND s.id = :id").param("u", userId).param("id", id).query(Spend.class).single();
    }

    static void checkAmount(BigDecimal amount, List<String> problems) {
        if (amount == null || amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            problems.add("amount: more than 0 and at most 1,00,00,000 rupees");
        } else if (amount.stripTrailingZeros().scale() > 2) {
            problems.add("amount: at most two decimal places");
        }
    }

    static <E extends Enum<E>> E parse(Class<E> type, String value, String field, List<String> problems) {
        if (value == null || value.isBlank()) {
            problems.add(field + ": required");
            return null;
        }
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add(field + ": unknown value " + value.strip());
            return null;
        }
    }

    static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
