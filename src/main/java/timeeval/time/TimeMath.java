package timeeval.time;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import timeeval.time.model.TimeRange;

/** Interval arithmetic for one day's attendance. Intervals are assumed not to overlap each other. */
public final class TimeMath {

    private TimeMath() {
    }

    /** Sum of the intervals; gaps between them are not counted. */
    public static Duration total(List<TimeRange> intervals) {
        return minutes(intervals.stream().mapToInt(TimeRange::minutes).sum());
    }

    /** Attendance falling inside {@code range}. */
    public static Duration within(List<TimeRange> intervals, TimeRange range) {
        return minutes(intervals.stream().mapToInt(i -> i.overlapMinutes(range)).sum());
    }

    /** Attendance inside the expected window; zero when the day has no window. */
    public static Duration insideWindow(List<TimeRange> intervals, Optional<TimeRange> window) {
        return window.map(w -> within(intervals, w)).orElse(Duration.ZERO);
    }

    /** Attendance outside the expected window; all attendance when the day has no window. */
    public static Duration outsideWindow(List<TimeRange> intervals, Optional<TimeRange> window) {
        return total(intervals).minus(insideWindow(intervals, window));
    }

    private static Duration minutes(int minutes) {
        return Duration.ofMinutes(minutes);
    }
}
