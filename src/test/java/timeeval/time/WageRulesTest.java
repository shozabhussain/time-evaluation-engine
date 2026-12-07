package timeeval.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import timeeval.rules.CompiledRule;
import timeeval.rules.RuleConfigException;
import timeeval.rules.StructuredFiles.Format;

/** Load-time checks of wage rule files. */
class WageRulesTest {

    private static List<String> problems(String yaml) {
        var e = assertThrows(RuleConfigException.class, () -> WageRules.parse(yaml, Format.YAML));
        return e.problems();
    }

    private static void assertSingleProblem(String yaml, String expectedFragment) {
        List<String> problems = problems(yaml);
        assertEquals(1, problems.size(), String.join("\n", problems));
        assertTrue(problems.get(0).contains(expectedFragment), problems.get(0));
    }

    @Test
    void ordersRulesByDependencyNotFileOrder() throws Exception {
        var rules = WageRules.parse("""
                wages:
                  - { name: WEEKLY_OT, period: WEEK, expr: 'max(duration("0s"), WEEKLY_OT_RAW - sum(DAILY_OT))' }
                  - { name: DAILY_OT, period: DAY, expr: 'max(duration("0s"), ATTENDANCE - duration("8h"))' }
                  - { name: WEEKLY_OT_RAW, period: WEEK, expr: 'sum(ATTENDANCE) - duration("40h")', output: false }
                  - { name: ATTENDANCE, period: day, expr: 'attendance' }
                """, Format.YAML);
        assertEquals(4, rules.rules().size());
        List<String> order = rules.rules().stream().map(CompiledRule::name).toList();
        assertTrue(order.indexOf("ATTENDANCE") < order.indexOf("DAILY_OT"));
        assertTrue(order.indexOf("WEEKLY_OT_RAW") < order.indexOf("WEEKLY_OT"));
        assertTrue(order.indexOf("DAILY_OT") < order.indexOf("WEEKLY_OT"));
        assertEquals(java.util.Set.of("WEEKLY_OT_RAW", "DAILY_OT"),
                rules.rules().get(order.indexOf("WEEKLY_OT")).dependencies());
    }

    @Test
    void loadsJson() throws Exception {
        var rules = WageRules.parse("""
                {"wages": [{"name": "SUNDAY_WORK", "period": "DAY",
                            "when": "weekday == 'SUN' && !holiday", "expr": "attendance"}]}
                """, Format.JSON);
        assertEquals(1, rules.rules().size());
    }

    @Test
    void rejectsCycles() {
        assertSingleProblem("""
                wages:
                  - { name: A, period: DAY, expr: 'B + duration("1h")' }
                  - { name: B, period: DAY, expr: 'A' }
                """, "A → B → A");
    }

    @Test
    void rejectsSelfReference() {
        assertSingleProblem("""
                wages:
                  - { name: A, period: DAY, expr: 'A + attendance' }
                """, "A → A");
    }

    @Test
    void rejectsUnknownNames() {
        assertSingleProblem("""
                wages:
                  - { name: DAILY_OT, period: DAY, expr: 'ATTENDENCE - duration("8h")' }
                """, "undeclared reference to 'ATTENDENCE'");
    }

    @Test
    void rejectsWrongResultType() {
        assertSingleProblem("""
                wages:
                  - { name: A, period: DAY, expr: 'holiday' }
                """, "must evaluate to duration but evaluates to bool");
    }

    @Test
    void rejectsNonBooleanCondition() {
        assertSingleProblem("""
                wages:
                  - { name: A, period: DAY, when: 'attendance', expr: 'attendance' }
                """, "A.when: must evaluate to bool");
    }

    @Test
    void rejectsDayWageInWeekWithoutAggregation() {
        assertSingleProblem("""
                wages:
                  - { name: DAILY_OT, period: DAY, expr: 'attendance' }
                  - { name: WEEKLY, period: WEEK, expr: 'DAILY_OT - duration("1h")' }
                """, "WEEKLY.expr");
    }

    @Test
    void rejectsWeekWageInMonthWithHint() {
        assertSingleProblem("""
                wages:
                  - { name: ATT, period: DAY, expr: 'attendance' }
                  - { name: WEEKLY, period: WEEK, expr: 'sum(ATT)' }
                  - { name: MONTHLY, period: MONTH, expr: 'WEEKLY' }
                """, "WEEKLY is a WEEK rule, which MONTH rules cannot refer to");
    }

    @Test
    void rejectsWeekWageInDay() {
        assertSingleProblem("""
                wages:
                  - { name: WEEKLY, period: WEEK, expr: 'duration("1h")' }
                  - { name: DAILY, period: DAY, expr: 'WEEKLY' }
                """, "WEEKLY is a WEEK rule, which DAY rules cannot refer to");
    }

    @Test
    void dryRunCatchesMalformedDurationLiterals() {
        assertSingleProblem("""
                wages:
                  - { name: A, period: DAY, expr: 'attendance - duration("8x")' }
                """, "A.expr: duration(\"8x\") is invalid");
    }

    @Test
    void dryRunCatchesMalformedTimesInFunctions() {
        assertSingleProblem("""
                wages:
                  - { name: NIGHT, period: DAY, expr: 'attendance_between("22:00", "6am")' }
                """, "NIGHT.expr: attendance_between(\"22:00\", \"6am\") is invalid: expected HH:MM but got '6am'");
    }

    @Test
    void badLiteralInABranchTheSampleValuesSkipIsStillCaught() {
        // The sample day is not a holiday, so a dry run alone would never evaluate the first branch.
        assertSingleProblem("""
                wages:
                  - { name: PREMIUM, period: DAY, expr: 'holiday ? attendance - duration("8x") : duration("0s")' }
                """, "PREMIUM.expr: duration(\"8x\") is invalid");
    }

    @Test
    void badLiteralBehindShortCircuitIsStillCaught() {
        assertSingleProblem("""
                wages:
                  - name: LATE_HOLIDAY
                    period: DAY
                    when: 'holiday && attendance_between("22:00", "25:00") > duration("0s")'
                    expr: 'attendance'
                """, "LATE_HOLIDAY.when: attendance_between(\"22:00\", \"25:00\") is invalid");
    }

    @Test
    void validLiteralsPass() throws Exception {
        var rules = WageRules.parse("""
                wages:
                  - { name: A, period: DAY, expr: 'holiday ? attendance_between("22:00", "06:00") : duration("8h30m")' }
                """, Format.YAML);
        assertEquals(1, rules.rules().size());
    }

    @Test
    void rejectsBadNamesPeriodsAndDuplicates() {
        List<String> problems = problems("""
                wages:
                  - { name: daily_ot, period: DAY, expr: 'attendance' }
                  - { name: A, period: YEAR, expr: 'attendance' }
                  - { name: B, period: DAY, expr: 'attendance' }
                  - { name: B, period: DAY, expr: 'attendance' }
                  - { name: C, period: DAY }
                """);
        assertEquals(4, problems.size(), String.join("\n", problems));
        assertTrue(problems.get(0).contains("period must be DAY, WEEK or MONTH"));
        assertTrue(problems.get(1).contains("UPPER_SNAKE_CASE"));
        assertTrue(problems.get(2).contains("duplicate"));
        assertTrue(problems.get(3).contains("expr is required"));
    }

    @Test
    void rejectsLoopVariableNamedLikeAWage() {
        assertSingleProblem("""
                wages:
                  - { name: ATTENDANCE, period: DAY, expr: 'attendance' }
                  - { name: DAILY_OT, period: DAY, expr: 'ATTENDANCE' }
                  - name: LONG_WEEK
                    period: WEEK
                    expr: 'DAILY_OT.exists(ATTENDANCE, ATTENDANCE > duration("1h")) ? sum(DAILY_OT) : duration("0s")'
                """, "LONG_WEEK.expr: loop variable 'ATTENDANCE' has the same name as a rule");
    }

    @Test
    void loopVariablesAreNotDependencies() throws Exception {
        var rules = WageRules.parse("""
                wages:
                  - { name: DAILY_OT, period: DAY, expr: 'attendance' }
                  - name: LONG_WEEK
                    period: WEEK
                    expr: 'DAILY_OT.exists(d, d > duration("1h")) ? sum(DAILY_OT) : duration("0s")'
                """, Format.YAML);
        assertEquals(java.util.Set.of("DAILY_OT"), rules.rules().get(1).dependencies());
    }

    @Test
    void exclusiveGroupMakesLowerPriorityWagesDependOnHigherOnes() throws Exception {
        var rules = WageRules.parse("""
                wages:
                  - { name: SUNDAY_WORK, period: DAY, when: 'weekday == "SUN"', expr: 'attendance' }
                  - { name: HOLIDAY_WORK, period: DAY, when: 'holiday', expr: 'attendance' }
                exclusive:
                  - [HOLIDAY_WORK, SUNDAY_WORK]
                """, Format.YAML);
        assertEquals(List.of("HOLIDAY_WORK", "SUNDAY_WORK"), rules.rules().stream().map(CompiledRule::name).toList());
        assertEquals(List.of("HOLIDAY_WORK"), rules.rules().get(1).outrankedBy());
    }

    @Test
    void rejectsInvalidExclusiveGroups() {
        List<String> problems = problems("""
                wages:
                  - { name: A, period: DAY, expr: 'attendance' }
                  - { name: B, period: DAY, expr: 'attendance' }
                  - { name: C, period: DAY, expr: 'attendance' }
                  - { name: W, period: WEEK, expr: 'sum(A)' }
                exclusive:
                  - [A]
                  - [B, MISSING]
                  - [A, W]
                  - [A, C]
                  - [B, A]
                  - [B, B]
                """);
        assertEquals(5, problems.size(), String.join("\n", problems));
        assertTrue(problems.get(0).contains("exclusive group 1 [A]: needs at least two rules"));
        assertTrue(problems.get(1).contains("exclusive group 2 [B, MISSING]: unknown rule MISSING"));
        assertTrue(problems.get(2).contains("A is DAY and W is WEEK"));
        assertTrue(problems.get(3).contains("exclusive group 5 [B, A]: A is already in exclusive group 4"));
        assertTrue(problems.get(4).contains("exclusive group 6 [B, B]: B is listed twice"));
    }

    @Test
    void higherPriorityWageCannotDependOnLowerOne() {
        assertSingleProblem("""
                wages:
                  - { name: SUNDAY_WORK, period: DAY, expr: 'attendance' }
                  - { name: HOLIDAY_WORK, period: DAY, expr: 'SUNDAY_WORK' }
                exclusive:
                  - [HOLIDAY_WORK, SUNDAY_WORK]
                """, "a higher-priority rule cannot use a lower-priority one");
    }

    @Test
    void rejectsEmptyFiles() {
        assertSingleProblem("wages: []", "defines no wages");
    }
}
