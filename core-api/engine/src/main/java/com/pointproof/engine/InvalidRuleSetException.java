package com.pointproof.engine;

import java.util.List;

/** A rule set failed schema validation or a cross-field check. Lists every error found, not just the first. */
public class InvalidRuleSetException extends RuntimeException {

    private final List<String> errors;

    public InvalidRuleSetException(List<String> errors) {
        super("Invalid rule set: " + String.join("; ", errors));
        this.errors = List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
