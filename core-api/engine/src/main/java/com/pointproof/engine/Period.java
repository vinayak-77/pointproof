package com.pointproof.engine;

/** When a cap or milestone counter resets; {@code CARD_SETUP_WINDOW} is the first N days from the card open date. */
public enum Period {
    STATEMENT_CYCLE, CALENDAR_MONTH, CALENDAR_QUARTER, CARD_YEAR, CARD_SETUP_WINDOW
}
