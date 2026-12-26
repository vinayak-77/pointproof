package com.pointproof.core.wallet;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The cards a user holds (F3-S3). Every query is scoped by the signed-in user's id, so one user can never read or
 * change another's rows (a wallet card that is not yours is "not found"). No field accepts a card number.
 */
@Service
public class WalletService {

    static final int MAX_CARDS = 20;
    private static final Pattern CARD_NUMBER = Pattern.compile("\\d{12,19}");

    private final JdbcClient jdbc;
    private final CardRepository cards;
    private final RuleSetRepository ruleSets;
    private final AccountService accounts;
    private final Json json;
    private final Clock clock;

    public WalletService(JdbcClient jdbc, CardRepository cards, RuleSetRepository ruleSets, AccountService accounts,
            Json json, Clock clock) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.ruleSets = ruleSets;
        this.accounts = accounts;
        this.json = json;
        this.clock = clock;
    }

    public record WalletCard(long id, CardInfo card, String nickname, Integer statementDay, Integer anniversaryMonth,
            Integer anniversaryYear, String preferredRedemption, List<String> redemptionOptions,
            boolean earnsPoints, OffsetDateTime addedAt) {
    }

    public record CardInfo(String slug, String name, String issuer, String network, Integer publishedVersion) {
    }

    public record Settings(String nickname, Integer statementDay, Integer anniversaryMonth, Integer anniversaryYear,
            String preferredRedemption) {
    }

    record Row(long id, long cardId, String slug, String name, String issuer, String network, String nickname,
            Integer statementDay, Integer anniversaryMonth, Integer anniversaryYear, String preferredRedemption,
            OffsetDateTime createdAt) {
    }

    private static final String SELECT = """
            SELECT w.id, w.card_id, c.slug, c.name, c.issuer, c.network, w.nickname, w.statement_day,
                   w.anniversary_month, w.anniversary_year, w.preferred_redemption, w.created_at
            FROM wallet_card w JOIN card c ON c.id = w.card_id
            WHERE w.user_id = :user""";

    public List<WalletCard> list(long userId) {
        accounts.me(userId);
        return jdbc.sql(SELECT + " ORDER BY w.created_at, w.id").param("user", userId).query(Row.class).list()
                .stream().map(this::view).toList();
    }

    @Transactional
    public WalletCard add(long userId, String slug) {
        accounts.me(userId);
        Card card = cards.findBySlug(slug == null ? "" : slug).filter(c -> "active".equals(c.status()))
                .orElseThrow(() -> ApiException.notFound("card"));
        Integer count = jdbc.sql("SELECT count(*) FROM wallet_card WHERE user_id = :u").param("u", userId)
                .query(Integer.class).single();
        if (count >= MAX_CARDS) {
            throw ApiException.badRequest("a wallet holds at most " + MAX_CARDS + " cards", List.of());
        }
        try {
            long id = jdbc.sql("INSERT INTO wallet_card (user_id, card_id) VALUES (:u, :c) RETURNING id")
                    .param("u", userId).param("c", card.id()).query(Long.class).single();
            return find(userId, id);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict(card.name() + " is already in your wallet");
        }
    }

    @Transactional
    public WalletCard update(long userId, long id, Settings s) {
        WalletCard current = find(userId, id);
        List<String> problems = new ArrayList<>();
        String nickname = s.nickname() == null || s.nickname().isBlank() ? null : s.nickname().strip();
        if (nickname != null && nickname.length() > 40) {
            problems.add("nickname: at most 40 characters");
        }
        if (nickname != null && looksLikeCardNumber(nickname)) {
            problems.add("nickname: this looks like a card number. PointProof never needs your card number");
        }
        if (s.statementDay() != null && (s.statementDay() < 1 || s.statementDay() > 31)) {
            problems.add("statement_day: 1 to 31");
        }
        if (s.anniversaryMonth() != null && (s.anniversaryMonth() < 1 || s.anniversaryMonth() > 12)) {
            problems.add("anniversary_month: 1 to 12");
        }
        int thisYear = clock.instant().atOffset(ZoneOffset.UTC).getYear();
        if (s.anniversaryYear() != null && (s.anniversaryYear() < 1990 || s.anniversaryYear() > thisYear)) {
            problems.add("anniversary_year: 1990 to " + thisYear);
        }
        if ((s.anniversaryMonth() == null) != (s.anniversaryYear() == null)) {
            problems.add("anniversary: give both month and year, or neither");
        }
        if (s.preferredRedemption() != null && !current.redemptionOptions().contains(s.preferredRedemption())) {
            problems.add("preferred_redemption: one of " + current.redemptionOptions());
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("some settings are not valid", problems);
        }
        jdbc.sql("""
                UPDATE wallet_card SET nickname = :n, statement_day = :d, anniversary_month = :m,
                    anniversary_year = :y, preferred_redemption = :p
                WHERE id = :id AND user_id = :user""").param("n", nickname).param("d", s.statementDay())
                .param("m", s.anniversaryMonth()).param("y", s.anniversaryYear())
                .param("p", s.preferredRedemption()).param("id", id).param("user", userId).update();
        return find(userId, id);
    }

    public void remove(long userId, long id) {
        accounts.me(userId);
        int removed = jdbc.sql("DELETE FROM wallet_card WHERE id = :id AND user_id = :user").param("id", id)
                .param("user", userId).update();
        if (removed == 0) {
            throw ApiException.notFound("wallet card");
        }
    }

    /** 12 to 19 digits once spaces, dots and dashes are taken out: the length of every payment card number. */
    static boolean looksLikeCardNumber(String text) {
        return CARD_NUMBER.matcher(text.replaceAll("[\\s.\\-]", "")).find();
    }

    private WalletCard find(long userId, long id) {
        accounts.me(userId);
        return jdbc.sql(SELECT + " AND w.id = :id").param("user", userId).param("id", id).query(Row.class)
                .optional().map(this::view).orElseThrow(() -> ApiException.notFound("wallet card"));
    }

    private WalletCard view(Row r) {
        var published = ruleSets.findPublished(r.cardId());
        List<String> options = published.map(p -> redemptionTypes(json.read(p.rules()))).orElse(List.of());
        return new WalletCard(r.id(), new CardInfo(r.slug(), r.name(), r.issuer(), r.network(),
                published.map(p -> p.version()).orElse(null)), r.nickname(), r.statementDay(),
                r.anniversaryMonth(), r.anniversaryYear(), r.preferredRedemption(), options,
                published.map(p -> earnsPoints(json.read(p.rules()))).orElse(true), r.createdAt());
    }

    /** False for a cashback card, so the wallet offers no points form that would be refused. */
    static boolean earnsPoints(JsonNode rules) {
        return !"cashback".equals(rules.path("reward_unit").asString(""));
    }

    static List<String> redemptionTypes(JsonNode rules) {
        List<String> types = new ArrayList<>();
        JsonNode list = rules == null ? null : rules.get("redemption");
        if (list != null && list.isArray()) {
            for (JsonNode r : list) {
                String type = r.path("type").asString("");
                if (!type.isEmpty() && !types.contains(type)) {
                    types.add(type);
                }
            }
        }
        return types;
    }
}
