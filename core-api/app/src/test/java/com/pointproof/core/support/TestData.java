package com.pointproof.core.support;

/** Fictional Demo Bank requests shared by integration tests. */
public final class TestData {

    private TestData() {
    }

    public static final String GOLD_CARD = """
            {"slug": "demo-bank-gold", "issuer": "Demo Bank", "name": "Demo Bank Gold", "network": "visa",
             "urls": [{"url": "https://www.demo-bank.example/cards/gold"},
                      {"url": "https://www.demo-bank.example/docs/gold-mitc.pdf", "kind_hint": "pdf"}]}""";
}
