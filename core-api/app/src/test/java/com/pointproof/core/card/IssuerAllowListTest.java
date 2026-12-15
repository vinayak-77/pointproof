package com.pointproof.core.card;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IssuerAllowListTest {

    private final IssuerAllowList allowList = new IssuerAllowList(List.of("demo-bank.example", "hdfcbank.com"));

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.demo-bank.example/cards/gold",
            "https://demo-bank.example/terms.pdf",
            "https://DEMO-BANK.EXAMPLE/terms.pdf",
            "https://www.demo-bank.example:443/cards",
            "https://www.hdfcbank.com/personal/pay/cards"})
    void allows(String url) {
        assertThat(allowList.isAllowed(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://www.demo-bank.example/cards/gold",
            "https://demo-bank.example.evil.com/cards",
            "https://evil-demo-bank.example/cards",
            "https://user@demo-bank.example/cards",
            "https://demo-bank.example:8443/cards",
            "file:///etc/passwd",
            "not a url",
            "https:///no-host"})
    void rejects(String url) {
        assertThat(allowList.isAllowed(url)).isFalse();
    }
}
