package com.pointproof.core.plan;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.recommend.Rupees;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * F12-S2: every published card ranked by its net yearly value for the user's spending profile, with the gain over
 * the best card they already hold. All cards are valued the same way (as newly opened, cash-like redemption), so the
 * ranking compares like with like.
 */
@Service
public class AdvisorService {

    static final List<String> NOTES = List.of(
            "Joining fees, welcome offers and first-year benefits are not counted.",
            "Points are valued at each card's cash-like redemption.",
            "This is information from the banks' published terms, not financial advice.");

    private final AccountService accounts;
    private final ProfileService profiles;
    private final WalletRules wallets;
    private final YearPlanner planner;
    private final PointsService points;

    public AdvisorService(AccountService accounts, ProfileService profiles, WalletRules wallets, YearPlanner planner,
            PointsService points) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.wallets = wallets;
        this.planner = planner;
        this.points = points;
    }

    public record CardRef(String slug, String name, String issuer) {
    }

    /** {@code gainOverBestHeld} is null when the user holds no valued card. */
    public record Option(int rank, CardRef card, boolean held, BigDecimal rewards, BigDecimal annualFee,
            boolean feeWaived, BigDecimal net, BigDecimal gainOverBestHeld) {
    }

    /** {@code message} explains an empty list (no spending profile yet). */
    public record Advice(ProfileService.Profile profile, List<Option> cards, String bestHeld, BigDecimal bestHeldNet,
            String summary, List<String> notes, String message) {
    }

    public Advice advise(long userId) {
        accounts.me(userId);
        ProfileService.Profile profile = profiles.profile(userId);
        if (profile.isEmpty()) {
            return new Advice(profile, List.of(), null, null, null, NOTES,
                    "Record a few spends or fill in the questionnaire to compare cards.");
        }
        List<Purchase> year = profile.year(points.today());
        Set<Long> held = wallets.load(userId).cards().stream().map(LoadedCard::cardId).collect(Collectors.toSet());
        List<YearPlanner.CardYear> years = new ArrayList<>();
        for (LoadedCard card : wallets.catalogue()) {
            years.add(planner.year(card, year));
        }
        years.sort(Comparator.comparing(YearPlanner.CardYear::net).reversed()
                .thenComparing(y -> y.card().name()));
        YearPlanner.CardYear bestHeld = years.stream().filter(y -> held.contains(y.card().cardId())).findFirst()
                .orElse(null);
        List<Option> options = new ArrayList<>();
        for (int i = 0; i < years.size(); i++) {
            YearPlanner.CardYear y = years.get(i);
            LoadedCard c = y.card();
            options.add(new Option(i + 1, new CardRef(c.slug(), c.name(), c.issuer()), held.contains(c.cardId()),
                    y.rewards(), y.annualFee(), y.feeWaived(), y.net(),
                    bestHeld == null ? null : y.net().subtract(bestHeld.net())));
        }
        return new Advice(profile, options, bestHeld == null ? null : bestHeld.card().name(),
                bestHeld == null ? null : bestHeld.net(), summary(options, bestHeld), NOTES, null);
    }

    static String summary(List<Option> options, YearPlanner.CardYear bestHeld) {
        if (options.isEmpty()) {
            return "No card has verified rules yet.";
        }
        Option top = options.getFirst();
        if (bestHeld == null) {
            return top.card().name() + " is worth the most for your spending: " + Rupees.format(top.net())
                    + " a year after fees.";
        }
        if (top.held()) {
            return "You already hold the best card for your spending: " + top.card().name() + ", worth "
                    + Rupees.format(top.net()) + " a year after fees.";
        }
        return top.card().name() + " is worth " + Rupees.format(top.net()) + " a year after fees, "
                + Rupees.format(top.gainOverBestHeld()) + " more than " + bestHeld.card().name() + ", your best card now.";
    }
}
