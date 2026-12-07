package timeeval.time.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;

/**
 * Identifies one concrete period: a date, an ISO week or a calendar month.
 * {@code start} and {@code end} are inclusive.
 */
public record PeriodKey(Period period, LocalDate start, LocalDate end, String label) implements Comparable<PeriodKey> {

    public static PeriodKey day(LocalDate date) {
        return new PeriodKey(Period.DAY, date, date, date.toString());
    }

    /** The Monday–Sunday week containing {@code date}, labelled by ISO week-based year, e.g. {@code 2026-W53}. */
    public static PeriodKey weekOf(LocalDate date) {
        LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        String label = String.format("%d-W%02d",
                monday.get(IsoFields.WEEK_BASED_YEAR), monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        return new PeriodKey(Period.WEEK, monday, monday.plusDays(6), label);
    }

    public static PeriodKey monthOf(LocalDate date) {
        YearMonth month = YearMonth.from(date);
        return new PeriodKey(Period.MONTH, month.atDay(1), month.atEndOfMonth(), month.toString());
    }

    public static PeriodKey of(Period period, LocalDate date) {
        return switch (period) {
            case DAY -> day(date);
            case WEEK -> weekOf(date);
            case MONTH -> monthOf(date);
        };
    }

    /** Number of calendar days in this period. */
    public int lengthInDays() {
        return (int) (end.toEpochDay() - start.toEpochDay()) + 1;
    }

    @Override
    public int compareTo(PeriodKey other) {
        int byPeriod = period.compareTo(other.period);
        return byPeriod != 0 ? byPeriod : start.compareTo(other.start);
    }
}
