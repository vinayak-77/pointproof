package com.pointproof.engine;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A better rate for purchases matching {@code when}.
 *
 * @param capKey key of the linked cap, or null
 */
public record Accelerator(
        String key,
        Condition when,
        @JsonProperty("earn") Boost boost,
        @JsonProperty("cap") String capKey) {
}
