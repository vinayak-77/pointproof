package com.pointproof.core.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.Purchase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** F12-S1: questionnaire lines, months covered by recorded spends, and the projected year of purchases. */
class ProfileServiceTest {

    @Test
    void questionnaireLinesAreYearlyAndBiggestFirst() {
        var q = new ProfileService.Questionnaire(new BigDecimal("8000"), new BigDecimal("12000"), null,
                new BigDecimal("0"), null, new BigDecimal("8000"));
        ProfileService.Profile p = ProfileService.fromQuestionnaire(q);

        assertThat(p.source()).isEqualTo("questionnaire");
        assertThat(p.lines()).extracting(ProfileService.Line::category).containsExactly("groceries", "dining", "other");
        assertThat(p.lines().getFirst().yearly()).isEqualByComparingTo("144000");
        assertThat(p.yearlyTotal()).isEqualByComparingTo("336000");

        var empty = ProfileService.fromQuestionnaire(new ProfileService.Questionnaire(null, null, null, null, null, null));
        assertThat(empty.source()).isEqualTo("none");
        assertThat(empty.isEmpty()).isTrue();
    }

    @Test
    void monthsCoveredRoundsUpBetweenOneAndTwelve() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        assertThat(ProfileService.monthsCovered(today, today)).isEqualTo(1);
        assertThat(ProfileService.monthsCovered(today.minusDays(30), today)).isEqualTo(2); // 31 days
        assertThat(ProfileService.monthsCovered(today.minusDays(89), today)).isEqualTo(3); // 90 days
        assertThat(ProfileService.monthsCovered(today.minusDays(364), today)).isEqualTo(12);
    }

    @Test
    void aYearIsTwelvePurchasesPerCategoryOnTheTenthOfEachNextMonth() {
        var lines = List.of(new ProfileService.Line("dining", "offline", new BigDecimal("5000"), new BigDecimal("60000")),
                new ProfileService.Line("travel", "online", new BigDecimal("2000"), new BigDecimal("24000")));
        List<Purchase> year = ProfileService.purchases(lines, LocalDate.of(2026, 12, 15));

        assertThat(year).hasSize(24);
        assertThat(year.getFirst().date()).isEqualTo(LocalDate.of(2027, 1, 10));
        assertThat(year.getLast().date()).isEqualTo(LocalDate.of(2027, 12, 10));
        assertThat(year.get(1).category()).isEqualTo(Category.TRAVEL);
        assertThat(year.get(1).channel()).isEqualTo(Channel.ONLINE);
    }
}
