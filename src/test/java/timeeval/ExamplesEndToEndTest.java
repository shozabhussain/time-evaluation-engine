package timeeval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import timeeval.rules.RuleConfigException;
import timeeval.time.DurationFormat;
import timeeval.time.model.WageResult;

/** Runs the files shipped in {@code examples/}, so the examples cannot drift away from the code. */
class ExamplesEndToEndTest {

    private static final Path EXAMPLES = Path.of("examples");

    private static List<WageResult> run(String rules, String input) throws Exception {
        return TimeEvaluationEngine.load(EXAMPLES.resolve(rules)).evaluate(EXAMPLES.resolve(input));
    }

    private static String value(List<WageResult> results, String wage, String key) {
        return results.stream()
                .filter(r -> r.wage().equals(wage) && r.period().label().equals(key))
                .map(r -> DurationFormat.format(r.value()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + wage + " for " + key));
    }

    @Test
    void scenario5ExamplesAAndB() throws Exception {
        var results = run("rules-all.yaml", "input-scenario5.yaml");
        // Example A: 4h daily overtime, 0h weekly overtime remaining
        assertEquals("4h", value(results, "DAILY_OT_TOTAL", "2026-W50"));
        assertEquals("0h", value(results, "WEEKLY_OT", "2026-W50"));
        // Example B: 2h daily overtime, 4h weekly overtime remaining
        assertEquals("2h", value(results, "DAILY_OT_TOTAL", "2026-W51"));
        assertEquals("4h", value(results, "WEEKLY_OT", "2026-W51"));
        // Daily overtime itself is unchanged by the reconciliation
        assertEquals("2h", value(results, "DAILY_OT", "2026-12-07"));
        assertEquals("1h", value(results, "DAILY_OT", "2026-12-14"));
        assertEquals("0h", value(results, "DAILY_OT", "2026-12-19"));
        assertEquals("88h", value(results, "MONTHLY_ATTENDANCE", "2026-12"));
    }

    @Test
    void yamlAndJsonGiveIdenticalResults() throws Exception {
        var fromYaml = run("rules-all.yaml", "input-scenario5.yaml");
        var fromJson = run("rules-all.json", "input-scenario5.json");
        assertEquals(fromYaml, fromJson);
    }

    @Test
    void weeklyTemplateGivesTheSameResultsAsListingEveryDay() throws Exception {
        var listed = run("rules-all.yaml", "input-scenario5.yaml");
        var fromTemplate = run("rules-all.yaml", "input-scenario5-template.yaml");
        assertEquals(listed, fromTemplate);
    }

    @Test
    void sundayAndHolidayWork() throws Exception {
        var results = run("rules-all.yaml", "input-sunday-holiday.yaml");
        assertEquals("3h", value(results, "SUNDAY_WORK", "2026-12-20"));
        assertEquals("0h", value(results, "HOLIDAY_WORK", "2026-12-20"));
        assertEquals("4h", value(results, "HOLIDAY_WORK", "2026-12-25"));
        assertEquals("0h", value(results, "SUNDAY_WORK", "2026-12-25"));
        assertEquals("4h", value(results, "HOLIDAY_WORK", "2026-12-27"));
        assertEquals("0h", value(results, "SUNDAY_WORK", "2026-12-27"));
    }

    @Test
    void attendanceAndTimeOutsideTheWindow() throws Exception {
        var results = run("rules-all.yaml", "input-basic.yaml");
        assertEquals("10h45m", value(results, "ATTENDANCE", "2027-01-04"));
        assertEquals("2h45m", value(results, "OUTSIDE_WINDOW", "2027-01-04"));
        assertEquals("7h", value(results, "ATTENDANCE", "2027-01-05"));
        assertEquals("0h", value(results, "OUTSIDE_WINDOW", "2027-01-05"));
        assertEquals("1h", value(results, "OUTSIDE_WINDOW", "2027-01-06"));
        assertEquals("4h", value(results, "OUTSIDE_WINDOW", "2027-01-07"));
        assertEquals("7h", value(results, "OUTSIDE_WINDOW", "2027-01-08"));
    }

    @Test
    void overtimeAgainstExpectedDuration() throws Exception {
        var results = run("rules-expected-ot.yaml", "input-basic.yaml");
        assertEquals("2h45m", value(results, "OVERTIME", "2027-01-04"));
        assertEquals("1h", value(results, "UNDERTIME", "2027-01-05"));
        assertEquals("1h", value(results, "OVERTIME", "2027-01-06"), "part-time day: 7h against 6h expected");
        assertEquals("5h45m", value(results, "MONTHLY_OVERTIME", "2027-01"));
        assertEquals("4h45m", value(results, "MONTHLY_BALANCE", "2027-01"));
    }

    @Test
    void wagesAddedByConfigurationOnly() throws Exception {
        var basic = run("rules-extended.yaml", "input-basic.yaml");
        assertEquals("2h", value(basic, "NIGHT_WORK", "2027-01-07"));
        assertEquals("30m", value(basic, "NIGHT_PREMIUM", "2027-01-07"));
        assertEquals("2h", value(basic, "NIGHT_WORK", "2027-01-08"));
        assertEquals("4h", value(basic, "MONTHLY_NIGHT_WORK", "2027-01"));
        assertEquals("1h", value(basic, "UNDERTIME", "2027-01-05"));
        assertEquals("10h45m", value(basic, "LONG_DAYS_IN_WEEK", "2027-W01"));

        var holidays = run("rules-extended.yaml", "input-sunday-holiday.yaml");
        assertEquals("2h", value(holidays, "HOLIDAY_NIGHT", "2026-12-27"));
    }

    @Test
    void holidayPayForTheFirstEightHoursSundayPayBeyond() throws Exception {
        var results = run("rules-extended.yaml", "input-sunday-holiday.yaml");
        // Ordinary Sunday: all Sunday pay
        assertEquals("3h", value(results, "SUNDAY_WORK", "2026-12-20"));
        assertEquals("0h", value(results, "HOLIDAY_WORK", "2026-12-20"));
        // Sunday holiday of 4h: within the 8h of holiday pay
        assertEquals("4h", value(results, "HOLIDAY_WORK", "2026-12-27"));
        assertEquals("0h", value(results, "SUNDAY_WORK", "2026-12-27"));
        // Weekday holiday of 9h: 8h holiday pay; the extra hour is neither
        assertEquals("8h", value(results, "HOLIDAY_WORK", "2027-12-24"));
        assertEquals("0h", value(results, "SUNDAY_WORK", "2027-12-24"));
        // Sunday holiday of 10h: split, nothing counted twice or lost
        assertEquals("8h", value(results, "HOLIDAY_WORK", "2027-12-26"));
        assertEquals("2h", value(results, "SUNDAY_WORK", "2027-12-26"));
    }

    @Test
    void scenario4StillPaysOnlyTheHolidayWageOnTheNewDays() throws Exception {
        var results = run("rules-all.yaml", "input-sunday-holiday.yaml");
        assertEquals("10h", value(results, "HOLIDAY_WORK", "2027-12-26"));
        assertEquals("0h", value(results, "SUNDAY_WORK", "2027-12-26"));
    }

    static Stream<Path> invalidConfigs() throws Exception {
        return Files.list(EXAMPLES.resolve("invalid")).sorted();
    }

    @ParameterizedTest
    @MethodSource("invalidConfigs")
    void invalidConfigsFailAtLoadTime(Path rules) {
        var e = assertThrows(RuleConfigException.class, () -> TimeEvaluationEngine.load(rules));
        assertFalse(e.problems().isEmpty());
    }

    /** Runs the CLI on the scenario 5 example with extra arguments; returns {exit code, stdout, stderr}. */
    private static String[] cli(String... extra) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        var args = new java.util.ArrayList<>(List.of("--rules", "examples/rules-all.yaml",
                "--input", "examples/input-scenario5.yaml"));
        args.addAll(List.of(extra));
        int code = Main.run(args.toArray(String[]::new), new PrintStream(out), new PrintStream(err));
        return new String[] {String.valueOf(code), out.toString(), err.toString()};
    }

    @Test
    void cliPrintsOneWideTablePerPeriodByDefault() {
        String[] r = cli();
        assertEquals("0", r[0], r[2]);
        List<String> lines = r[1].lines().toList();
        // Wage columns in rule-file order; hidden wages get no column.
        assertTrue(lines.get(0).matches("DAY\\s+ATTENDANCE\\s+DAILY_OT\\s+OUTSIDE_WINDOW\\s+HOLIDAY_WORK\\s+SUNDAY_WORK"),
                lines.get(0));
        assertTrue(lines.contains("2026-12-07         10h        2h           1h30m            0h           0h"), r[1]);
        assertTrue(lines.stream().anyMatch(l -> l.matches("2026-12-13(\\s+0h)+")), "days with only zeros still shown");
        assertTrue(lines.stream().anyMatch(l -> l.matches("WEEK\\s+WEEKLY_OT\\s+DAILY_OT_TOTAL")));
        assertTrue(lines.stream().anyMatch(l -> l.matches("2026-W51\\s+4h\\s+2h")), r[1]);
        assertTrue(lines.stream().anyMatch(l -> l.matches("2026-12 \\(partial\\)\\s+88h\\s+6h")), r[1]);
        assertFalse(r[1].contains("WEEKLY_OT_RAW"), "hidden wages are not printed");
    }

    @Test
    void cliLongLayout() {
        String[] r = cli("--long");
        assertEquals("0", r[0], r[2]);
        assertTrue(r[1].lines().anyMatch(l -> l.matches("WEEK\\s+2026-W51\\s+WEEKLY_OT\\s+4h")), r[1]);
        assertTrue(r[1].lines().anyMatch(l -> l.matches("WEEK\\s+2026-W50\\s+WEEKLY_OT\\s+0h")), "zeros are listed");
    }

    @Test
    void cliColumnsPicksAndOrdersWages() {
        String[] r = cli("--columns", "WEEKLY_OT,ATTENDANCE");
        assertEquals("0", r[0], r[2]);
        List<String> headers = r[1].lines().filter(l -> l.startsWith("DAY") || l.startsWith("WEEK")
                || l.startsWith("MONTH")).toList();
        assertEquals(2, headers.size(), "no MONTH table: none of its wages was chosen");
        assertTrue(headers.get(0).matches("DAY\\s+ATTENDANCE"));
        assertTrue(headers.get(1).matches("WEEK\\s+WEEKLY_OT"));
    }

    @Test
    void cliCsvHasOneSectionPerPeriodInMinutes() {
        String[] r = cli("--csv");
        assertEquals("0", r[0], r[2]);
        List<String> lines = r[1].lines().toList();
        assertEquals("date,ATTENDANCE,DAILY_OT,OUTSIDE_WINDOW,HOLIDAY_WORK,SUNDAY_WORK", lines.get(0));
        assertEquals("2026-12-07,600,120,90,0,0", lines.get(1));
        assertTrue(lines.contains("week,start,end,partial,WEEKLY_OT,DAILY_OT_TOTAL"));
        assertTrue(lines.contains("2026-W51,2026-12-14,2026-12-20,false,240,120"));
        assertTrue(lines.contains("2026-12,2026-12-01,2026-12-31,true,5280,360"));
    }

    @Test
    void cliRejectsBadOutputOptions() {
        String[] unknown = cli("--columns", "ATTENDANCE,NOPE");
        assertEquals("2", unknown[0]);
        assertTrue(unknown[2].contains("unknown or hidden wage(s) NOPE"), unknown[2]);
        assertEquals("2", cli("--columns", "WEEKLY_OT_RAW")[0], "hidden wages cannot be chosen");
        assertEquals("2", cli("--csv", "--json")[0]);
        assertEquals("2", cli("--json", "--columns", "ATTENDANCE")[0]);
        assertEquals("2", cli("--show-zeros")[0], "the option no longer exists");
    }

    @Test
    void cliReportsInvalidRulesWithExitCodeOne() {
        var err = new ByteArrayOutputStream();
        int code = Main.run(new String[] {"--rules", "examples/invalid/cycle.yaml", "--input", "examples/input-basic.yaml"},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(err));
        assertEquals(1, code);
        assertTrue(err.toString().contains("A → B → A"));
    }

    @Test
    void cliReportsUsageErrorsWithExitCodeTwo() {
        int code = Main.run(new String[] {"--rules"}, new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream()));
        assertEquals(2, code);
    }

    @Test
    void jsonOutputIncludesMinutesAndZeros() {
        var out = new ByteArrayOutputStream();
        Main.run(new String[] {"--rules", "examples/rules-all.yaml", "--input", "examples/input-scenario5.yaml", "--json"},
                new PrintStream(out), new PrintStream(new ByteArrayOutputStream()));
        String json = out.toString();
        assertTrue(json.contains("\"minutes\" : 240"));
        assertTrue(json.contains("\"display\" : \"0h\""));
    }
}
