package com.pointproof.engine;

/** A benefit with no stated rupee value, such as a membership. */
public record Benefit(String description) implements MilestoneReward {
}
