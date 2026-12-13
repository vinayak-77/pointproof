package com.pointproof.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Test access to the shared {@code schema/} folder (its location comes from the Gradle test task),
 * the three fictional cards, and purchases built from them.
 */
final class Fixtures {

    static final String DEFAULT_MERCHANT = "demo-merchant";
    static final LocalDate DEFAULT_DATE = LocalDate.of(2027, 1, 15);

    private static final RuleSetParser PARSER = new RuleSetParser();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Fixtures() {
    }

    static Path schemaDir() {
        String dir = System.getProperty("schemaDir");
        if (dir == null || dir.isBlank()) {
            throw new IllegalStateException("System property schemaDir is not set; run the tests through Gradle");
        }
        return Path.of(dir);
    }

    /** Reads a fixture from {@code schema/examples/}, for example {@code demo-bank-gold.json}. */
    static String read(String fileName) {
        Path file = schemaDir().resolve("examples").resolve(fileName);
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read fixture " + file, e);
        }
    }

    static RuleSetParser parser() {
        return PARSER;
    }

    /**
     * Parses a fixture after {@code change} edits its JSON tree, so a test can vary one rule and still go through
     * schema validation and the parser's checks.
     */
    static RuleSet parseModified(String fileName, Consumer<ObjectNode> change) {
        ObjectNode tree = (ObjectNode) JSON.readTree(read(fileName));
        change.accept(tree);
        return PARSER.parse(JSON.writeValueAsString(tree));
    }

    static RuleSet gold() {
        return PARSER.parse(read("demo-bank-gold.json"));
    }

    static RuleSet cashback() {
        return PARSER.parse(read("demo-cashback.json"));
    }

    static RuleSet percentBack() {
        return PARSER.parse(read("demo-percent-back.json"));
    }

    /** A domestic online purchase at {@code demo-merchant} on 2027-01-15. */
    static Purchase purchase(Category category, String amount) {
        return purchaseAt(category, amount, DEFAULT_MERCHANT);
    }

    static Purchase purchaseAt(Category category, String amount, String merchant) {
        return new Purchase(category, merchant, new BigDecimal(amount), DEFAULT_DATE, Channel.ONLINE, false);
    }

    static Purchase international(Category category, String amount) {
        return new Purchase(category, DEFAULT_MERCHANT, new BigDecimal(amount), DEFAULT_DATE, Channel.ONLINE, true);
    }
}
