package timeeval.time.model;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * One day of validated input: the daily information plus that day's attendance intervals,
 * sorted by start time.
 */
public record Day(
        LocalDate date,
        boolean holiday,
        Duration expected,
        Optional<TimeRange> window,
        List<TimeRange> intervals) {

    public Day {
        intervals = intervals.stream().sorted(Comparator.comparingInt(TimeRange::startMinute)).toList();
    }

    public DayOfWeek weekday() {
        return date.getDayOfWeek();
    }
}
