package timeeval.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import timeeval.rules.StructuredFiles.Format;
import timeeval.time.model.Day;
import timeeval.time.model.TimeRange;

class InputLoaderTest {

    @Test
    void loadsYaml() throws Exception {
        List<Day> days = InputLoader.parse("""
                days:
                  - { date: 2026-12-07, weekday: MON, holiday: false, expected: 8h, window: "08:00-17:00" }
                  - { date: 2026-12-13, weekday: SUN, holiday: true, expected: 0 }
                attendance:
                  - { date: 2026-12-07, start: "12:30", end: "16:30" }
                  - { date: 2026-12-07, start: "07:00", end: "12:00" }
                """, Format.YAML);

        assertEquals(2, days.size());
        Day monday = days.get(0);
        assertEquals(LocalDate.of(2026, 12, 7), monday.date());
        assertEquals(Duration.ofHours(8), monday.expected());
        assertEquals(Optional.of(TimeRange.parse("08:00-17:00")), monday.window());
        assertEquals(List.of(TimeRange.parse("07:00-12:00"), TimeRange.parse("12:30-16:30")),
                monday.intervals(), "intervals are sorted by start");
        Day sunday = days.get(1);
        assertTrue(sunday.holiday());
        assertEquals(Optional.empty(), sunday.window());
        assertTrue(sunday.intervals().isEmpty());
    }

    @Test
    void loadsJson() throws Exception {
        List<Day> days = InputLoader.parse("""
                {"days": [{"date": "2026-12-07", "expected": "8h"}],
                 "attendance": [{"date": "2026-12-07", "start": "08:00", "end": "12:00"}]}
                """, Format.JSON);
        assertEquals(1, days.size());
        assertFalse(days.get(0).holiday());
    }

    @Test
    void reportsEveryProblemAtOnce() {
        var e = assertThrows(InputValidationException.class, () -> InputLoader.parse("""
                days:
                  - { date: 2026-12-07, weekday: TUE }
                  - { date: 2026-12-07 }
                  - { date: 2026-12-08, expected: 8x, window: "17:00-08:00" }
                attendance:
                  - { date: 2026-12-09, start: "08:00", end: "12:00" }
                  - { date: 2026-12-08, start: "08:00", end: "12:00" }
                  - { date: 2026-12-08, start: "11:00", end: "13:00" }
                  - { date: 2026-12-08, start: "14:00", end: "13:00" }
                """, Format.YAML));

        List<String> problems = e.problems();
        assertEquals(7, problems.size(), String.join("\n", problems));
        assertTrue(problems.get(0).contains("does not match date"));
        assertTrue(problems.get(1).contains("duplicate date"));
        assertTrue(problems.get(2).contains("expected"));
        assertTrue(problems.get(3).contains("window"));
        assertTrue(problems.get(4).contains("no daily information"));
        assertTrue(problems.get(5).contains("overlaps"));
        assertTrue(problems.get(6).contains("start before it ends"));
    }

    // ---- Weekly template ----

    private static final String TEMPLATE = """
            schedule:
              MON: { expected: 8h, window: "08:00-17:00" }
              TUE: { expected: 8h, window: "08:00-17:00" }
              WED: { expected: 8h, window: "08:00-17:00" }
              THU: { expected: 8h, window: "08:00-17:00" }
              FRIDAY: { expected: 6h, window: "08:00-14:00" }
            """;

    private static Day on(List<Day> days, String date) {
        return days.stream().filter(d -> d.date().toString().equals(date)).findFirst()
                .orElseThrow(() -> new AssertionError("no day " + date));
    }

    @Test
    void templateCreatesEveryDateInTheRangeIncludingDaysWithoutAttendance() throws Exception {
        List<Day> days = InputLoader.parse(TEMPLATE + """
                attendance:
                  - { date: 2026-12-07, start: "08:00", end: "12:00" }
                  - { date: 2026-12-13, start: "10:00", end: "11:00" }
                """, Format.YAML);
        assertEquals(7, days.size(), "Mon 7th to Sun 13th");
        Day tuesday = on(days, "2026-12-08");
        assertEquals(Duration.ofHours(8), tuesday.expected());
        assertEquals(Optional.of(TimeRange.parse("08:00-17:00")), tuesday.window());
        assertTrue(tuesday.intervals().isEmpty(), "a day without attendance still exists");
        assertEquals(Duration.ofHours(6), on(days, "2026-12-11").expected(), "FRIDAY spelled out works too");
        Day sunday = on(days, "2026-12-13");
        assertEquals(Duration.ZERO, sunday.expected(), "weekday left out of the template: no work expected");
        assertEquals(Optional.empty(), sunday.window());
    }

    @Test
    void holidaysExpectNoWork() throws Exception {
        List<Day> days = InputLoader.parse(TEMPLATE + """
                holidays: [2026-12-08, 2027-01-01]      # the second is outside the range: ignored
                attendance:
                  - { date: 2026-12-07, start: "08:00", end: "12:00" }
                  - { date: 2026-12-09, start: "08:00", end: "12:00" }
                """, Format.YAML);
        Day holiday = on(days, "2026-12-08");
        assertTrue(holiday.holiday());
        assertEquals(Duration.ZERO, holiday.expected());
        assertEquals(Optional.empty(), holiday.window());
        assertFalse(on(days, "2026-12-07").holiday());
        assertEquals(3, days.size());
    }

    @Test
    void explicitDaysOverrideTheTemplateFieldByField() throws Exception {
        List<Day> days = InputLoader.parse(TEMPLATE + """
                holidays: [2026-12-08, 2026-12-09]
                days:
                  - { date: 2026-12-07, expected: 4h }                     # half day, template window kept
                  - { date: 2026-12-08, expected: 2h }                     # holiday with some work expected
                  - { date: 2026-12-09, holiday: false }                   # not a holiday after all
                  - { date: 2026-12-10, window: none }                     # no window that day
                attendance:
                  - { date: 2026-12-11, start: "08:00", end: "12:00" }
                """, Format.YAML);
        assertEquals(Duration.ofHours(4), on(days, "2026-12-07").expected());
        assertEquals(Optional.of(TimeRange.parse("08:00-17:00")), on(days, "2026-12-07").window());
        assertTrue(on(days, "2026-12-08").holiday());
        assertEquals(Duration.ofHours(2), on(days, "2026-12-08").expected());
        assertFalse(on(days, "2026-12-09").holiday());
        assertEquals(Duration.ofHours(8), on(days, "2026-12-09").expected(), "back to the template");
        assertEquals(Optional.empty(), on(days, "2026-12-10").window());
        assertEquals(Duration.ofHours(8), on(days, "2026-12-10").expected());
    }

    @Test
    void fromAndToSetTheRange() throws Exception {
        List<Day> days = InputLoader.parse(TEMPLATE + """
                from: 2026-12-01
                to: 2026-12-31
                attendance:
                  - { date: 2026-12-07, start: "08:00", end: "12:00" }
                """, Format.YAML);
        assertEquals(31, days.size());
        assertEquals(LocalDate.of(2026, 12, 1), days.get(0).date());
    }

    @Test
    void reportsTemplateProblems() {
        var e = assertThrows(InputValidationException.class, () -> InputLoader.parse("""
                schedule:
                  MON: { expected: 8h }
                  MONDAY: { expected: 7h }
                  FUNDAY: { expected: 1h }
                  TUE: { expected: 8x }
                from: 2026-12-10
                to: 2026-12-11
                attendance:
                  - { date: 2026-12-07, start: "08:00", end: "12:00" }
                """, Format.YAML));
        List<String> problems = e.problems();
        assertEquals(4, problems.size(), String.join("\n", problems));
        assertTrue(problems.get(0).contains("MONDAY is given twice"));
        assertTrue(problems.get(1).contains("schedule.FUNDAY: unknown weekday"));
        assertTrue(problems.get(2).contains("schedule.TUE"));
        assertTrue(problems.get(3).contains("2026-12-07: outside the range"));
    }

    @Test
    void fromAndToNeedASchedule() {
        var e = assertThrows(InputValidationException.class, () -> InputLoader.parse("""
                from: 2026-12-01
                days:
                  - { date: 2026-12-07 }
                """, Format.YAML));
        assertTrue(e.problems().get(0).contains("only allowed together with a schedule"));
    }

    @Test
    void rejectsUnknownFields() {
        assertThrows(Exception.class, () -> InputLoader.parse("""
                days:
                  - { date: 2026-12-07, holidy: true }
                """, Format.YAML));
    }
}
