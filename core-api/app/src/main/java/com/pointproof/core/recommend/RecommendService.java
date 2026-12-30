package com.pointproof.core.recommend;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.review.ReviewRepository;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.review.RuleSetRow;
import com.pointproof.core.support.ApiException;
import com.pointproof.engine.Cap;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.ExplanationStep;
import com.pointproof.engine.InvalidRuleSetException;
import com.pointproof.engine.Milestone;
import com.pointproof.engine.MilestoneReached;
import com.pointproof.engine.Period;
import com.pointproof.engine.Purchase;
import com.pointproof.engine.Redemption;
import com.pointproof.engine.RedemptionType;
import com.pointproof.engine.RewardResult;
import com.pointproof.engine.RewardUnit;
import com.pointproof.engine.RewardsEngine;
import com.pointproof.engine.Rounding;
import com.pointproof.engine.RuleSet;
import com.pointproof.engine.RuleSetParser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Which of my cards should I use for this purchase (F5-S1). Runs the rewards engine once per wallet card with
 * published rules, each with its own cap and milestone counters, and ranks the cards by rupee value. Every figure
 * comes from the engine; the reason line is filled in from a template, never written by a model.
 */
@Service
public class RecommendService {

    private static final Logger log = LoggerFactory.getLogger(RecommendService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final MerchantCategoriser categoriser;
    private final SpendService spends;
    private final SpendHistory spendHistory;
    private final RuleSetRepository ruleSets;
    private final ReviewRepository review;
    private final RuleSetParser parser = new RuleSetParser();
    private final RewardsEngine engine = new RewardsEngine();
    private final PeriodStates periodStates = new PeriodStates();

    public RecommendService(JdbcClient jdbc, AccountService accounts, MerchantCategoriser categoriser,
            SpendService spends, SpendHistory spendHistory, RuleSetRepository ruleSets, ReviewRepository review) {
        this.spendHistory = spendHistory;
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.categoriser = categoriser;
        this.spends = spends;
        this.ruleSets = ruleSets;
        this.review = review;
    }

    /** {@code category} overrides the merchant's category; {@code date} defaults to today in India. */
    public record Ask(String merchant, String category, BigDecimal amount, String channel, Boolean international,
            LocalDate date) {
    }

    public record CardRef(String slug, String name, String issuer) {
    }

    public record Step(String ruleKey, String description, long delta) {
    }

    public record Source(String ruleKey, String quote, String url, OffsetDateTime fetchedAt) {
    }

    /**
     * One card's answer. {@code earned} is in the card's unit: points, or paise of cashback. {@code value} is in
     * rupees for the redemption shown. {@code lessThanBest} is the winner's value minus this one (zero for the
     * winner), worked out here so the UI never does reward arithmetic.
     */
    public record CardOption(int rank, long walletCardId, CardRef card, String nickname, int ruleVersion,
            long earned, String unit, BigDecimal value, String redemptionKey, String redemptionType,
            boolean preferredRedemption, BigDecimal lessThanBest, List<String> appliedRuleKeys, List<String> capsHit,
            List<String> milestonesReached, List<Step> explanation, List<Source> sources, List<String> assumptions) {
    }

    public record Unverified(long walletCardId, CardRef card, String nickname, String why) {
    }

    /**
     * @param categorySource where the category came from: you, dictionary, admin, llm or unknown
     * @param needsCategory true when the merchant is unknown and no category was given: nothing was calculated
     */
    public record Recommendation(String merchantName, String merchantNorm, String category, String categorySource,
            boolean needsCategory, BigDecimal amount, String channel, boolean international, LocalDate date,
            String reason, List<CardOption> cards, List<Unverified> unverified) {
    }

    record WalletRow(long id, long cardId, String slug, String name, String issuer, String nickname,
            Integer statementDay, Integer anniversaryMonth, Integer anniversaryYear, String preferredRedemption) {
    }

    public Recommendation recommend(long userId, Ask ask) {
        accounts.me(userId);
        List<String> problems = new ArrayList<>();
        SpendService.checkAmount(ask.amount(), problems);
        Channel channel = SpendService.parse(Channel.class, ask.channel(), "channel", problems);
        Category chosen = ask.category() == null || ask.category().isBlank() ? null
                : SpendService.parse(Category.class, ask.category(), "category", problems);
        boolean noMerchant = ask.merchant() == null || ask.merchant().isBlank();
        if (noMerchant && (ask.category() == null || ask.category().isBlank())) {
            problems.add("merchant or category: give at least one");
        }
        LocalDate today = spends.today();
        LocalDate date = ask.date() == null ? today : ask.date();
        if (date.isBefore(today.minusDays(SpendService.KEEP_DAYS)) || date.isAfter(today.plusDays(31))) {
            problems.add("date: from " + today.minusDays(SpendService.KEEP_DAYS) + " to " + today.plusDays(31));
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this purchase is not valid", problems);
        }
        boolean international = Boolean.TRUE.equals(ask.international());
        BigDecimal amount = ask.amount().setScale(2, RoundingMode.UNNECESSARY);

        MerchantCategoriser.Result merchant = noMerchant ? null : categoriser.categorise(ask.merchant());
        Category category = chosen != null ? chosen : merchant == null ? null : merchant.category();
        String source = chosen != null ? "you"
                : merchant == null ? "unknown" : merchant.source().name().toLowerCase(Locale.ROOT);
        String merchantNorm = merchant == null ? null : merchant.merchantNorm();
        String merchantName = merchant == null ? null : merchant.name();
        String channelName = SpendService.lower(channel);
        if (category == null) {
            return new Recommendation(merchantName, merchantNorm, null, "unknown", true, amount, channelName,
                    international, date, "PointProof does not know this merchant yet. Pick its category.",
                    List.of(), List.of());
        }

        Purchase purchase = new Purchase(category, merchantNorm, amount, date, channel, international);
        List<WalletRow> wallet = jdbc.sql("""
                SELECT w.id, w.card_id, c.slug, c.name, c.issuer, w.nickname, w.statement_day, w.anniversary_month,
                       w.anniversary_year, w.preferred_redemption
                FROM wallet_card w JOIN card c ON c.id = w.card_id WHERE w.user_id = :u ORDER BY w.created_at, w.id""")
                .param("u", userId).query(WalletRow.class).list();

        var publishedByCard = ruleSets.findPublishedForCards(wallet.stream().map(WalletRow::cardId).distinct().toList())
                .stream().collect(Collectors.toMap(RuleSetRow::cardId, Function.identity()));
        List<CardOption> options = new ArrayList<>();
        List<Unverified> unverified = new ArrayList<>();
        for (WalletRow w : wallet) {
            CardRef ref = new CardRef(w.slug(), w.name(), w.issuer());
            RuleSetRow published = publishedByCard.get(w.cardId());
            if (published == null) {
                unverified.add(new Unverified(w.id(), ref, w.nickname(),
                        "Its reward rules are not verified yet, so PointProof shows no figure for it."));
                continue;
            }
            try {
                options.add(evaluate(w, ref, published, purchase));
            } catch (InvalidRuleSetException | ArithmeticException | IllegalArgumentException e) {
                log.warn("rule set {} could not be evaluated: {}", published.id(), e.getMessage());
                unverified.add(new Unverified(w.id(), ref, w.nickname(),
                        "Its rules could not be read, so PointProof shows no figure for it."));
            }
        }
        options.sort(Comparator.comparing(CardOption::value).reversed()
                .thenComparing(o -> !o.capsHit().isEmpty())
                .thenComparing(o -> o.card().name()));
        List<CardOption> ranked = new ArrayList<>();
        BigDecimal best = options.isEmpty() ? BigDecimal.ZERO : options.getFirst().value();
        for (int i = 0; i < options.size(); i++) {
            CardOption o = options.get(i);
            ranked.add(new CardOption(i + 1, o.walletCardId(), o.card(), o.nickname(), o.ruleVersion(), o.earned(),
                    o.unit(), o.value(), o.redemptionKey(), o.redemptionType(), o.preferredRedemption(),
                    best.subtract(o.value()), o.appliedRuleKeys(), o.capsHit(), o.milestonesReached(),
                    o.explanation(), o.sources(), o.assumptions()));
        }
        return new Recommendation(merchantName, merchantNorm, SpendService.lower(category), source, false, amount,
                channelName, international, date, reason(ranked, unverified, wallet.isEmpty()), ranked, unverified);
    }

    private CardOption evaluate(WalletRow w, CardRef ref, RuleSetRow row, Purchase purchase) {
        RuleSet rules = parser.parse(row.rules());
        PeriodWindows windows = new PeriodWindows(w.statementDay(), w.anniversaryMonth());
        LocalDate opened = w.anniversaryYear() == null ? null : LocalDate.of(w.anniversaryYear(), w.anniversaryMonth(), 1);
        List<Purchase> history = spendHistory.purchases(w.id(), purchase.date().minusDays(SpendService.KEEP_DAYS));
        PeriodStates.Replay replay = periodStates.replay(rules, windows, opened, history, purchase.date());
        RewardResult result = engine.evaluate(rules, purchase, replay.state());

        Redemption redemption = rules.rewardUnit() == RewardUnit.CASHBACK ? null
                : pickRedemption(rules, w.preferredRedemption());
        // A cashback card has one value, under the engine's "cashback" key; a points card one per redemption.
        String valueKey = redemption == null ? "cashback" : redemption.key();
        String valueType = redemption == null ? "cashback" : lower(redemption.type());
        BigDecimal value = result.valueByRedemption().getOrDefault(valueKey, BigDecimal.ZERO).setScale(2,
                RoundingMode.FLOOR);
        boolean preferred = redemption != null && w.preferredRedemption() != null
                && w.preferredRedemption().equals(valueType);

        Set<String> cited = new HashSet<>(result.appliedRuleKeys());
        cited.addAll(result.capsHit());
        result.milestonesReached().forEach(m -> cited.add(m.key()));
        if (redemption != null) {
            cited.add(redemption.key());
        }
        List<Source> sources = review.publicSources(row.id()).stream().filter(s -> cited.contains(s.ruleKey()))
                .map(s -> new Source(s.ruleKey(), s.quote(), s.url(), s.fetchedAt())).toList();
        List<Step> steps = result.explanation().stream()
                .map((ExplanationStep s) -> new Step(s.ruleKey(), s.description(), s.delta())).toList();

        return new CardOption(0, w.id(), ref, w.nickname(), row.version(), result.earned(), lower(result.unit()),
                value, valueKey, valueType, preferred, BigDecimal.ZERO, result.appliedRuleKeys(), result.capsHit(),
                result.milestonesReached().stream().map(MilestoneReached::key).toList(), steps, sources,
                assumptions(rules, w, windows, replay, redemption, preferred));
    }

    /**
     * The user's preferred redemption type when the card has it; otherwise the first cash-like option (cashback or
     * statement credit), which needs no booking; otherwise the first listed.
     */
    public static Redemption pickRedemption(RuleSet rules, String preferredType) {
        if (rules.redemption().isEmpty()) {
            return null;
        }
        if (preferredType != null) {
            for (Redemption r : rules.redemption()) {
                if (lower(r.type()).equals(preferredType)) {
                    return r;
                }
            }
        }
        for (Redemption r : rules.redemption()) {
            if (r.type() == RedemptionType.CASHBACK || r.type() == RedemptionType.STATEMENT_CREDIT) {
                return r;
            }
        }
        return rules.redemption().getFirst();
    }

    private static List<String> assumptions(RuleSet rules, WalletRow w, PeriodWindows windows,
            PeriodStates.Replay replay, Redemption redemption, boolean preferred) {
        List<String> out = new ArrayList<>();
        boolean cycleRules = rules.earn().rounding() == Rounding.FLOOR_ON_CYCLE_TOTAL
                || rules.caps().stream().anyMatch(c -> c.period() == Period.STATEMENT_CYCLE)
                || rules.milestones().stream().anyMatch(m -> m.period() == Period.STATEMENT_CYCLE);
        if (cycleRules && windows.cycleIsCalendarMonth()) {
            out.add("Your statement date is not set, so statement-cycle limits are counted by calendar month.");
        }
        boolean hasLimits = !rules.caps().isEmpty() || !rules.milestones().isEmpty();
        if (hasLimits) {
            out.add(replay.spendsThisCycle() == 0
                    ? "No spends recorded on this card since " + DAY.format(replay.cycleStart())
                            + ", so its limits are counted from zero."
                    : replay.spendsThisCycle() + (replay.spendsThisCycle() == 1 ? " spend" : " spends")
                            + " you recorded since " + DAY.format(replay.cycleStart()) + " are counted.");
        }
        boolean yearRules = rules.caps().stream().map(Cap::period).anyMatch(p -> p == Period.CARD_YEAR)
                || rules.milestones().stream().map(Milestone::period).anyMatch(p -> p == Period.CARD_YEAR);
        if (yearRules && w.anniversaryMonth() == null) {
            out.add("The card anniversary is not set, so the card year is counted from January.");
        }
        boolean setup = rules.milestones().stream().anyMatch(m -> m.period() == Period.CARD_SETUP_WINDOW);
        if (setup && w.anniversaryYear() == null) {
            out.add("The card's start date is not set, so welcome milestones are not counted.");
        }
        if (redemption != null && !preferred && rules.redemption().size() > 1) {
            out.add("Valued as " + lower(redemption.type()).replace('_', ' ')
                    + " because no preferred redemption is set for this card.");
        }
        return out;
    }

    static String reason(List<CardOption> ranked, List<Unverified> unverified, boolean emptyWallet) {
        if (emptyWallet) {
            return "Add a card to your wallet to compare.";
        }
        if (ranked.isEmpty()) {
            return "None of your cards has verified rules yet, so PointProof cannot compare them.";
        }
        CardOption best = ranked.getFirst();
        if (ranked.size() == 1) {
            return best.card().name() + " earns " + Rupees.format(best.value()) + " here.";
        }
        CardOption next = ranked.get(1);
        StringBuilder s = new StringBuilder();
        if (next.lessThanBest().signum() == 0) {
            s.append(best.card().name()).append(" and ").append(next.card().name()).append(" both earn ")
                    .append(Rupees.format(best.value())).append(" here.");
        } else {
            s.append(best.card().name()).append(" earns ").append(Rupees.format(best.value())).append(" here, ")
                    .append(Rupees.format(next.lessThanBest())).append(" more than your ").append(next.card().name())
                    .append('.');
        }
        if (!next.capsHit().isEmpty()) {
            s.append(" Your ").append(next.card().name()).append(" has reached a reward limit on this purchase.");
        }
        return s.toString();
    }

    private static String lower(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }
}
