package com.pointproof.engine;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Test access to the shared {@code schema/} folder; its location comes from the Gradle test task. */
final class Fixtures {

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
}
