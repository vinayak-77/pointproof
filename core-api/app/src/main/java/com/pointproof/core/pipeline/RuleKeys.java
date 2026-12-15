package com.pointproof.core.pipeline;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** Every rule key in a rule set JSON, in document order: the unit a reviewer approves (F2 D7). */
public final class RuleKeys {

    private static final List<String> LISTS =
            List.of("accelerators", "caps", "exclusions", "milestones", "redemption");

    private RuleKeys() {
    }

    public static List<String> of(JsonNode rules) {
        List<String> keys = new ArrayList<>();
        addKey(keys, rules.path("earn"));
        for (String list : LISTS) {
            for (JsonNode item : rules.path(list)) {
                addKey(keys, item);
            }
        }
        addKey(keys, rules.path("fees"));
        for (JsonNode item : rules.path("not_modelled")) {
            addKey(keys, item);
        }
        return keys;
    }

    private static void addKey(List<String> keys, JsonNode node) {
        JsonNode key = node.path("key");
        if (key.isString() && !keys.contains(key.asString())) {
            keys.add(key.asString());
        }
    }
}
