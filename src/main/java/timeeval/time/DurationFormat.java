package timeeval.time;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads and writes durations as {@code 8h}, {@code 30m}, {@code 8h30m} or {@code 0}. */
public final class DurationFormat {

    /** Optional hours part, then optional minutes part: group 1 = hours, group 2 = minutes. */
    private static final Pattern PATTERN = Pattern.compile("(?:(\\d+)h)?(?:(\\d+)m)?");

    private DurationFormat() {
    }

    public static Duration parse(String text) {
        String t = text.trim();
        if (t.equals("0")) {
            return Duration.ZERO;
        }
        Matcher m = PATTERN.matcher(t);
        if (t.isEmpty() || !m.matches()) {
            throw new IllegalArgumentException("expected a duration like 8h, 30m or 8h30m but got '" + text + "'");
        }
        long hours = m.group(1) == null ? 0 : Long.parseLong(m.group(1));
        long minutes = m.group(2) == null ? 0 : Long.parseLong(m.group(2));
        return Duration.ofHours(hours).plusMinutes(minutes);
    }

    /** Formats as {@code 9h}, {@code 1h30m}, {@code 45m}, {@code 0h} or {@code -2h}; seconds are truncated. */
    public static String format(Duration d) {
        long total = d.toMinutes();
        String sign = total < 0 ? "-" : "";
        long abs = Math.abs(total);
        long h = abs / 60;
        long m = abs % 60;
        if (m == 0) {
            return sign + h + "h";
        }
        return sign + (h == 0 ? "" : h + "h") + m + "m";
    }
}
