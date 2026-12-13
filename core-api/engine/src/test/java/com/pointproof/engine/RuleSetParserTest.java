package com.pointproof.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class RuleSetParserTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    @Test
    void parsesDemoBankGold() {
        RuleSet gold = Fixtures.gold();

        assertThat(gold.card()).isEqualTo("demo-bank-gold");
        assertThat(gold.rewardUnit()).isEqualTo(RewardUnit.POINTS);
        assertThat(gold.earn().rate()).isInstanceOfSatisfying(PointsPerAmount.class, rate -> {
            assertThat(rate.points()).isEqualTo(4);
            assertThat(rate.perAmount()).isEqualByComparingTo("150");
        });
        assertThat(gold.accelerators()).hasSize(2);
        Accelerator dining = gold.accelerators().get(0);
        assertThat(dining.key()).isEqualTo("dining-5x");
        assertThat(dining.boost()).isInstanceOfSatisfying(Multiplier.class,
                boost -> assertThat(boost.factor()).isEqualByComparingTo("5"));
        assertThat(dining.capKey()).isEqualTo("dining-cap");
        assertThat(gold.redemption()).hasSize(2);
        assertThat(gold.milestones()).hasSize(3);
        Milestone welcome = gold.milestones().get(2);
        assertThat(welcome.windowDays()).isEqualTo(90);
        assertThat(welcome.reward()).isInstanceOf(Benefit.class);
        assertThat(gold.pointsValidityMonths()).isEqualTo(24);
    }

    @Test
    void parsesDemoPercentBack() {
        RuleSet percentBack = Fixtures.percentBack();

        assertThat(percentBack.rewardUnit()).isEqualTo(RewardUnit.CASHBACK);
        assertThat(percentBack.earn().rate()).isInstanceOfSatisfying(Percent.class,
                rate -> assertThat(rate.percent()).isEqualByComparingTo("1"));
        assertThat(percentBack.earn().minTxnAmount()).isEqualByComparingTo("100");
        assertThat(percentBack.accelerators().get(0).when().not().merchants()).containsExactly("demo-mart");
        assertThat(percentBack.caps().get(1).when().categories()).containsExactly(Category.INSURANCE);
        assertThat(percentBack.exclusions().get(1).excludesFrom()).containsExactly(ExclusionScope.EARN);
        assertThat(percentBack.notModelled()).hasSize(1);
    }

    @Test
    void rejectsInvalidJson() {
        assertRejected(gold -> accelerator(gold).put("factor", 0));
    }

    @Test
    void rejectsUnknownCapReference() {
        assertThatThrownBy(() -> parseGoldWith(gold -> ((ObjectNode) gold.get("accelerators").get(0)).put("cap", "no-such-cap")))
                .isInstanceOf(InvalidRuleSetException.class)
                .hasMessageContaining("no-such-cap");
    }

    @Test
    void rejectsDuplicateKeys() {
        assertRejected(gold -> cap(gold).put("key", "base"));
    }

    @Test
    void rejectsConditionOnLinkedCap() {
        assertRejected(gold -> cap(gold).set("when", MAPPER.readTree("{\"categories\": [\"dining\"]}")));
    }

    @Test
    void rejectsPercentOnPointsCard() {
        assertRejected(gold -> ((ObjectNode) gold.get("accelerators").get(0))
                .set("earn", MAPPER.readTree("{\"type\": \"percent\", \"percent\": 10}")));
    }

    @Test
    void rejectsFractionalPointsLimit() {
        assertRejected(gold -> cap(gold).put("limit", new BigDecimal("2500.5")));
    }

    private static ObjectNode accelerator(ObjectNode gold) {
        return (ObjectNode) gold.get("accelerators").get(0).get("earn");
    }

    private static ObjectNode cap(ObjectNode gold) {
        return (ObjectNode) gold.get("caps").get(0);
    }

    private static void assertRejected(Consumer<ObjectNode> change) {
        assertThatThrownBy(() -> parseGoldWith(change)).isInstanceOf(InvalidRuleSetException.class);
    }

    private static RuleSet parseGoldWith(Consumer<ObjectNode> change) {
        ObjectNode gold = (ObjectNode) MAPPER.readTree(Fixtures.read("demo-bank-gold.json"));
        change.accept(gold);
        return Fixtures.parser().parse(MAPPER.writeValueAsString(gold));
    }
}
