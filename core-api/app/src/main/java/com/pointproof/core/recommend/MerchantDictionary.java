package com.pointproof.core.recommend;

import com.pointproof.engine.Category;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * The curated list of common Indian merchants in {@code merchants/dictionary.json} (F5-S2). Matches the words of a
 * typed name or a statement line ("SWIGGY*BANGALORE 560001") against each merchant's aliases, as whole words, and
 * picks the longest alias found. Pure and immutable once loaded.
 */
public final class MerchantDictionary {

    public static final String RESOURCE = "merchants/dictionary.json";
    static final int MAX_KEY_LENGTH = 60;

    /** One merchant. {@code merchantNorm} is the key the engine's merchant conditions use. */
    public record Entry(String name, String merchantNorm, Category category, List<String> aliases) {
    }

    /** A dictionary hit and the alias that matched. */
    public record Match(Entry entry, String alias) {
    }

    private record Alias(String[] words, String text, Entry entry) {
    }

    private final List<Entry> entries;
    /** Aliases by their first word, longest alias first. */
    private final Map<String, List<Alias>> byFirstWord = new HashMap<>();

    MerchantDictionary(List<Entry> entries) {
        this.entries = List.copyOf(entries);
        Map<String, Entry> seen = new HashMap<>();
        for (Entry e : this.entries) {
            for (String raw : e.aliases()) {
                String alias = normalise(raw);
                if (alias.isEmpty()) {
                    throw new IllegalArgumentException("empty alias for " + e.name());
                }
                Entry other = seen.putIfAbsent(alias, e);
                if (other != null && other != e) {
                    throw new IllegalArgumentException("alias '" + alias + "' is used by " + other.name()
                            + " and " + e.name());
                }
                String[] words = alias.split(" ");
                byFirstWord.computeIfAbsent(words[0], k -> new ArrayList<>()).add(new Alias(words, alias, e));
            }
        }
        byFirstWord.values().forEach(list -> list.sort((a, b) -> b.text().length() - a.text().length()));
    }

    public static MerchantDictionary load() {
        try (InputStream in = MerchantDictionary.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(RESOURCE + " is missing");
            }
            return parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static MerchantDictionary parse(String json) {
        ObjectMapper mapper = JsonMapper.builder().build();
        JsonNode root = mapper.readTree(json);
        List<Entry> entries = new ArrayList<>();
        for (JsonNode m : root.path("merchants")) {
            List<String> aliases = new ArrayList<>();
            m.path("aliases").forEach(a -> aliases.add(a.asString()));
            String norm = m.path("merchant_norm").asString();
            if (!norm.matches("[a-z0-9][a-z0-9-]*")) {
                throw new IllegalArgumentException("bad merchant_norm: " + norm);
            }
            entries.add(new Entry(m.path("name").asString(), norm,
                    Category.valueOf(m.path("category").asString().toUpperCase(Locale.ROOT)), aliases));
        }
        return new MerchantDictionary(entries);
    }

    public List<Entry> entries() {
        return entries;
    }

    /**
     * Lower case; "&amp;" becomes "and", "+" becomes "plus"; apostrophes are dropped (so "Domino's" is "dominos");
     * every other character that is not a letter or digit becomes a space; runs of spaces become one.
     */
    public static String normalise(String text) {
        if (text == null) {
            return "";
        }
        String s = text.toLowerCase(Locale.ROOT)
                .replace("&", " and ")
                .replace("+", " plus ")
                .replaceAll("['’`]", "")
                .replaceAll("[^a-z0-9]+", " ")
                .strip();
        return s;
    }

    /** The normalised text as a key ("big basket" becomes "big-basket"), cut to 60 characters. */
    public static String key(String text) {
        String k = normalise(text).replace(' ', '-');
        if (k.length() > MAX_KEY_LENGTH) {
            k = k.substring(0, MAX_KEY_LENGTH).replaceAll("-+$", "");
        }
        return k;
    }

    /** The longest alias found as whole words in the text; on a tie, the one that starts first. */
    public Optional<Match> find(String text) {
        String normal = normalise(text);
        if (normal.isEmpty()) {
            return Optional.empty();
        }
        String[] words = normal.split(" ");
        Alias best = null;
        for (int i = 0; i < words.length; i++) {
            for (Alias alias : byFirstWord.getOrDefault(words[i], List.of())) {
                if (best != null && alias.text().length() <= best.text().length()) {
                    break; // sorted longest first, so nothing later in this list can win
                }
                if (startsAt(words, i, alias.words())) {
                    best = alias;
                    break;
                }
            }
        }
        return Optional.ofNullable(best).map(a -> new Match(a.entry(), a.text()));
    }

    private static boolean startsAt(String[] words, int at, String[] alias) {
        if (at + alias.length > words.length) {
            return false;
        }
        return Arrays.equals(words, at, at + alias.length, alias, 0, alias.length);
    }
}
