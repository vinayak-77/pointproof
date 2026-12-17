package com.pointproof.core.points;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.engine.PointsValue;
import com.pointproof.engine.RewardUnit;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Points a user holds on a wallet card and when they expire (F10-S1), one row per lot. Every query is scoped by
 * the user's id. What the points are worth comes from the rewards engine and the card's published rules, never
 * from the user or a model.
 */
@Service
public class PointsService {

    public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    static final long MAX_POINTS = 100_000_000L;
    static final int MAX_LOTS_PER_CARD = 20;
    /** Banks set validity in years (often 2 or 3); ten is a generous upper bound that still catches typos. */
    static final int MAX_YEARS_AHEAD = 10;

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final RuleSetRepository ruleSets;
    private final Clock clock;
    private final RuleSetParser parser = new RuleSetParser();
    private final RewardsEngine engine = new RewardsEngine();

    public PointsService(JdbcClient jdbc, AccountService accounts, RuleSetRepository ruleSets, Clock clock) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.ruleSets = ruleSets;
        this.clock = clock;
    }

    public record NewLot(Long walletCardId, Long points, LocalDate expiresOn) {
    }

    public record CardRef(String slug, String name) {
    }

    /** One redemption's value for the lot; {@code preferred} when it is the user's chosen redemption type. */
    public record Value(String redemptionKey, String type, BigDecimal rupees, Long maxPointsPerMonth,
            boolean preferred) {
    }

    /**
     * {@code values} is best first and empty when the points cannot be valued; {@code unvalued} then says why
     * (rules not verified, or the lot has expired).
     */
    public record Lot(long id, long walletCardId, CardRef card, long points, LocalDate expiresOn, long daysLeft,
            boolean expired, List<Value> values, String unvalued) {
    }

    record Row(long id, long walletCardId, long cardId, String slug, String name, String preferredRedemption,
            long points, LocalDate expiresOn) {
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(INDIA));
    }

    public List<Lot> list(long userId) {
        accounts.me(userId);
        LocalDate today = today();
        return rows(userId, null).stream().map(r -> lot(r, today)).toList();
    }

    public Lot add(long userId, NewLot n) {
        accounts.me(userId);
        List<String> problems = new ArrayList<>();
        if (n.walletCardId() == null) {
            problems.add("wallet_card_id: required");
        }
        if (n.points() == null || n.points() <= 0 || n.points() > MAX_POINTS) {
            problems.add("points: a whole number from 1 to 10,00,00,000");
        }
        LocalDate today = today();
        if (n.expiresOn() == null) {
            problems.add("expires_on: required");
        } else if (n.expiresOn().isBefore(today) || n.expiresOn().isAfter(today.plusYears(MAX_YEARS_AHEAD))) {
            problems.add("expires_on: from " + today + " to " + today.plusYears(MAX_YEARS_AHEAD));
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("these points are not valid", problems);
        }
        Optional<Long> cardId = jdbc.sql("SELECT card_id FROM wallet_card WHERE id = :w AND user_id = :u")
                .param("w", n.walletCardId()).param("u", userId).query(Long.class).optional();
        if (cardId.isEmpty()) {
            throw ApiException.notFound("wallet card");
        }
        Optional<RuleSet> rules = published(cardId.get());
        if (rules.isPresent() && rules.get().rewardUnit() != RewardUnit.POINTS) {
            throw ApiException.badRequest("this card earns cashback, not points",
                    List.of("wallet_card_id: a card that earns points"));
        }
        int held = jdbc.sql("SELECT count(*) FROM points_lot WHERE wallet_card_id = :w").param("w", n.walletCardId())
                .query(Integer.class).single();
        if (held >= MAX_LOTS_PER_CARD) {
            throw ApiException.badRequest("this card already has " + MAX_LOTS_PER_CARD + " expiry dates",
                    List.of("remove an old one first"));
        }
        long id = jdbc.sql("""
                INSERT INTO points_lot (user_id, wallet_card_id, points, expires_on) VALUES (:u, :w, :p, :e)
                RETURNING id""").param("u", userId).param("w", n.walletCardId()).param("p", n.points())
                .param("e", n.expiresOn()).query(Long.class).single();
        return rows(userId, id).stream().map(r -> lot(r, today)).findFirst().orElseThrow();
    }

    public void remove(long userId, long id) {
        accounts.me(userId);
        if (jdbc.sql("DELETE FROM points_lot WHERE id = :id AND user_id = :u").param("id", id).param("u", userId)
                .update() == 0) {
            throw ApiException.notFound("points");
        }
    }

    /** The lot as the user sees it on {@code today}. Package-private for the reminder job. */
    Lot lot(Row r, LocalDate today) {
        long daysLeft = ChronoUnit.DAYS.between(today, r.expiresOn());
        CardRef card = new CardRef(r.slug(), r.name());
        if (daysLeft < 0) {
            return new Lot(r.id(), r.walletCardId(), card, r.points(), r.expiresOn(), daysLeft, true, List.of(),
                    "These points have expired.");
        }
        Optional<RuleSet> rules = published(r.cardId());
        if (rules.isEmpty() || rules.get().rewardUnit() != RewardUnit.POINTS || rules.get().redemption().isEmpty()) {
            return new Lot(r.id(), r.walletCardId(), card, r.points(), r.expiresOn(), daysLeft, false, List.of(),
                    "This card's rules are not verified yet, so PointProof cannot value these points.");
        }
        List<Value> values = new ArrayList<>();
        for (PointsValue v : engine.valuePoints(rules.get(), r.points())) {
            String type = v.type().name().toLowerCase(Locale.ROOT);
            values.add(new Value(v.redemptionKey(), type, v.rupees(), v.maxPointsPerMonth(),
                    type.equals(r.preferredRedemption())));
        }
        return new Lot(r.id(), r.walletCardId(), card, r.points(), r.expiresOn(), daysLeft, false, values, null);
    }

    /** The user's lots, soonest expiry first; one lot when {@code id} is given. */
    List<Row> rows(long userId, Long id) {
        return jdbc.sql("""
                SELECT p.id, p.wallet_card_id, w.card_id, c.slug, c.name, w.preferred_redemption, p.points,
                       p.expires_on
                FROM points_lot p JOIN wallet_card w ON w.id = p.wallet_card_id JOIN card c ON c.id = w.card_id
                WHERE p.user_id = :u AND (CAST(:id AS bigint) IS NULL OR p.id = :id)
                ORDER BY p.expires_on, p.id""").param("u", userId).param("id", id).query(Row.class).list();
    }

    private Optional<RuleSet> published(long cardId) {
        return ruleSets.findPublished(cardId).map(row -> parser.parse(row.rules()));
    }
}
