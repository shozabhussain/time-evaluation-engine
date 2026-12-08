package timeeval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import timeeval.time.DurationFormat;
import timeeval.time.model.Period;
import timeeval.time.model.PeriodKey;
import timeeval.time.model.WageResult;

/**
 * Renders wage results. The engine's results are always the same list of (period, wage, value); these are only
 * different ways of laying them out:
 * <ul>
 *   <li>{@link #wide}: one table per period, wages as columns (the default)</li>
 *   <li>{@link #table}: the long layout, one row per wage per period ({@code --long})</li>
 *   <li>{@link #csv}: the wide layout as CSV, values in minutes ({@code --csv})</li>
 *   <li>{@link #json}: one object per wage per period ({@code --json})</li>
 * </ul>
 */
public final class ResultFormatter {

    private ResultFormatter() {
    }

    /**
     * Wide layout: one table per period (DAY, WEEK, MONTH), one row per date/week/month, one column per wage.
     * Wage columns follow {@code wageOrder} (the rule file's order, or the user's --columns). Zero values show as
     * {@code -} unless {@code showZeros}. Rows where every wage is zero are still shown, so no date goes missing.
     */
    public static String wide(List<WageResult> results, List<String> wageOrder, boolean showZeros) {
        StringBuilder out = new StringBuilder();
        for (Section section : sections(results, wageOrder)) {
            List<String[]> rows = new ArrayList<>();
            // Header: the period name above the key column, then the wage names.
            String[] header = new String[section.wages().size() + 1];
            header[0] = section.period().name();
            for (int i = 0; i < section.wages().size(); i++) {
                header[i + 1] = section.wages().get(i);
            }
            rows.add(header);
            for (PeriodKey key : section.keys()) {
                String[] row = new String[header.length];
                row[0] = key.label() + (section.partial().get(key) ? " (partial)" : "");
                for (int i = 0; i < section.wages().size(); i++) {
                    Duration value = section.values().get(key).get(section.wages().get(i));
                    row[i + 1] = value == null || (value.isZero() && !showZeros) ? "-" : DurationFormat.format(value);
                }
                rows.add(row);
            }
            if (!out.isEmpty()) {
                out.append(System.lineSeparator());   // blank line between the period tables
            }
            out.append(align(rows));
        }
        if (out.isEmpty()) {
            out.append("(no wages to show)").append(System.lineSeparator());
        }
        return out.toString();
    }

    /**
     * CSV in the wide layout, for spreadsheets: one section per period, each with its own header line, separated by
     * a blank line. Values are whole minutes (so a spreadsheet can calculate with them), zeros included.
     */
    public static String csv(List<WageResult> results, List<String> wageOrder) {
        StringBuilder out = new StringBuilder();
        for (Section section : sections(results, wageOrder)) {
            if (!out.isEmpty()) {
                out.append("\n");
            }
            boolean daily = section.period() == Period.DAY;
            List<String> header = new ArrayList<>(daily ? List.of("date")
                    : List.of(section.period().name().toLowerCase(java.util.Locale.ROOT), "start", "end", "partial"));
            header.addAll(section.wages());
            out.append(String.join(",", header)).append("\n");
            for (PeriodKey key : section.keys()) {
                List<String> cells = new ArrayList<>(daily ? List.of(key.label())
                        : List.of(key.label(), key.start().toString(), key.end().toString(),
                                String.valueOf(section.partial().get(key))));
                for (String wage : section.wages()) {
                    Duration value = section.values().get(key).get(wage);
                    cells.add(value == null ? "" : String.valueOf(value.toMinutes()));
                }
                out.append(String.join(",", cells)).append("\n");
            }
        }
        return out.toString();
    }

    /** The results of one period, pivoted: row keys, wage columns, and the value of each cell. */
    private record Section(Period period, List<String> wages, List<PeriodKey> keys,
                           Map<PeriodKey, Map<String, Duration>> values, Map<PeriodKey, Boolean> partial) {
    }

    /** Pivots the results into one section per period that has at least one wage to show. */
    private static List<Section> sections(List<WageResult> results, List<String> wageOrder) {
        List<Section> sections = new ArrayList<>();
        for (Period period : Period.values()) {
            List<WageResult> inPeriod = results.stream().filter(r -> r.period().period() == period).toList();
            List<String> wages = wageOrder.stream()
                    .filter(w -> inPeriod.stream().anyMatch(r -> r.wage().equals(w)))
                    .toList();
            if (wages.isEmpty()) {
                continue;
            }
            Map<PeriodKey, Map<String, Duration>> values = new TreeMap<>();   // TreeMap: rows in date order
            Map<PeriodKey, Boolean> partial = new HashMap<>();
            for (WageResult r : inPeriod) {
                values.computeIfAbsent(r.period(), k -> new HashMap<>()).put(r.wage(), r.value());
                partial.put(r.period(), r.partial());
            }
            sections.add(new Section(period, wages, List.copyOf(values.keySet()), values, partial));
        }
        return sections;
    }

    /** Lines the cells up: first column left-aligned, the others right-aligned. */
    private static String align(List<String[]> rows) {
        int columns = rows.get(0).length;
        int[] widths = new int[columns];
        for (String[] row : rows) {
            for (int i = 0; i < columns; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        StringBuilder out = new StringBuilder();
        for (String[] row : rows) {
            StringBuilder line = new StringBuilder(String.format("%-" + widths[0] + "s", row[0]));
            for (int i = 1; i < columns; i++) {
                line.append("  ").append(String.format("%" + widths[i] + "s", row[i]));
            }
            out.append(line).append(System.lineSeparator());
        }
        return out.toString();
    }

    /**
     * Long layout: one row per wage per period, sorted by period and date; zero values are left out unless
     * {@code showZeros}.
     */
    public static String table(List<WageResult> results, boolean showZeros) {
        List<String[]> rows = new ArrayList<>();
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
