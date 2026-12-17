package com.pointproof.core.recommend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pointproof.engine.Category;
import org.junit.jupiter.api.Test;

class MerchantDictionaryTest {

    final MerchantDictionary dictionary = MerchantDictionary.load();

    @Test
    void theShippedDictionaryLoadsWithUniqueAliases() {
        // load() itself refuses an alias used by two merchants, so loading is the check.
        assertThat(dictionary.entries()).hasSizeGreaterThan(300);
    }

    @Test
    void normalisesTypedNamesAndStatementLines() {
        assertThat(MerchantDictionary.normalise("Domino's PIZZA")).isEqualTo("dominos pizza");
        assertThat(MerchantDictionary.normalise("M&S")).isEqualTo("m and s");
        assertThat(MerchantDictionary.normalise("SWIGGY*BANGALORE 560001")).isEqualTo("swiggy bangalore 560001");
        assertThat(MerchantDictionary.key("  Big   Basket!! ")).isEqualTo("big-basket");
        assertThat(MerchantDictionary.key("x".repeat(80))).hasSize(60);
    }

    @Test
    void findsMerchantsAsWholeWordsOnly() {
        assertThat(dictionary.find("SWIGGY*BANGALORE").orElseThrow().entry().category())
                .isEqualTo(Category.FOOD_DELIVERY);
        assertThat(dictionary.find("STARBUCKS COFFEE MUMBAI").orElseThrow().entry().merchantNorm())
                .isEqualTo("starbucks");
        // "ola" must not match inside "cola" or "granola".
        assertThat(dictionary.find("granola cola shop")).isEmpty();
        assertThat(dictionary.find("")).isEmpty();
    }

    @Test
    void theLongestAliasWins() {
        String json = """
                {"merchants": [
                  {"name": "Tata", "merchant_norm": "tata", "category": "shopping", "aliases": ["tata"]},
                  {"name": "Tata 1mg", "merchant_norm": "tata-1mg", "category": "healthcare", "aliases": ["tata 1mg"]}
                ]}""";
        MerchantDictionary d = MerchantDictionary.parse(json);
        assertThat(d.find("TATA 1MG ORDER").orElseThrow().entry().merchantNorm()).isEqualTo("tata-1mg");
        assertThat(d.find("TATA CLIQ").orElseThrow().entry().merchantNorm()).isEqualTo("tata");
    }

    @Test
    void refusesAnAliasSharedByTwoMerchants() {
        String json = """
                {"merchants": [
                  {"name": "A", "merchant_norm": "a", "category": "shopping", "aliases": ["same"]},
                  {"name": "B", "merchant_norm": "b", "category": "dining", "aliases": ["Same"]}
                ]}""";
        assertThatThrownBy(() -> MerchantDictionary.parse(json)).hasMessageContaining("same");
    }
}
