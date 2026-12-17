package com.pointproof.core.recommend;

import com.pointproof.engine.Period;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * When each reset period started, for one wallet card (F5-S3). Pure date arithmetic; the engine itself has no clock.
 *
 * <ul>
 *   <li>Statement cycle: starts the day after the statement date. A statement day past the month's end (31 in
 *       February) is the month's last day. With no statement day set, the calendar month.</li>
 *   <li>Calendar month and quarter: as named.</li>
 *   <li>Card year: from the anniversary month; with no anniversary set, the calendar year.</li>
 *   <li>Card setup window: never resets (the engine checks the window itself from the open date).</li>
 * </ul>
 *
 * @param statementDay 1 to 31, or null when not set
 * @param anniversaryMonth 1 to 12, or null when not set
 */
public record PeriodWindows(Integer statementDay, Integer anniversaryMonth) {

    /** The first day of the period of this kind that contains {@code date}. */
    public LocalDate start(Period period, LocalDate date) {
        return switch (period) {
            case STATEMENT_CYCLE -> statementDay == null ? date.withDayOfMonth(1) : cycleStart(date);
            case CALENDAR_MONTH -> date.withDayOfMonth(1);
            case CALENDAR_QUARTER -> LocalDate.of(date.getYear(), ((date.getMonthValue() - 1) / 3) * 3 + 1, 1);
            case CARD_YEAR -> cardYearStart(date);
            case CARD_SETUP_WINDOW -> LocalDate.MIN;
        };
    }

    /** Whether statement-cycle periods fall back to calendar months because no statement day is set. */
    public boolean cycleIsCalendarMonth() {
        return statementDay == null;
    }

    private LocalDate cycleStart(LocalDate date) {
        LocalDate statementThisMonth = statementDate(YearMonth.from(date));
        if (date.isAfter(statementThisMonth)) {
            return statementThisMonth.plusDays(1);
        }
        return statementDate(YearMonth.from(date).minusMonths(1)).plusDays(1);
    }

    private LocalDate statementDate(YearMonth month) {
        return month.atDay(Math.min(statementDay, month.lengthOfMonth()));
    }

    private LocalDate cardYearStart(LocalDate date) {
        int month = anniversaryMonth == null ? 1 : anniversaryMonth;
        LocalDate thisYear = LocalDate.of(date.getYear(), month, 1);
        return date.isBefore(thisYear) ? thisYear.minusYears(1) : thisYear;
    }
}
