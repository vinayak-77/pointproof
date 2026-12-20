package com.pointproof.core.plan;

import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.engine.InvalidRuleSetException;
import com.pointproof.engine.RuleSetParser;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Loads a user's wallet cards with their published rules. Cards without usable rules are listed separately. */
@Component
public class WalletRules {

    private static final Logger log = LoggerFactory.getLogger(WalletRules.class);

    private final JdbcClient jdbc;
    private final RuleSetRepository ruleSets;
    private final RuleSetParser parser = new RuleSetParser();

    public WalletRules(JdbcClient jdbc, RuleSetRepository ruleSets) {
        this.jdbc = jdbc;
        this.ruleSets = ruleSets;
    }

    /** A wallet card PointProof cannot value: its rules are not published, or could not be read. */
    public record Unvalued(long walletCardId, String slug, String name, String issuer, String nickname) {
    }

    public record Wallet(List<LoadedCard> cards, List<Unvalued> unvalued) {
    }

    record Row(long id, long cardId, String slug, String name, String issuer, String nickname, Integer statementDay,
            Integer anniversaryMonth, Integer anniversaryYear, String preferredRedemption) {
    }

    public Wallet load(long userId) {
        List<Row> rows = jdbc.sql("""
                SELECT w.id, w.card_id, c.slug, c.name, c.issuer, w.nickname, w.statement_day, w.anniversary_month,
                       w.anniversary_year, w.preferred_redemption
                FROM wallet_card w JOIN card c ON c.id = w.card_id WHERE w.user_id = :u ORDER BY w.created_at, w.id""")
                .param("u", userId).query(Row.class).list();
        List<LoadedCard> cards = new ArrayList<>();
        List<Unvalued> unvalued = new ArrayList<>();
        for (Row r : rows) {
            var published = ruleSets.findPublished(r.cardId());
            if (published.isEmpty()) {
                unvalued.add(new Unvalued(r.id(), r.slug(), r.name(), r.issuer(), r.nickname()));
                continue;
            }
            try {
                cards.add(new LoadedCard(r.id(), r.cardId(), r.slug(), r.name(), r.issuer(), r.nickname(),
                        r.statementDay(), r.anniversaryMonth(), r.anniversaryYear(), r.preferredRedemption(),
                        published.get().id(), published.get().version(), parser.parse(published.get().rules())));
            } catch (InvalidRuleSetException | IllegalArgumentException e) {
                log.warn("rule set {} could not be read: {}", published.get().id(), e.getMessage());
                unvalued.add(new Unvalued(r.id(), r.slug(), r.name(), r.issuer(), r.nickname()));
            }
        }
        return new Wallet(cards, unvalued);
    }

    /**
     * Every card with a published rule set, as if newly opened (no statement day or anniversary), for comparing
     * cards the user does not hold (F12). Cards whose rules cannot be read are left out.
     */
    public List<LoadedCard> catalogue() {
        record Card(long id, String slug, String name, String issuer) {
        }
        List<Card> rows = jdbc.sql("""
                SELECT c.id, c.slug, c.name, c.issuer FROM card c
                WHERE EXISTS (SELECT 1 FROM rule_set r WHERE r.card_id = c.id AND r.status = 'published')
                ORDER BY c.name, c.id""").query(Card.class).list();
        List<LoadedCard> out = new ArrayList<>();
        for (Card c : rows) {
            var published = ruleSets.findPublished(c.id());
            try {
                out.add(new LoadedCard(0, c.id(), c.slug(), c.name(), c.issuer(), null, null, null, null, null,
                        published.get().id(), published.get().version(), parser.parse(published.get().rules())));
            } catch (InvalidRuleSetException | IllegalArgumentException | java.util.NoSuchElementException e) {
                log.warn("card {} left out of the catalogue comparison: {}", c.slug(), e.getMessage());
            }
        }
        return out;
    }

    /** Ids of users (not deleted) who hold at least one wallet card, for the daily jobs. */
    public List<Long> usersWithCards() {
        return jdbc.sql("""
                SELECT DISTINCT w.user_id FROM wallet_card w JOIN app_user u ON u.id = w.user_id
                WHERE u.deleted_at IS NULL ORDER BY w.user_id""").query(Long.class).list();
    }
}
