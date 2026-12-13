package com.pointproof.engine;

import java.util.EnumSet;
import java.util.Set;

/** Purchases matching {@code when} are removed from earn, milestones or both (absent in JSON means both). */
public record Exclusion(String key, Condition when, Set<ExclusionScope> excludesFrom) {

    public Exclusion {
        excludesFrom = excludesFrom == null || excludesFrom.isEmpty()
                ? Set.copyOf(EnumSet.allOf(ExclusionScope.class))
                : Set.copyOf(excludesFrom);
    }
}
