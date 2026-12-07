package timeeval.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import timeeval.time.model.PeriodKey;
import timeeval.time.model.TimeRange;

/** Tests for durations, time ranges and period keys. */
class ModelTest {

    @ParameterizedTest
    @CsvSource({"8h, 480", "30m, 30", "8h30m, 510", "0, 0", "0h, 0"})
    void parsesDurations(String text, int minutes) {
        assertEquals(Duration.ofMinutes(minutes), DurationFormat.parse(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "8", "8x", "h", "1.5h", "-1h"})
    void rejectsMalformedDurations(String text) {
        assertThrows(IllegalArgumentException.class, () -> DurationFormat.parse(text));
    }

    @ParameterizedTest
    @CsvSource({"540, 9h", "90, 1h30m", "45, 45m", "0, 0h", "-120, -2h"})
    void formatsDurations(int minutes, String expected) {
        assertEquals(expected, DurationFormat.format(Duration.ofMinutes(minutes)));
    }

    @Test
    void timeRangeAcceptsMidnightAsEnd() {
        assertEquals(120, TimeRange.parse("22:00-24:00").minutes());
    }

    @ParameterizedTest
    @ValueSource(strings = {"17:00-08:00", "08:00-08:00", "24:00-24:00", "25:00-26:00", "8-17", "08:60-09:00"})
    void timeRangeRejectsInvalidRanges(String text) {
        assertThrows(IllegalArgumentException.class, () -> TimeRange.parse(text));
    }

    @Test
    void weekRunsMondayToSunday() {
        PeriodKey week = PeriodKey.weekOf(LocalDate.of(2026, 12, 10)); // a Thursday
        assertEquals(LocalDate.of(2026, 12, 7), week.start());
        assertEquals(LocalDate.of(2026, 12, 13), week.end());
        assertEquals("2026-W50", week.label());
    }

    @Test
    void weekSpanningNewYearUsesWeekBasedYear() {
        PeriodKey fromDecember = PeriodKey.weekOf(LocalDate.of(2026, 12, 31));
        PeriodKey fromJanuary = PeriodKey.weekOf(LocalDate.of(2027, 1, 3));
        assertEquals(fromDecember, fromJanuary);
        assertEquals("2026-W53", fromDecember.label());
        assertEquals(LocalDate.of(2026, 12, 28), fromDecember.start());
    }

    @Test
    void monthIsTheCalendarMonth() {
        PeriodKey month = PeriodKey.monthOf(LocalDate.of(2028, 2, 15));
        assertEquals("2028-02", month.label());
        assertEquals(29, month.lengthInDays());
    }
}
