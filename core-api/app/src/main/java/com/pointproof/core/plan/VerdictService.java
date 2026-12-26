package com.pointproof.core.plan;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * F12-S3: keep, downgrade or cancel a wallet card, from its share of the user's spending. A category belongs to the
 * wallet card that earns most on it. Keep = this card on its share minus its fee; downgrade = a lower-fee card of the
 * same issuer on the same share minus its fee; cancel = the share moved to the next best wallet cards (their fees
 * are already paid). The highest net value is the verdict; all three are shown.
 */
@Service
public class VerdictService {

    private static final Logger log = LoggerFactory.getLogger(VerdictService.class);
    static final int NOTICE_DAYS = 45;
    static final String DISCLAIMER = "This is information from the banks' published terms and your spending, "
            + "not financial advice.";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final AccountService accounts;
    private final ProfileService profiles;
    private final WalletRules wallets;
    private final YearPlanner planner;
    private final ReviewRepository review;
    private final NotificationService notifications;
    private final PointsService points;

    public VerdictService(AccountService accounts, ProfileService profiles, WalletRules wallets, YearPlanner planner,
            ReviewRepository review, NotificationService notifications, PointsService points) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.wallets = wallets;
        this.planner = planner;
        this.review = review;
        this.notifications = notifications;
        this.points = points;
    }

    public record CardRef(String slug, String name, String issuer) {
    }

    /** One choice. {@code fee} is what the user would pay this year (0 when waived or for cancel). */
    public record Choice(String kind, CardRef card, BigDecimal rewards, BigDecimal fee, boolean feeWaived,
            BigDecimal net, String detail) {
    }

    public record Source(String ruleKey, String quote, String url, OffsetDateTime fetchedAt) {
    }

    /**
     * {@code downgrade} is null when the issuer has no lower-fee card with verified rules. {@code share} lists the
     * categories this card earns most on, with their yearly spend.
     */
    public record Verdict(long walletCardId, CardRef card, String verdict, Choice keep, Choice downgrade,
            Choice cancel, Map<String, BigDecimal> share, String reason, List<Source> sources, LocalDate anniversary,
            String disclaimer, String message) {
    }

    public Verdict verdict(long userId, long walletCardId) {
        accounts.me(userId);
        WalletRules.Wallet wallet = wallets.load(userId);
        LoadedCard card = wallet.cards().stream().filter(c -> c.walletCardId() == walletCardId).findFirst()
                .orElse(null);
        if (card == null) {
            boolean unvalued = wallet.unvalued().stream().anyMatch(u -> u.walletCardId() == walletCardId);
            if (!unvalued) {
                throw ApiException.notFound("wallet card");
            }
            throw ApiException.badRequest("this card's rules are not verified yet", List.of());
        }
        LocalDate today = points.today();
        CardRef ref = new CardRef(card.slug(), card.name(), card.issuer());
        ProfileService.Profile profile = profiles.profile(userId);
        LocalDate anniversary = nextAnniversary(card, today);
        if (profile.isEmpty()) {
            return new Verdict(walletCardId, ref, null, null, null, null, Map.of(), null, List.of(), anniversary,
                    DISCLAIMER, "Record a few spends or fill in the questionnaire to see a verdict.");
        }
        return compute(card, wallet.cards(), profile, today, anniversary);
    }

    Verdict compute(LoadedCard card, List<LoadedCard> walletCards, ProfileService.Profile profile, LocalDate today,
            LocalDate anniversary) {
        // Each category's yearly rewards on each wallet card, alone.
        Map<String, Map<Long, BigDecimal>> byCategory = new LinkedHashMap<>();
        Map<String, List<Purchase>> purchases = new LinkedHashMap<>();
        for (ProfileService.Line line : profile.lines()) {
            List<Purchase> year = ProfileService.purchases(List.of(line), today);
            purchases.put(line.category(), year);
            Map<Long, BigDecimal> values = new LinkedHashMap<>();
            for (LoadedCard c : walletCards) {
                values.put(c.walletCardId(), planner.year(c, year).rewards());
            }
            byCategory.put(line.category(), values);
        }
        Map<String, BigDecimal> share = new LinkedHashMap<>();
        List<Purchase> shareYear = new ArrayList<>();
        BigDecimal cancelRewards = BigDecimal.ZERO.setScale(2);
        List<String> movedTo = new ArrayList<>();
        for (ProfileService.Line line : profile.lines()) {
            Map<Long, BigDecimal> values = byCategory.get(line.category());
            long best = values.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
            if (best != card.walletCardId()) {
                continue;
            }
            share.put(line.category(), line.yearly());
            shareYear.addAll(purchases.get(line.category()));
            var other = values.entrySet().stream().filter(e -> e.getKey() != card.walletCardId())
                    .max(Map.Entry.comparingByValue());
            if (other.isPresent()) {
                cancelRewards = cancelRewards.add(other.get().getValue());
                String name = walletCards.stream().filter(c -> c.walletCardId() == other.get().getKey()).findFirst()
                        .orElseThrow().name();
                if (!movedTo.contains(name)) {
                    movedTo.add(name);
                }
            }
        }
        CardRef ref = new CardRef(card.slug(), card.name(), card.issuer());
        YearPlanner.CardYear keepYear = planner.year(card, shareYear);
        Choice keep = new Choice("keep", ref, keepYear.rewards(), charged(keepYear), keepYear.feeWaived(),
                keepYear.net(), share.isEmpty() ? "None of your spending earns most on this card."
                        : "On " + words(share.keySet()) + ", " + Rupees.formatStated(sum(share)) + " a year.");

        Choice downgrade = null;
        for (LoadedCard other : wallets.catalogue()) {
            if (other.cardId() == card.cardId() || !other.issuer().equalsIgnoreCase(card.issuer())
                    || fee(other).compareTo(fee(card)) >= 0) {
                continue;
            }
            YearPlanner.CardYear y = planner.year(other, shareYear);
            if (downgrade == null || y.net().compareTo(downgrade.net()) > 0) {
                downgrade = new Choice("downgrade", new CardRef(other.slug(), other.name(), other.issuer()),
                        y.rewards(), charged(y), y.feeWaived(), y.net(), "The same spending on " + other.name() + ".");
            }
        }
        Choice cancel = new Choice("cancel", null, cancelRewards, BigDecimal.ZERO.setScale(2), false, cancelRewards,
                movedTo.isEmpty() ? (share.isEmpty() ? "Nothing moves: no spending earns most on this card."
                        : "You hold no other card with verified rules, so this spending would earn nothing.")
                        : "This spending moves to " + String.join(" and ", movedTo) + ".");

        List<Choice> ranked = new ArrayList<>(List.of(keep));
        if (downgrade != null) {
            ranked.add(downgrade);
        }
        ranked.add(cancel);
        Choice winner = ranked.getFirst();
        for (Choice c : ranked) {
            if (c.net().compareTo(winner.net()) > 0) {
                winner = c;
            }
        }
        Choice runnerUp = null;
        for (Choice c : ranked) {
            if (c != winner && (runnerUp == null || c.net().compareTo(runnerUp.net()) > 0)) {
                runnerUp = c;
            }
        }
        Set<String> cited = keepYear.ruleKeys();
        List<Source> sources = review.publicSources(card.ruleSetId()).stream()
                .filter(s -> cited.contains(s.ruleKey()))
                .map(s -> new Source(s.ruleKey(), s.quote(), s.url(), s.fetchedAt())).toList();
        return new Verdict(card.walletCardId(), ref, winner.kind(), keep, downgrade, cancel, share,
                reason(card, winner, runnerUp), sources, anniversary, DISCLAIMER, null);
    }

    static String reason(LoadedCard card, Choice winner, Choice runnerUp) {
        BigDecimal ahead = runnerUp == null ? BigDecimal.ZERO : winner.net().subtract(runnerUp.net());
        String than = runnerUp == null ? "" : ", " + Rupees.format(ahead) + " more than " + label(card, runnerUp);
        return switch (winner.kind()) {
            case "keep" -> "Keep " + card.name() + ": worth " + Rupees.format(winner.net())
                    + " a year on your spending after its fee" + than + ".";
            case "downgrade" -> "Downgrade to " + winner.card().name() + ": worth " + Rupees.format(winner.net())
                    + " a year on the same spending" + than + ".";
            default -> "Cancel " + card.name() + ": your other cards earn " + Rupees.format(winner.net())
                    + " a year on this spending" + than + ".";
        };
    }

    private static String label(LoadedCard card, Choice c) {
        return switch (c.kind()) {
            case "keep" -> "keeping it";
            case "downgrade" -> "downgrading to " + c.card().name();
            default -> "cancelling it";
        };
    }

    /** Sends RENEWAL_VERDICT once per card per year, from 45 days before the anniversary. Returns how many. */
    public int sendDue(LocalDate today) {
        int sent = 0;
        for (long userId : wallets.usersWithCards()) {
            try {
                WalletRules.Wallet wallet = wallets.load(userId);
                ProfileService.Profile profile = profiles.profile(userId);
                if (profile.isEmpty()) {
                    continue;
                }
                for (LoadedCard card : wallet.cards()) {
                    LocalDate anniversary = nextAnniversary(card, today);
                    if (anniversary == null || today.isBefore(anniversary.minusDays(NOTICE_DAYS))
                            || fee(card).signum() == 0) {
                        continue;
                    }
                    Verdict v = compute(card, wallet.cards(), profile, today, anniversary);
                    boolean added = notifications.notify(userId, NotificationService.Type.RENEWAL_VERDICT,
                            card.name() + ": keep, downgrade or cancel?",
                            v.reason() + " Your card anniversary is on " + DAY.format(anniversary) + ".",
                            "/wallet/" + card.walletCardId() + "/verdict",
                            "verdict:" + card.walletCardId() + ":" + anniversary.getYear());
                    sent += added ? 1 : 0;
                }
            } catch (RuntimeException e) {
                log.warn("renewal verdicts failed for user {}: {}", userId, e.toString());
            }
        }
        return sent;
    }

    /** The next 1st of the anniversary month after today; null when the anniversary month is not set. */
    static LocalDate nextAnniversary(LoadedCard card, LocalDate today) {
        if (card.anniversaryMonth() == null) {
            return null;
        }
        LocalDate d = LocalDate.of(today.getYear(), card.anniversaryMonth(), 1);
        return d.isAfter(today) ? d : d.plusYears(1);
    }

    private static BigDecimal fee(LoadedCard c) {
        return c.rules().fees() == null || c.rules().fees().annualFee() == null ? BigDecimal.ZERO
                : c.rules().fees().annualFee();
    }

    private static BigDecimal charged(YearPlanner.CardYear y) {
        return y.feeWaived() ? BigDecimal.ZERO.setScale(2) : y.annualFee();
    }

    private static BigDecimal sum(Map<String, BigDecimal> share) {
        return share.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static String words(Set<String> categories) {
        List<String> w = categories.stream().map(c -> c.replace('_', ' ')).toList();
        if (w.size() == 1) {
            return w.getFirst();
        }
        return String.join(", ", w.subList(0, w.size() - 1)) + " and " + w.getLast();
    }
}
