package com.pointproof.core.pipeline;

import com.pointproof.engine.Accelerator;
import com.pointproof.engine.Category;
import com.pointproof.engine.Exclusion;
import com.pointproof.engine.ExclusionScope;
import com.pointproof.engine.Multiplier;
import com.pointproof.engine.NotModelled;
import com.pointproof.engine.Percent;
import com.pointproof.engine.RuleSet;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Plausibility checks on a schema-valid draft (F2-S4). An issue does not reject the draft; it opens a
 * {@code low_confidence} review item so a person looks twice. The limits are what Indian card terms use in
 * practice: no card multiplies by more than 20 or pays more than 25% back.
 */
public final class SanityChecker {

    static final BigDecimal MAX_FACTOR = BigDecimal.valueOf(20);
    static final BigDecimal MAX_PERCENT = BigDecimal.valueOf(25);

    private SanityChecker() {
    }

    public record Issue(String ruleKey, String detail) {
    }

    public static List<Issue> check(RuleSet rules, List<String> documentTexts) {
        List<Issue> issues = new ArrayList<>();
        if (rules.earn().rate() instanceof Percent p) {
            checkPercent(issues, rules.earn().key(), p.percent());
        }
        for (Accelerator a : rules.accelerators()) {
            switch (a.boost()) {
                case Multiplier m -> {
                    if (m.factor().compareTo(BigDecimal.ONE) < 0 || m.factor().compareTo(MAX_FACTOR) > 0) {
                        issues.add(new Issue(a.key(), "multiplier " + m.factor().toPlainString()
                                + " is outside 1 to " + MAX_FACTOR));
                    }
                }
                case Percent p -> checkPercent(issues, a.key(), p.percent());
            }
        }
        Set<Category> excludedFromEarn = new HashSet<>();
        for (Exclusion e : rules.exclusions()) {
            if (e.excludesFrom().contains(ExclusionScope.EARN)) {
                excludedFromEarn.addAll(e.when().categories());
            }
        }
        for (Accelerator a : rules.accelerators()) {
            for (Category c : a.when().categories()) {
                if (excludedFromEarn.contains(c)) {
                    issues.add(new Issue(a.key(), "category " + c.name().toLowerCase()
                            + " is accelerated but also excluded from earn"));
                }
            }
        }
        for (NotModelled n : rules.notModelled()) {
            if (documentTexts.stream().noneMatch(t -> QuoteMatcher.contains(t, n.quote()))) {
                issues.add(new Issue(n.key(), "not_modelled quote not found in the documents"));
            }
        }
        return issues;
    }

    private static void checkPercent(List<Issue> issues, String key, BigDecimal percent) {
        if (percent.signum() <= 0 || percent.compareTo(MAX_PERCENT) > 0) {
            issues.add(new Issue(key, "percent " + percent.toPlainString() + " is outside 0 to " + MAX_PERCENT));
        }
    }
}
