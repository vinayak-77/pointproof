package com.pointproof.engine;

/** A card's base earn rate. */
public sealed interface EarnRate permits PointsPerAmount, Percent {
}
