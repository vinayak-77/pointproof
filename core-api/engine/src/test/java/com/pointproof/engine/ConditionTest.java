package com.pointproof.engine;

import static com.pointproof.engine.Fixtures.purchase;
import static com.pointproof.engine.Fixtures.purchaseAt;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConditionTest {

    @Test
    void emptyFieldsMatchEverything() {
        Condition domestic = new Condition(null, null, null, false, null, null, null);

        assertThat(domestic.matches(purchase(Category.DINING, "500"))).isTrue();
        assertThat(domestic.matches(Fixtures.international(Category.DINING, "500"))).isFalse();
    }

    @Test
    void fieldsAreAnded() {
        Condition offlineDining = new Condition(Set.of(Category.DINING), null, Set.of(Channel.OFFLINE), null, null, null, null);

        assertThat(offlineDining.matches(purchase(Category.DINING, "500"))).isFalse();
    }

    @Test
    void anyNeedsOneLeaf() {
        Condition diningOrDemoMart = new Condition(null, null, null, null, null, List.of(
                categories(Category.DINING),
                merchants("demo-mart")), null);

        assertThat(diningOrDemoMart.matches(purchaseAt(Category.GROCERIES, "500", "demo-mart"))).isTrue();
        assertThat(diningOrDemoMart.matches(purchaseAt(Category.GROCERIES, "500", "demo-merchant"))).isFalse();
    }

    @Test
    void notExcludes() {
        Condition groceriesExceptDemoMart =
                new Condition(Set.of(Category.GROCERIES), null, null, null, null, null, merchants("demo-mart"));

        assertThat(groceriesExceptDemoMart.matches(purchaseAt(Category.GROCERIES, "500", "demo-merchant"))).isTrue();
        assertThat(groceriesExceptDemoMart.matches(purchaseAt(Category.GROCERIES, "500", "demo-mart"))).isFalse();
    }

    @Test
    void minAmountIsInclusive() {
        Condition atLeast500 = new Condition(null, null, null, null, new BigDecimal("500"), null, null);

        assertThat(atLeast500.matches(purchase(Category.SHOPPING, "500"))).isTrue();
        assertThat(atLeast500.matches(purchase(Category.SHOPPING, "499.99"))).isFalse();
    }

    private static Condition categories(Category category) {
        return new Condition(Set.of(category), null, null, null, null, null, null);
    }

    private static Condition merchants(String merchant) {
        return new Condition(null, Set.of(merchant), null, null, null, null, null);
    }
}
