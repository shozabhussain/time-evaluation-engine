package timeeval.time;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import timeeval.time.model.TimeRange;

class TimeMathTest {

    private static final Optional<TimeRange> WINDOW = Optional.of(TimeRange.parse("08:00-17:00"));

    @Test
    void totalSumsIntervalsAndExcludesGaps() {
        var intervals = List.of(TimeRange.parse("08:00-12:00"), TimeRange.parse("12:30-17:00"));
        assertEquals(Duration.ofMinutes(8 * 60 + 30), TimeMath.total(intervals));
    }

    @Test
    void totalOfNoIntervalsIsZero() {
        assertEquals(Duration.ZERO, TimeMath.total(List.of()));
    }

    @ParameterizedTest(name = "{0} -> inside {1}m, outside {2}m")
    @CsvSource({
            "05:00-07:00, 0, 120",      // entirely before the window
            "07:00-09:00, 60, 60",      // straddles the window start
            "09:00-12:00, 180, 0",      // entirely inside
            "16:00-18:30, 60, 90",      // straddles the window end
            "18:00-20:00, 0, 120",      // entirely after
            "07:00-18:00, 540, 120",    // covers the whole window and more
            "08:00-17:00, 540, 0",      // exactly the window
    })
    void clipsAgainstTheExpectedWindow(String interval, int insideMinutes, int outsideMinutes) {
        var intervals = List.of(TimeRange.parse(interval));
        assertEquals(Duration.ofMinutes(insideMinutes), TimeMath.insideWindow(intervals, WINDOW));
        assertEquals(Duration.ofMinutes(outsideMinutes), TimeMath.outsideWindow(intervals, WINDOW));
    }

    @Test
    void withoutAWindowAllAttendanceIsOutside() {
        var intervals = List.of(TimeRange.parse("09:00-13:00"));
        assertEquals(Duration.ZERO, TimeMath.insideWindow(intervals, Optional.empty()));
        assertEquals(Duration.ofHours(4), TimeMath.outsideWindow(intervals, Optional.empty()));
    }

    @Test
    void outsideWindowAcrossSeveralIntervals() {
        var intervals = List.of(TimeRange.parse("07:00-12:00"), TimeRange.parse("12:30-17:30"));
        assertEquals(Duration.ofMinutes(90), TimeMath.outsideWindow(intervals, WINDOW));
    }

    @Test
    void withinAnArbitraryRange() {
        var intervals = List.of(TimeRange.parse("20:00-24:00"));
        assertEquals(Duration.ofHours(2), TimeMath.within(intervals, TimeRange.parse("22:00-24:00")));
    }
}
