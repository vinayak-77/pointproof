package com.pointproof.engine;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns rule set JSON into a {@link RuleSet}: validates it against {@code schema/reward-rules.schema.json}, maps it,
 * then runs the cross-field checks the schema cannot express. Thread-safe; create once and reuse.
 */
public final class RuleSetParser {

    /** Packaged from {@code schema/} by the engine's Gradle build. */
    private static final String SCHEMA_RESOURCE = "reward-rules.schema.json";

    private final JsonMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();
    private final Schema schema;

    public RuleSetParser() {
        try (InputStream in = RuleSetParser.class.getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Schema resource " + SCHEMA_RESOURCE + " is not on the classpath");
            }
            schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read schema " + SCHEMA_RESOURCE, e);
        }
    }

    /** @throws InvalidRuleSetException listing every schema error, or else every cross-field error */
    public RuleSet parse(String json) {
        JsonNode tree;
        try {
            tree = mapper.readTree(json);
        } catch (JacksonException e) {
            throw new InvalidRuleSetException(List.of("not valid JSON: " + e.getOriginalMessage()));
        }

        List<Error> schemaErrors = schema.validate(tree);
        if (!schemaErrors.isEmpty()) {
            throw new InvalidRuleSetException(schemaErrors.stream().map(Error::toString).toList());
        }

        RuleSet rules = mapper.treeToValue(tree, RuleSet.class);
        List<String> errors = crossFieldErrors(rules);
        if (!errors.isEmpty()) {
            throw new InvalidRuleSetException(errors);
        }
        return rules;
    }

    private static List<String> crossFieldErrors(RuleSet rules) {
        List<String> errors = new ArrayList<>();
        checkUniqueKeys(rules, errors);
        checkLinkedCaps(rules, errors);
        checkRatesMatchRewardUnit(rules, errors);
        checkWholePoints(rules, errors);
        return errors;
    }

    private static void checkUniqueKeys(RuleSet rules, List<String> errors) {
        List<String> keys = Stream.of(
                        Stream.of(rules.earn().key()),
                        keys(rules.accelerators(), Accelerator::key),
                        keys(rules.caps(), Cap::key),
                        keys(rules.exclusions(), Exclusion::key),
                        keys(rules.milestones(), Milestone::key),
                        keys(rules.redemption(), Redemption::key),
                        Stream.ofNullable(rules.fees()).map(Fees::key),
                        keys(rules.notModelled(), NotModelled::key))
                .flatMap(Function.identity())
                .toList();
        Map<String, Integer> counts = new LinkedHashMap<>();
        keys.forEach(key -> counts.merge(key, 1, Integer::sum));
        counts.forEach((key, count) -> {
            if (count > 1) {
                errors.add("key '" + key + "' is used by " + count + " rules; keys must be unique");
            }
        });
    }

    private static <T> Stream<String> keys(List<T> rules, Function<T, String> key) {
        return rules.stream().map(key);
    }

    private static void checkLinkedCaps(RuleSet rules, List<String> errors) {
        Map<String, Cap> capsByKey = new HashMap<>();
        rules.caps().forEach(cap -> capsByKey.putIfAbsent(cap.key(), cap));
        for (Accelerator accelerator : rules.accelerators()) {
            if (accelerator.capKey() == null) {
                continue;
            }
            Cap cap = capsByKey.get(accelerator.capKey());
            if (cap == null) {
                errors.add("accelerator '" + accelerator.key() + "' names cap '" + accelerator.capKey()
                        + "', which does not exist");
            } else if (cap.when() != null) {
                errors.add("cap '" + cap.key() + "' is linked to accelerator '" + accelerator.key()
                        + "' and must not have its own when");
            }
        }
    }

    private static void checkRatesMatchRewardUnit(RuleSet rules, List<String> errors) {
        RewardUnit unit = rules.rewardUnit();
        Earn earn = rules.earn();
        if (earn.rate() instanceof Percent && unit != RewardUnit.CASHBACK) {
            errors.add("earn '" + earn.key() + "' is a percent rate, allowed only on cashback cards");
        }
        if (earn.rate() instanceof PointsPerAmount && unit != RewardUnit.POINTS) {
            errors.add("earn '" + earn.key() + "' is points_per_amount, allowed only on points cards");
        }
        for (Accelerator accelerator : rules.accelerators()) {
            if (accelerator.boost() instanceof Percent && unit != RewardUnit.CASHBACK) {
                errors.add("accelerator '" + accelerator.key() + "' is a percent rate, allowed only on cashback cards");
            }
        }
    }

    private static void checkWholePoints(RuleSet rules, List<String> errors) {
        if (rules.rewardUnit() != RewardUnit.POINTS) {
            return;
        }
        for (Cap cap : rules.caps()) {
            if (!isWhole(cap.limit())) {
                errors.add("cap '" + cap.key() + "' has limit " + cap.limit().toPlainString()
                        + "; a points limit must be a whole number");
            }
        }
        for (Milestone milestone : rules.milestones()) {
            if (milestone.reward() instanceof Bonus bonus && !isWhole(bonus.amount())) {
                errors.add("milestone '" + milestone.key() + "' has bonus " + bonus.amount().toPlainString()
                        + "; a points bonus must be a whole number");
            }
        }
    }

    private static boolean isWhole(BigDecimal value) {
        return value.signum() == 0 || value.stripTrailingZeros().scale() <= 0;
    }
}
