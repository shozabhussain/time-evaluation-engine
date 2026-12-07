package timeeval.time;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import timeeval.rules.StructuredFiles;
import timeeval.time.model.Day;
import timeeval.time.model.TimeRange;

/**
 * Loads and validates attendance input. Daily information can be given per date, as in the assignment:
 * <pre>
 * days:        # daily information
 *   - { date: 2026-12-07, weekday: MON, holiday: false, expected: 8h, window: "08:00-17:00" }
 * attendance:  # attendance intervals
 *   - { date: 2026-12-07, start: "07:00", end: "12:00" }
 * </pre>
 * or as a weekly template, with a holiday list and per-date exceptions:
 * <pre>
 * schedule:    # applies to every date by weekday; a weekday left out expects no work
 *   MON: { expected: 8h, window: "08:00-17:00" }
 *   ...
 * holidays: [2026-12-25]               # holidays expect no work unless a days entry says otherwise
 * from: 2026-12-01                     # optional; default: first date in days/attendance
 * to: 2026-12-31                       # optional; default: last date in days/attendance
 * days:                                # optional exceptions; each field given wins over the template
 *   - { date: 2026-12-24, expected: 4h, window: "08:00-12:00" }
 * attendance: [...]
 * </pre>
 * With a schedule, every date from {@code from} to {@code to} becomes a day, including days without attendance,
 * so weeks are not wrongly partial and rules such as undertime see the days not worked.
 *
 * <p>All problems are collected and reported together.
 */
public final class InputLoader {

    /**
     * File layout, filled in by Jackson. Fields are plain strings (not LocalDate, Duration, ...) on purpose:
     * Jackson would stop at the first bad value with a technical message, whereas parsing them ourselves in
     * {@link #validate} lets us report every problem, each with its position in the file.
     */
    public record InputFile(
            Map<String, TemplateEntry> schedule,
            List<String> holidays,
            String from,
            String to,
            List<DayEntry> days,
            List<AttendanceEntry> attendance) {
    }

    /** One weekday of the weekly template. */
    public record TemplateEntry(String expected, String window) {
    }

    public record DayEntry(String date, String weekday, Boolean holiday, String expected, String window) {
    }

    public record AttendanceEntry(String date, String start, String end) {
    }

    /** Parsed template for one weekday. */
    private record Template(Duration expected, Optional<TimeRange> window) {
    }

    /**
     * Parsed explicit {@code days} entry. A null field means "not given here", so the value comes from the holiday
     * rule or the template instead.
     */
    private record Override(Boolean holiday, Duration expected, Optional<TimeRange> window) {
    }

    private static final Template NO_WORK = new Template(Duration.ZERO, Optional.empty());

    private InputLoader() {
    }

    public static List<Day> load(Path path) throws IOException {
        return validate(StructuredFiles.read(path, InputFile.class));
    }

    public static List<Day> parse(String content, StructuredFiles.Format format) throws IOException {
        return validate(StructuredFiles.read(content, format, InputFile.class));
    }

    /**
     * Turns the raw file into validated {@link Day}s, sorted by date:
     * <ol>
     *   <li>parse the weekly template and the holiday list, if any</li>
     *   <li>parse the explicit {@code days} entries</li>
     *   <li>parse the attendance intervals, per date, checking overlaps</li>
     *   <li>decide which dates exist: the explicit days, or with a template every date in the range</li>
     *   <li>resolve each date's fields: explicit entry, else holiday (no work), else template</li>
     * </ol>
     */
    public static List<Day> validate(InputFile file) {
        List<String> errors = new ArrayList<>();

        // Step 1: weekly template (null when the file has none) and holidays.
        Map<DayOfWeek, Template> schedule = file.schedule() == null ? null : parseSchedule(file.schedule(), errors);
        Set<LocalDate> holidays = new HashSet<>();
        List<String> holidayList = file.holidays() == null ? List.of() : file.holidays();
        for (int i = 0; i < holidayList.size(); i++) {
            LocalDate date = parseDate(holidayList.get(i), "holidays[" + i + "]", errors);
            if (date != null) {
                holidays.add(date);
            }
        }

        // Step 2: explicit daily information. On a problem, record it and carry on with the next field or entry.
        Map<LocalDate, Override> overrides = new LinkedHashMap<>();
        List<DayEntry> days = file.days() == null ? List.of() : file.days();
        for (int i = 0; i < days.size(); i++) {
            DayEntry entry = days.get(i);
            String where = "days[" + i + "]";
            LocalDate date = parseDate(entry.date(), where, errors);
            if (date == null) {
                continue;
            }
            where += " (" + date + ")";
            if (overrides.containsKey(date)) {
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
            Duration expected = null;
            if (entry.expected() != null) {
                try {
                    expected = DurationFormat.parse(entry.expected());
                } catch (IllegalArgumentException e) {
                    errors.add(where + ": expected: " + e.getMessage());
                }
            }
            Optional<TimeRange> window = null;
            if (entry.window() != null) {
                try {
                    window = parseWindow(entry.window());
                } catch (IllegalArgumentException e) {
                    errors.add(where + ": window: " + e.getMessage());
                }
            }
            overrides.put(date, new Override(entry.holiday(), expected, window));
        }

        // Step 3: attendance intervals, collected per date and checked for overlaps with the same date's others.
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
            // Without a template, only dates listed under `days` exist.
            if (schedule == null && !overrides.containsKey(date)) {
                errors.add(where + ": no daily information for this date (add a days entry, or use a schedule)");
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

        // Step 4: which dates exist.
        Set<LocalDate> dates = new TreeSet<>(overrides.keySet());
        if (schedule == null) {
            if (file.from() != null || file.to() != null) {
                errors.add("from/to: only allowed together with a schedule");
            }
        } else {
            TreeSet<LocalDate> mentioned = new TreeSet<>(overrides.keySet());
            mentioned.addAll(intervals.keySet());
            LocalDate from = file.from() != null ? parseDate(file.from(), "from", errors)
                    : mentioned.isEmpty() ? null : mentioned.first();
            LocalDate to = file.to() != null ? parseDate(file.to(), "to", errors)
                    : mentioned.isEmpty() ? null : mentioned.last();
            if (from != null && to != null) {
                if (from.isAfter(to)) {
                    errors.add("from " + from + " is after to " + to);
                } else {
                    for (LocalDate date : mentioned) {
                        if (date.isBefore(from) || date.isAfter(to)) {
                            errors.add(date + ": outside the range from " + from + " to " + to);
                        }
                    }
                    for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                        dates.add(d);
                    }
                }
            }
        }

        // Only build Days when everything is valid, so the evaluator never sees half-valid input.
        if (!errors.isEmpty()) {
            throw new InputValidationException(errors);
        }

        // Step 5: resolve each date's fields. Precedence: explicit days entry, then holiday, then template.
        List<Day> result = new ArrayList<>();
        for (LocalDate date : dates) {
            Override explicit = overrides.get(date);
            boolean holiday = explicit != null && explicit.holiday() != null ? explicit.holiday() : holidays.contains(date);
            Template base = holiday || schedule == null ? NO_WORK : schedule.getOrDefault(date.getDayOfWeek(), NO_WORK);
            Duration expected = explicit != null && explicit.expected() != null ? explicit.expected() : base.expected();
            Optional<TimeRange> window = explicit != null && explicit.window() != null ? explicit.window() : base.window();
            result.add(new Day(date, holiday, expected, window, intervals.getOrDefault(date, List.of())));
        }
        return result;
    }

    /** Parses {@code schedule:}; keys are weekdays (MON or MONDAY, any case). */
    private static Map<DayOfWeek, Template> parseSchedule(Map<String, TemplateEntry> raw, List<String> errors) {
        Map<DayOfWeek, Template> schedule = new EnumMap<>(DayOfWeek.class);
        for (var entry : raw.entrySet()) {
            String where = "schedule." + entry.getKey();
            Optional<DayOfWeek> weekday = parseWeekday(entry.getKey());
            if (weekday.isEmpty()) {
                errors.add(where + ": unknown weekday");
                continue;
            }
            if (schedule.containsKey(weekday.get())) {
                errors.add(where + ": " + weekday.get() + " is given twice");
                continue;
            }
            TemplateEntry value = entry.getValue() == null ? new TemplateEntry(null, null) : entry.getValue();
            try {
                Duration expected = value.expected() == null ? Duration.ZERO : DurationFormat.parse(value.expected());
                Optional<TimeRange> window = value.window() == null ? Optional.empty() : parseWindow(value.window());
                schedule.put(weekday.get(), new Template(expected, window));
            } catch (IllegalArgumentException e) {
                errors.add(where + ": " + e.getMessage());
            }
        }
        return schedule;
    }

    /** {@code "08:00-17:00"}, or {@code ""} / {@code "none"} for explicitly no window. */
    private static Optional<TimeRange> parseWindow(String text) {
        String t = text.trim();
        return t.isEmpty() || t.equalsIgnoreCase("none") ? Optional.empty() : Optional.of(TimeRange.parse(t));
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
