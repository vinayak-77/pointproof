package com.pointproof.core.recommend;

import com.pointproof.engine.Category;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Turns what the user typed ("Swiggy", "SWIGGY*BLR", "big basket") into a merchant key and a category (F5-S2).
 *
 * <p>Order: (1) the curated dictionary finds the merchant; (2) the {@code merchant_category} table may hold an
 * answer for that key (an admin correction, or later a model's answer), which wins; (3) otherwise the dictionary's
 * category. When the dictionary does not know the merchant, the table is checked by the typed text's own key. When
 * nothing knows it, the category is unknown and the user is asked to pick one: no model is called (no spend, see
 * decision F5 D3).
 */
@Component
public class MerchantCategoriser {

    public enum Source { DICTIONARY, ADMIN, LLM, UNKNOWN }

    /** {@code category} is null when unknown. {@code name} is the dictionary's display name, or null. */
    public record Result(String merchantNorm, String name, Category category, Source source) {
        public boolean known() {
            return category != null;
        }
    }

    private final JdbcClient jdbc;
    private final MerchantDictionary dictionary;

    @Autowired
    public MerchantCategoriser(JdbcClient jdbc) {
        this(jdbc, MerchantDictionary.load());
    }

    MerchantCategoriser(JdbcClient jdbc, MerchantDictionary dictionary) {
        this.jdbc = jdbc;
        this.dictionary = dictionary;
    }

    public MerchantDictionary dictionary() {
        return dictionary;
    }

    public Result categorise(String text) {
        Optional<MerchantDictionary.Match> match = dictionary.find(text);
        if (match.isPresent()) {
            MerchantDictionary.Entry e = match.get().entry();
            return stored(e.merchantNorm())
                    .map(s -> new Result(e.merchantNorm(), e.name(), s.category(), s.source()))
                    .orElse(new Result(e.merchantNorm(), e.name(), e.category(), Source.DICTIONARY));
        }
        String key = MerchantDictionary.key(text);
        if (key.isEmpty()) {
            return new Result(null, null, null, Source.UNKNOWN);
        }
        return stored(key).map(s -> new Result(key, null, s.category(), s.source()))
                .orElse(new Result(key, null, null, Source.UNKNOWN));
    }

    /** An admin's answer for a merchant key; replaces any earlier answer. */
    public void set(String merchantNorm, Category category) {
        jdbc.sql("""
                INSERT INTO merchant_category (merchant_norm, category, source) VALUES (:m, :c, 'admin')
                ON CONFLICT (merchant_norm) DO UPDATE SET category = EXCLUDED.category, source = 'admin',
                    created_at = now()""")
                .param("m", merchantNorm).param("c", category.name().toLowerCase(Locale.ROOT)).update();
    }

    private record Stored(Category category, Source source) {
    }

    private record Row(String category, String source) {
    }

    private Optional<Stored> stored(String merchantNorm) {
        return jdbc.sql("SELECT category, source FROM merchant_category WHERE merchant_norm = :m")
                .param("m", merchantNorm).query(Row.class).optional()
                .map(r -> new Stored(Category.valueOf(r.category().toUpperCase(Locale.ROOT)),
                        Source.valueOf(r.source().toUpperCase(Locale.ROOT))));
    }
}
