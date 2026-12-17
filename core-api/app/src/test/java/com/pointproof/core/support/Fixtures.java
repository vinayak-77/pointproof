package com.pointproof.core.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Fictional Demo Bank fixtures: schema examples and the normalised Gold page with its extraction. */
public final class Fixtures {

    private Fixtures() {
    }

    /** A file from {@code schema/examples/}, for example {@code demo-bank-gold.json}. */
    public static String example(String fileName) {
        String dir = System.getProperty("schemaDir");
        try {
            return Files.readString(Path.of(dir, "examples", fileName));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A test resource, for example {@code demo-bank/gold-features.txt}. */
    public static String resource(String path) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/" + path)) {
            if (in == null) {
                throw new IllegalStateException("missing test resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
