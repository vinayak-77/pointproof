package com.pointproof.core.recommend;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.engine.Period;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PeriodWindowsTest {

    static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void statementCycleStartsTheDayAfterTheStatementDate() {
        PeriodWindows w = new PeriodWindows(15, null);
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-03-15"))).isEqualTo(d("2027-02-16"));
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-03-16"))).isEqualTo(d("2027-03-16"));
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-01-02"))).isEqualTo(d("2026-12-16"));
    }

    @Test
    void aStatementDayPastTheMonthEndIsTheLastDay() {
        PeriodWindows w = new PeriodWindows(31, null);
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-03-01"))).isEqualTo(d("2027-03-01")); // after 28 Feb
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-02-28"))).isEqualTo(d("2027-02-01")); // after 31 Jan
    }

    @Test
    void withoutAStatementDayTheCycleIsTheCalendarMonth() {
        PeriodWindows w = new PeriodWindows(null, null);
        assertThat(w.cycleIsCalendarMonth()).isTrue();
        assertThat(w.start(Period.STATEMENT_CYCLE, d("2027-03-20"))).isEqualTo(d("2027-03-01"));
    }

    @Test
    void calendarPeriodsAndCardYear() {
        PeriodWindows w = new PeriodWindows(null, 6);
        assertThat(w.start(Period.CALENDAR_MONTH, d("2027-03-20"))).isEqualTo(d("2027-03-01"));
        assertThat(w.start(Period.CALENDAR_QUARTER, d("2027-08-20"))).isEqualTo(d("2027-07-01"));
        assertThat(w.start(Period.CARD_YEAR, d("2027-05-31"))).isEqualTo(d("2026-06-01"));
        assertThat(w.start(Period.CARD_YEAR, d("2027-06-01"))).isEqualTo(d("2027-06-01"));
        assertThat(new PeriodWindows(null, null).start(Period.CARD_YEAR, d("2027-05-31"))).isEqualTo(d("2027-01-01"));
        assertThat(w.start(Period.CARD_SETUP_WINDOW, d("2027-05-31"))).isEqualTo(LocalDate.MIN);
    }
}
