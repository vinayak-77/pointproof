package com.pointproof.engine;

/** Where fractional rewards are floored: on each purchase, or once on the statement cycle total. */
public enum Rounding {
    FLOOR_PER_TXN, FLOOR_ON_CYCLE_TOTAL
}
