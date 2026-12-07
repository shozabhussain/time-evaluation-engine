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

    @Test
    void rejectsUnknownFields() {
        assertThrows(Exception.class, () -> InputLoader.parse("""
                days:
                  - { date: 2026-12-07, holidy: true }
                """, Format.YAML));
    }
}
