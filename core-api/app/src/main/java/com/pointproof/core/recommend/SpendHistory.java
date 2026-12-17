package com.pointproof.core.recommend;

import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** A wallet card's recorded spends as engine purchases, oldest first (F5; used by F8's milestone alerts too). */
@Component
public class SpendHistory {

    private final JdbcClient jdbc;

    public SpendHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Row(long id, BigDecimal amount, String category, String merchantNorm, String channel, boolean international,
            LocalDate spentOn) {
        Purchase purchase() {
            return new Purchase(Category.valueOf(category.toUpperCase(Locale.ROOT)), merchantNorm, amount, spentOn,
                    Channel.valueOf(channel.toUpperCase(Locale.ROOT)), international);
        }
    }

    /** Spends of one wallet card dated {@code from} or later, in the order they are replayed. */
    List<Row> rows(long walletCardId, LocalDate from) {
        return jdbc.sql("""
                SELECT id, amount, category, merchant_norm, channel, international, spent_on FROM spend
                WHERE wallet_card_id = :w AND spent_on >= :from ORDER BY spent_on, id""")
                .param("w", walletCardId).param("from", from).query(Row.class).list();
    }

    public List<Purchase> purchases(long walletCardId, LocalDate from) {
        return rows(walletCardId, from).stream().map(Row::purchase).toList();
    }
}
