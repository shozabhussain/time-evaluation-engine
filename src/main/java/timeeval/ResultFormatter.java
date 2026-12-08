package timeeval;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import timeeval.time.DurationFormat;
import timeeval.time.model.Period;
import timeeval.time.model.PeriodKey;
import timeeval.time.model.WageResult;

/**
 * Renders wage results as text: one table per period (DAY, WEEK, MONTH), one row per date/week/month and one
 * column per wage. DAY, WEEK and MONTH wages can't share one grid, so each period gets its own table.
 */
public final class ResultFormatter {

    private ResultFormatter() {
    }

    /**
     * The tables, separated by a blank line. Wage columns follow {@code wageOrder} (the rule file's order). Zero values are
     * written {@code 0h}, like any other value, and every date gets a row, so no date goes missing.
     */
    public static String table(List<WageResult> results, List<String> wageOrder) {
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
                    row[i + 1] = DurationFormat.format(value);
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
}
