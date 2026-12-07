package timeeval.time;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import timeeval.rules.StructuredFiles;
import timeeval.time.model.Day;
import timeeval.time.model.TimeRange;

/**
 * Loads and validates attendance input. The file has two sections, as in the assignment:
 * <pre>
 * days:        # daily information
 *   - { date: 2026-12-07, weekday: MON, holiday: false, expected: 8h, window: "08:00-17:00" }
 * attendance:  # attendance intervals
 *   - { date: 2026-12-07, start: "07:00", end: "12:00" }
 * </pre>
 * All problems are collected and reported together.
 */
public final class InputLoader {

    /**
     * File layout, filled in by Jackson. Fields are plain strings (not LocalDate, Duration, ...) on purpose:
     * Jackson would stop at the first bad value with a technical message, whereas parsing them ourselves in
     * {@link #validate} lets us report every problem, each with its position in the file.
     */
    public record InputFile(List<DayEntry> days, List<AttendanceEntry> attendance) {
    }

    public record DayEntry(String date, String weekday, Boolean holiday, String expected, String window) {
    }

    public record AttendanceEntry(String date, String start, String end) {
    }

    private InputLoader() {
    }

    public static List<Day> load(Path path) throws IOException {
        return validate(StructuredFiles.read(path, InputFile.class));
    }

    public static List<Day> parse(String content, StructuredFiles.Format format) throws IOException {
        return validate(StructuredFiles.read(content, format, InputFile.class));
    }

    /**
     * Turns the raw file into validated {@link Day}s, sorted by date. Works in two passes: first the daily
     * information (so we know which dates exist), then the attendance intervals, which must refer to those dates.
     */
    public static List<Day> validate(InputFile file) {
        List<String> errors = new ArrayList<>();
        // Parsed daily information, per date.
        Map<LocalDate, DayEntry> dayEntries = new LinkedHashMap<>();
        Map<LocalDate, Optional<TimeRange>> windows = new HashMap<>();
        Map<LocalDate, Duration> expected = new HashMap<>();

        // Pass 1: daily information. On a problem, record it and carry on with the next field or entry.
        List<DayEntry> days = file.days() == null ? List.of() : file.days();
        for (int i = 0; i < days.size(); i++) {
            DayEntry entry = days.get(i);
            String where = "days[" + i + "]";
            LocalDate date = parseDate(entry.date(), where, errors);
            if (date == null) {
                continue;
            }
            where += " (" + date + ")";
            if (dayEntries.putIfAbsent(date, entry) != null) {
                errors.add(where + ": duplicate date");
                continue;
            }
            if (entry.weekday() != null) {
                Optional<DayOfWeek> weekday = parseWeekday(entry.weekday());
                if (weekday.isEmpty()) {
                    errors.add(where + ": unknown weekday '" + entry.weekday() + "'");
                } else if (weekday.get() != date.getDayOfWeek()) {
                    errors.add(where + ": weekday " + entry.weekday() + " does not match date, which is a "
                            + date.getDayOfWeek());
                }
            }
            try {
                expected.put(date, entry.expected() == null ? Duration.ZERO : DurationFormat.parse(entry.expected()));
            } catch (IllegalArgumentException e) {
                errors.add(where + ": expected: " + e.getMessage());
            }
            try {
                windows.put(date, entry.window() == null || entry.window().isBlank()
                        ? Optional.empty()
                        : Optional.of(TimeRange.parse(entry.window())));
            } catch (IllegalArgumentException e) {
                errors.add(where + ": window: " + e.getMessage());
            }
        }

        // Pass 2: attendance intervals, collected per date and checked for overlaps with the same date's others.
        Map<LocalDate, List<TimeRange>> intervals = new HashMap<>();
        List<AttendanceEntry> attendance = file.attendance() == null ? List.of() : file.attendance();
        for (int i = 0; i < attendance.size(); i++) {
            AttendanceEntry entry = attendance.get(i);
            String where = "attendance[" + i + "]";
            LocalDate date = parseDate(entry.date(), where, errors);
            if (date == null) {
                continue;
            }
            where += " (" + date + ")";
            if (!dayEntries.containsKey(date)) {
                errors.add(where + ": no daily information for this date");
                continue;
            }
            TimeRange range;
            try {
                if (entry.start() == null || entry.end() == null) {
                    throw new IllegalArgumentException("start and end are required");
                }
                range = TimeRange.of(entry.start(), entry.end());
            } catch (IllegalArgumentException e) {
                errors.add(where + ": " + e.getMessage());
                continue;
            }
            List<TimeRange> sameDay = intervals.computeIfAbsent(date, d -> new ArrayList<>());
            for (TimeRange other : sameDay) {
                if (other.overlaps(range)) {
                    errors.add(where + ": interval " + range + " overlaps " + other);
                }
            }
            sameDay.add(range);
        }

        // Only build Days when everything is valid, so the evaluator never sees half-valid input.
        if (!errors.isEmpty()) {
            throw new InputValidationException(errors);
        }
        return dayEntries.keySet().stream()
                .sorted()
                .map(date -> new Day(
                        date,
                        Boolean.TRUE.equals(dayEntries.get(date).holiday()),
                        expected.get(date),
                        windows.get(date),
                        intervals.getOrDefault(date, List.of())))
                .toList();
    }

    private static LocalDate parseDate(String text, String where, List<String> errors) {
        if (text == null) {
            errors.add(where + ": date is required");
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            errors.add(where + ": invalid date '" + text + "' (expected YYYY-MM-DD)");
            return null;
        }
    }

    /** Accepts {@code MON} or {@code MONDAY}, any case. */
    static Optional<DayOfWeek> parseWeekday(String text) {
        String t = text.trim().toUpperCase(Locale.ROOT);
        for (DayOfWeek d : DayOfWeek.values()) {
            if (d.name().equals(t) || d.name().substring(0, 3).equals(t)) {
                return Optional.of(d);
            }
        }
        return Optional.empty();
    }
}
