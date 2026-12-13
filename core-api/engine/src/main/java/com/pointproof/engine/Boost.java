package com.pointproof.engine;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/** An accelerator's better rate. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Multiplier.class, name = "multiplier"),
    @JsonSubTypes.Type(value = Percent.class, name = "percent")
})
public sealed interface Boost permits Multiplier, Percent {
}
