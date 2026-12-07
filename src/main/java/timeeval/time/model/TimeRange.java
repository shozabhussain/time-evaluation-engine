package timeeval.time.model;

/**
 * A half-open range of minutes within one day, {@code [start, end)}.
 * Minutes run from 0 (00:00) to 1440 (24:00); 24:00 is accepted as an end time only.
 */
public record TimeRange(int startMinute, int endMinute) {
    // Times are stored as minutes since midnight (08:30 = 510) rather than LocalTime, because LocalTime cannot
    // represent 24:00, and plain ints make overlap arithmetic trivial. "Half-open" means the end minute itself is
    // not included, so 08:00-12:00 and 12:00-13:00 touch but do not overlap.

    public static final int MINUTES_PER_DAY = 24 * 60;

    public TimeRange {
        if (startMinute < 0 || endMinute > MINUTES_PER_DAY) {
            throw new IllegalArgumentException("time range outside 00:00-24:00: "
                    + format(startMinute) + "-" + format(endMinute));
        }
        if (startMinute >= endMinute) {
            throw new IllegalArgumentException("time range must start before it ends: "
                    + format(startMinute) + "-" + format(endMinute));
        }
    }

    /** Parses {@code "08:00-17:00"}. */
    public static TimeRange parse(String text) {
        String[] parts = text.trim().split("-");
        if (parts.length != 2) {
            throw new IllegalArgumentException("expected HH:MM-HH:MM but got '" + text + "'");
        }
        return of(parts[0], parts[1]);
    }

    public static TimeRange of(String start, String end) {
        return new TimeRange(parseTime(start), parseTime(end));
    }

    /** Parses {@code "HH:MM"} into minutes since midnight; {@code "24:00"} gives 1440. */
    public static int parseTime(String text) {
        String t = text.trim();
        if (!t.matches("\\d{1,2}:\\d{2}")) {
            throw new IllegalArgumentException("expected HH:MM but got '" + text + "'");
        }
        int hours = Integer.parseInt(t.substring(0, t.indexOf(':')));
        int minutes = Integer.parseInt(t.substring(t.indexOf(':') + 1));
        if (minutes > 59 || hours > 24 || (hours == 24 && minutes != 0)) {
            throw new IllegalArgumentException("invalid time '" + text + "'");
        }
        return hours * 60 + minutes;
    }

    public static String format(int minute) {
        return String.format("%02d:%02d", minute / 60, minute % 60);
    }

    public int minutes() {
        return endMinute - startMinute;
    }

    /**
     * Minutes this range shares with {@code other}; 0 if they don't overlap. The shared part starts at the later of
     * the two starts and ends at the earlier of the two ends; if that is negative, there is no overlap.
     * Example: 07:00-09:00 and 08:00-17:00 share 08:00-09:00, i.e. 60 minutes.
     */
    public int overlapMinutes(TimeRange other) {
        return Math.max(0, Math.min(endMinute, other.endMinute) - Math.max(startMinute, other.startMinute));
    }

    public boolean overlaps(TimeRange other) {
        return overlapMinutes(other) > 0;
    }

    @Override
    public String toString() {
        return format(startMinute) + "-" + format(endMinute);
    }
}
