package timeeval.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import timeeval.rules.CompiledRuleSet;
import timeeval.time.model.Day;
import timeeval.time.model.Period;
import timeeval.time.model.TimeRange;
import timeeval.time.model.WageResult;

/** The assignment's five scenarios, evaluated end to end through configured rules. */
class TimeEvaluatorTest {

    /** Rules for all five scenarios: daily OT above 8h Mon–Fri, weekly OT above 40h over all seven days. */
    static final String RULES = """
            wages:
              - name: ATTENDANCE
                period: DAY
                expr: 'attendance'
              - name: DAILY_OT
                period: DAY
                when: 'weekday in ["MON", "TUE", "WED", "THU", "FRI"]'
                expr: 'max(duration("0s"), ATTENDANCE - duration("8h"))'
              - name: DAILY_OT_VS_EXPECTED
                period: DAY
                expr: 'max(duration("0s"), ATTENDANCE - expected)'
              - name: OUTSIDE_WINDOW
                period: DAY
                expr: 'attendance_outside_window'
              - name: HOLIDAY_WORK
                period: DAY
                when: 'holiday'
                expr: 'ATTENDANCE'
              - name: SUNDAY_WORK
                period: DAY
                when: 'weekday == "SUN" && !holiday'
                expr: 'ATTENDANCE'
              - name: WEEKLY_OT_RAW
                period: WEEK
                expr: 'max(duration("0s"), sum(ATTENDANCE) - duration("40h"))'
                output: false
              - name: WEEKLY_OT
                period: WEEK
                expr: 'max(duration("0s"), WEEKLY_OT_RAW - sum(DAILY_OT))'
              - name: WEEKLY_DAILY_OT
                period: WEEK
                expr: 'sum(DAILY_OT)'
              - name: MONTHLY_ATTENDANCE
                period: MONTH
                expr: 'sum(ATTENDANCE)'
            """;

    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    static final Optional<TimeRange> WINDOW = Optional.of(TimeRange.parse("08:00-17:00"));

    private static List<WageResult> evaluate(List<Day> days) throws Exception {
        return evaluate(RULES, days);
    }

    private static List<WageResult> evaluate(String rules, List<Day> days) throws Exception {
        CompiledRuleSet compiled = WageRules.parse(rules);
        return TimeEvaluator.evaluate(compiled, days);
    }

    private static Duration value(List<WageResult> results, String wage, String key) {
        return results.stream()
                .filter(r -> r.wage().equals(wage) && r.period().label().equals(key))
                .map(WageResult::value)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + wage + " for " + key));
    }

    private static Day day(LocalDate date, boolean holiday, String expected, Optional<TimeRange> window,
                           String... intervals) {
        return new Day(date, holiday, DurationFormat.parse(expected), window,
                java.util.Arrays.stream(intervals).map(TimeRange::parse).toList());
    }

    /** A Monday–Sunday week; each day works from 08:00 for the given number of hours. */
    private static List<Day> week(LocalDate monday, int... hours) {
        List<Day> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            boolean weekday = i < 5;
            String[] intervals = hours[i] == 0 ? new String[0]
                    : new String[] {TimeRange.format(8 * 60) + "-" + TimeRange.format((8 + hours[i]) * 60)};
            days.add(day(monday.plusDays(i), false, weekday ? "8h" : "0", weekday ? WINDOW : Optional.empty(),
                    intervals));
        }
        return days;
    }

    @Test
    void scenario1_attendanceExcludesGaps() throws Exception {
        var results = evaluate(List.of(day(MONDAY, false, "8h", WINDOW, "08:00-12:00", "12:45-17:00")));
        assertEquals(Duration.ofMinutes(4 * 60 + 255), value(results, "ATTENDANCE", "2026-12-07"));
    }

    @Test
    void scenario2_dailyOvertimeAgainstExpectedDurationIsNeverNegative() throws Exception {
        var results = evaluate(List.of(
                day(MONDAY, false, "8h", WINDOW, "07:00-12:00", "12:30-17:00"),       // 9h30m
                day(MONDAY.plusDays(1), false, "8h", WINDOW, "08:00-14:00"),          // 6h
                day(MONDAY.plusDays(2), false, "6h", WINDOW, "08:00-15:00")));        // 7h, part-time day
        assertEquals(Duration.ofMinutes(90), value(results, "DAILY_OT_VS_EXPECTED", "2026-12-07"));
        assertEquals(Duration.ZERO, value(results, "DAILY_OT_VS_EXPECTED", "2026-12-08"));
        assertEquals(Duration.ofHours(1), value(results, "DAILY_OT_VS_EXPECTED", "2026-12-09"));
    }

    @Test
    void scenario3_attendanceOutsideTheExpectedWindow() throws Exception {
        var results = evaluate(List.of(
                day(MONDAY, false, "8h", WINDOW, "06:30-12:00", "13:00-18:15"),
                day(MONDAY.plusDays(5), false, "0", Optional.empty(), "09:00-13:00")));   // Saturday, no window
        assertEquals(Duration.ofMinutes(90 + 75), value(results, "OUTSIDE_WINDOW", "2026-12-07"));
        assertEquals(Duration.ofHours(4), value(results, "OUTSIDE_WINDOW", "2026-12-12"));
    }

    @Test
    void scenario4_sundayAndHolidayWorkAreExclusive() throws Exception {
        LocalDate sunday = LocalDate.of(2026, 12, 13);
        LocalDate holidayThursday = LocalDate.of(2026, 12, 24);
        LocalDate holidaySunday = LocalDate.of(2026, 12, 27);
        var results = evaluate(List.of(
                day(sunday, false, "0", Optional.empty(), "10:00-13:00"),
                day(holidayThursday, true, "0", Optional.empty(), "08:00-12:00"),
                day(holidaySunday, true, "0", Optional.empty(), "09:00-11:00")));

        assertEquals(Duration.ofHours(3), value(results, "SUNDAY_WORK", "2026-12-13"));
        assertEquals(Duration.ZERO, value(results, "HOLIDAY_WORK", "2026-12-13"));

        assertEquals(Duration.ofHours(4), value(results, "HOLIDAY_WORK", "2026-12-24"));
        assertEquals(Duration.ZERO, value(results, "SUNDAY_WORK", "2026-12-24"));

        assertEquals(Duration.ofHours(2), value(results, "HOLIDAY_WORK", "2026-12-27"), "Sunday + holiday");
        assertEquals(Duration.ZERO, value(results, "SUNDAY_WORK", "2026-12-27"), "only the holiday wage");
    }

    @Test
    void scenario5_exampleA_weeklyOvertimeFullyCoveredByDailyOvertime() throws Exception {
        var results = evaluate(week(MONDAY, 10, 10, 8, 8, 6, 0, 0));
        assertEquals(Duration.ofHours(4), value(results, "WEEKLY_DAILY_OT", "2026-W50"));
        assertEquals(Duration.ZERO, value(results, "WEEKLY_OT", "2026-W50"));
    }

    @Test
    void scenario5_exampleB_weeklyOvertimeReducedByDailyOvertime() throws Exception {
        var results = evaluate(week(MONDAY, 9, 9, 8, 8, 8, 4, 0));
        assertEquals(Duration.ofHours(2), value(results, "WEEKLY_DAILY_OT", "2026-W50"));
        assertEquals(Duration.ofHours(4), value(results, "WEEKLY_OT", "2026-W50"));
        assertEquals(Duration.ZERO, value(results, "DAILY_OT", "2026-12-12"), "Saturday has no daily overtime");
    }

    @Test
    void scenario5_eachWeekIsReconciledSeparately() throws Exception {
        List<Day> days = new ArrayList<>(week(MONDAY, 10, 10, 8, 8, 6, 0, 0));
        days.addAll(week(MONDAY.plusWeeks(1), 9, 9, 8, 8, 8, 4, 0));
        var results = evaluate(days);
        assertEquals(Duration.ZERO, value(results, "WEEKLY_OT", "2026-W50"));
        assertEquals(Duration.ofHours(4), value(results, "WEEKLY_OT", "2026-W51"));
    }

    @Test
    void scenario4_exclusiveGroupEnforcesPrecedence() throws Exception {
        // No "&& !holiday" needed: the group makes the holiday wage win over the Sunday wage.
        String rules = """
                wages:
                  - { name: SUNDAY_WORK, period: DAY, when: 'weekday == "SUN"', expr: 'attendance' }
                  - { name: HOLIDAY_WORK, period: DAY, when: 'holiday', expr: 'attendance' }
                  - { name: CHRISTMAS_WORK, period: DAY, when: 'date.endsWith("-12-25")', expr: 'attendance' }
                  - { name: SUNDAY_EXTRA, period: DAY, expr: 'max(duration("0s"), SUNDAY_WORK - duration("1h"))' }
                  - { name: WEEKLY_SUNDAY_WORK, period: WEEK, expr: 'sum(SUNDAY_WORK)' }
                exclusive:
                  - [CHRISTMAS_WORK, HOLIDAY_WORK, SUNDAY_WORK]
                """;
        var results = evaluate(rules, List.of(
                day(LocalDate.of(2026, 12, 13), false, "0", Optional.empty(), "10:00-13:00"),    // Sunday
                day(LocalDate.of(2026, 12, 20), true, "0", Optional.empty(), "10:00-12:00"),     // Sunday + holiday
                day(LocalDate.of(2026, 12, 25), true, "0", Optional.empty(), "08:00-12:00"),     // Christmas (Fri)
                day(LocalDate.of(2027, 12, 26), true, "0", Optional.empty(), "08:00-09:00")));   // holiday Sunday

        assertEquals(Duration.ofHours(3), value(results, "SUNDAY_WORK", "2026-12-13"));
        assertEquals(Duration.ofHours(2), value(results, "SUNDAY_EXTRA", "2026-12-13"));

        assertEquals(Duration.ofHours(2), value(results, "HOLIDAY_WORK", "2026-12-20"));
        assertEquals(Duration.ZERO, value(results, "SUNDAY_WORK", "2026-12-20"), "holiday outranks Sunday");
        assertEquals(Duration.ZERO, value(results, "SUNDAY_EXTRA", "2026-12-20"),
                "rules referring to SUNDAY_WORK see the value after precedence");

        assertEquals(Duration.ofHours(4), value(results, "CHRISTMAS_WORK", "2026-12-25"));
        assertEquals(Duration.ZERO, value(results, "HOLIDAY_WORK", "2026-12-25"), "Christmas outranks holiday");

        assertEquals(Duration.ofHours(3), value(results, "WEEKLY_SUNDAY_WORK", "2026-W50"));
        assertEquals(Duration.ZERO, value(results, "WEEKLY_SUNDAY_WORK", "2026-W51"));
    }

    @Test
    void scenario4_precedenceFollowsTheConditionNotTheValue() throws Exception {
        // On a holiday Sunday only the holiday wage applies, even when it comes to zero.
        String rules = """
                wages:
                  - { name: HOLIDAY_WORK, period: DAY, when: 'holiday',
                      expr: 'max(duration("0s"), attendance - duration("2h"))' }
                  - { name: SUNDAY_WORK, period: DAY, when: 'weekday == "SUN"', expr: 'attendance' }
                exclusive:
                  - [HOLIDAY_WORK, SUNDAY_WORK]
                """;
        var results = evaluate(rules, List.of(
                day(LocalDate.of(2026, 12, 13), false, "0", Optional.empty(), "10:00-11:00"),    // Sunday
                day(LocalDate.of(2026, 12, 20), true, "0", Optional.empty(), "10:00-11:00")));   // Sunday + holiday

        assertEquals(Duration.ofHours(1), value(results, "SUNDAY_WORK", "2026-12-13"), "ordinary Sunday is paid");
        assertEquals(Duration.ZERO, value(results, "HOLIDAY_WORK", "2026-12-20"));
        assertEquals(Duration.ZERO, value(results, "SUNDAY_WORK", "2026-12-20"),
                "the holiday rule applies, so the Sunday rule does not, although the holiday wage is 0");
    }

    @Test
    void hiddenWagesAreNotReported() throws Exception {
        var results = evaluate(week(MONDAY, 9, 9, 8, 8, 8, 4, 0));
        assertTrue(results.stream().noneMatch(r -> r.wage().equals("WEEKLY_OT_RAW")));
    }

    @Test
    void monthlyAggregationAndPartialPeriods() throws Exception {
        var results = evaluate(week(MONDAY, 9, 9, 8, 8, 8, 4, 0));
        WageResult month = results.stream().filter(r -> r.period().period() == Period.MONTH).findFirst().orElseThrow();
        assertEquals("2026-12", month.period().label());
        assertEquals(Duration.ofHours(46), month.value());
        assertTrue(month.partial(), "one week does not cover December");
        WageResult week = results.stream().filter(r -> r.period().period() == Period.WEEK).findFirst().orElseThrow();
        assertFalse(week.partial());
    }

    @Test
    void weekSpanningTwoMonthsCountsEachDayInItsOwnMonth() throws Exception {
        LocalDate monday = LocalDate.of(2026, 11, 30);   // Mon 30 Nov – Sun 6 Dec
        var results = evaluate(week(monday, 8, 8, 8, 8, 8, 0, 0));
        assertEquals(Duration.ofHours(40), value(results, "WEEKLY_DAILY_OT", "2026-W49")
                .plus(value(results, "MONTHLY_ATTENDANCE", "2026-11"))
                .plus(value(results, "MONTHLY_ATTENDANCE", "2026-12")), "the week's 40h split across months");
        assertEquals(Duration.ofHours(8), value(results, "MONTHLY_ATTENDANCE", "2026-11"));
        assertEquals(Duration.ofHours(32), value(results, "MONTHLY_ATTENDANCE", "2026-12"));
    }

    @Test
    void splittingOneDayBetweenHolidayAndSundayPay() throws Exception {
        // Holiday pay for the first 8h of a holiday, Sunday pay for the rest of a Sunday. Written as expressions,
        // not as an exclusive group: a group would pay only one of them and drop the Sunday hours beyond 8h.
        String rules = """
                wages:
                  - { name: SUNDAY_WORK, period: DAY, when: 'weekday == "SUN"',
                      expr: 'holiday ? attendance - HOLIDAY_WORK : attendance' }
                  - { name: HOLIDAY_WORK, period: DAY, when: 'holiday', expr: 'min(attendance, duration("8h"))' }
                """;
        var results = evaluate(rules, List.of(
                day(LocalDate.of(2026, 12, 20), false, "0", Optional.empty(), "10:00-13:00"),    // Sunday
                day(LocalDate.of(2027, 12, 24), true, "0", Optional.empty(), "08:00-17:00"),     // holiday Fri, 9h
                day(LocalDate.of(2027, 12, 26), true, "0", Optional.empty(), "08:00-18:00")));   // holiday Sun, 10h
        assertEquals(Duration.ofHours(3), value(results, "SUNDAY_WORK", "2026-12-20"));
        assertEquals(Duration.ofHours(8), value(results, "HOLIDAY_WORK", "2027-12-24"), "the 9th hour gets neither");
        assertEquals(Duration.ZERO, value(results, "SUNDAY_WORK", "2027-12-24"));
        assertEquals(Duration.ofHours(8), value(results, "HOLIDAY_WORK", "2027-12-26"));
        assertEquals(Duration.ofHours(2), value(results, "SUNDAY_WORK", "2027-12-26"), "nothing lost or counted twice");
    }

    @Test
    void weekConditionsCanUsePeriodVariables() throws Exception {
        String rules = """
                wages:
                  - { name: ATT, period: DAY, expr: 'attendance' }
                  - { name: FULL_WEEK_TOTAL, period: WEEK, when: '!partial && days_count == 7', expr: 'sum(ATT)' }
                """;
        var full = evaluate(rules, week(MONDAY, 8, 8, 8, 8, 8, 0, 0));
        assertEquals(Duration.ofHours(40), value(full, "FULL_WEEK_TOTAL", "2026-W50"));
        var partial = evaluate(rules, week(MONDAY, 8, 8, 8, 8, 8, 0, 0).subList(0, 3));
        assertEquals(Duration.ZERO, value(partial, "FULL_WEEK_TOTAL", "2026-W50"));
    }
}
