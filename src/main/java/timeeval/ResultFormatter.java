package timeeval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import timeeval.time.DurationFormat;
import timeeval.time.model.WageResult;

/** Renders wage results as a text table or as JSON. */
public final class ResultFormatter {

    private ResultFormatter() {
    }

    /** A table sorted by period and date; zero values are left out unless {@code showZeros}. */
    public static String table(List<WageResult> results, boolean showZeros) {
        List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[] {"PERIOD", "KEY", "WAGE", "VALUE"});
        for (WageResult r : sorted(results)) {
            if (!showZeros && r.value().isZero()) {
                continue;
            }
            rows.add(new String[] {
                    r.period().period().name(),
                    r.period().label() + (r.partial() ? " (partial)" : ""),
                    r.wage(),
                    DurationFormat.format(r.value())});
        }
        // Column widths = longest cell per column, so the table lines up. Values are right-aligned.
        int[] widths = new int[4];
        for (String[] row : rows) {
            for (int i = 0; i < 4; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        StringBuilder out = new StringBuilder();
        for (String[] row : rows) {
            out.append(String.format("%-" + widths[0] + "s  %-" + widths[1] + "s  %-" + widths[2] + "s  %"
                    + widths[3] + "s%n", (Object[]) row));
        }
        if (rows.size() == 1) {
            out.append("(no non-zero wages; use --show-zeros to list them all)").append(System.lineSeparator());
        }
        return out.toString();
    }

    /** JSON with every result, zeros included, each value as whole minutes and as display text. */
    public static String json(List<WageResult> results) {
        List<Map<String, Object>> wages = sorted(results).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("period", r.period().period().name());
            m.put("key", r.period().label());
            m.put("start", r.period().start().toString());
            m.put("end", r.period().end().toString());
            m.put("partial", r.partial());
            m.put("wage", r.wage());
            m.put("minutes", r.value().toMinutes());
            m.put("display", DurationFormat.format(r.value()));
            return m;
        }).toList();
        try {
            return new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
                    .writeValueAsString(Map.of("wages", wages));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** By period kind, then period start; rules keep their evaluation order within a period. */
    private static List<WageResult> sorted(List<WageResult> results) {
        return results.stream().sorted((a, b) -> a.period().compareTo(b.period())).toList();
    }
}
