package timeeval.time;

import dev.cel.runtime.CelFunctionResolver;
import dev.cel.runtime.CelLateFunctionBindings;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import timeeval.rules.CompiledRule;
import timeeval.rules.CompiledRuleSet;
import timeeval.rules.RuleEvaluationException;
import timeeval.time.model.Day;
import timeeval.time.model.Period;
import timeeval.time.model.PeriodKey;
import timeeval.time.model.WageResult;

/**
 * Evaluates compiled wage rules over a list of days in three passes: every day, then every Monday–Sunday week,
 * then every calendar month. Within a pass, rules run in dependency order, and each result is made available to
 * the rules after it. In WEEK and MONTH passes, each DAY wage is visible as the list of its values for the days
 * of that week or month, which {@code sum()} aggregates.
 */
public final class TimeEvaluator {

    private static final CelFunctionResolver NO_FUNCTIONS = CelLateFunctionBindings.from();

    private TimeEvaluator() {
    }

    public static List<WageResult> evaluate(CompiledRuleSet rules, List<Day> days) throws RuleEvaluationException {
        List<WageResult> results = new ArrayList<>();
        // inScope keeps the dependency order computed at load time, so each rule runs after those it uses.
        List<CompiledRule> dayRules = rules.inScope(Period.DAY.name());

        // ---- DAY pass: evaluate every DAY rule for every date. ----
        // dayValues keeps each day's results (including hidden wages) for the WEEK/MONTH passes.
        Map<Day, Map<String, Object>> dayValues = new HashMap<>();
        for (Day day : days) {
            // `vars` is what CEL sees as variables: first the built-ins computed from the input ...
            Map<String, Object> vars = new HashMap<>();
            vars.put("attendance", TimeMath.total(day.intervals()));
            vars.put("expected", day.expected());
            vars.put("attendance_inside_window", TimeMath.insideWindow(day.intervals(), day.window()));
            vars.put("attendance_outside_window", TimeMath.outsideWindow(day.intervals(), day.window()));
            vars.put("weekday", day.weekday().name().substring(0, 3));   // MONDAY -> "MON"
            vars.put("date", day.date().toString());
            vars.put("holiday", day.holiday());
            // attendance_between, bound to this day's intervals.
            CelFunctionResolver functions = TimeRuleEnvironment.dayFunctions(day);
            Map<String, Object> values = new HashMap<>();
            for (CompiledRule rule : dayRules) {
                Duration value = asDuration(rule, rule.evaluate(vars, functions));
                // ... then each result, so the rules after this one can refer to it by name.
                vars.put(rule.name(), value);
                values.put(rule.name(), value);
                if (rule.definition().output()) {
                    results.add(new WageResult(PeriodKey.day(day.date()), rule.name(), value, false));
                }
            }
            dayValues.put(day, values);
        }

        // ---- WEEK and MONTH passes: same idea, once per week or month. ----
        for (Period period : List.of(Period.WEEK, Period.MONTH)) {
            List<CompiledRule> periodRules = rules.inScope(period.name());
            if (periodRules.isEmpty()) {
                continue;
            }
            // Group the input days by the week (Mon-Sun) or calendar month they fall in.
            // TreeMap keeps periods in date order (PeriodKey is Comparable).
            Map<PeriodKey, List<Day>> groups = new TreeMap<>();
            for (Day day : days) {
                groups.computeIfAbsent(PeriodKey.of(period, day.date()), k -> new ArrayList<>()).add(day);
            }
            for (var group : groups.entrySet()) {
                PeriodKey key = group.getKey();
                List<Day> groupDays = group.getValue();
                // Partial: the input does not contain every day of this week/month.
                boolean partial = groupDays.size() < key.lengthInDays();
                Map<String, Object> vars = new HashMap<>();
                vars.put(period == Period.WEEK ? "week" : "month", key.label());
                vars.put("start", key.start().toString());
                vars.put("end", key.end().toString());
                vars.put("days_count", (long) groupDays.size());
                vars.put("partial", partial);
                // Each DAY wage becomes the list of its values on this period's days, e.g.
                // DAILY_OT = [2h, 2h, 0h, 0h, 0h, 0h, 0h]; rules aggregate it with sum(DAILY_OT).
                for (CompiledRule dayRule : dayRules) {
                    vars.put(dayRule.name(), groupDays.stream().map(d -> dayValues.get(d).get(dayRule.name())).toList());
                }
                for (CompiledRule rule : periodRules) {
                    // No late-bound functions here: attendance_between only exists for DAY rules.
                    Duration value = asDuration(rule, rule.evaluate(vars, NO_FUNCTIONS));
                    vars.put(rule.name(), value);
                    if (rule.definition().output()) {
                        results.add(new WageResult(key, rule.name(), value, partial));
                    }
                }
            }
        }
        return results;
    }

    /** Load-time type checking guarantees a duration; this is a safety net with a clear message. */
    private static Duration asDuration(CompiledRule rule, Object value) throws RuleEvaluationException {
        if (value instanceof Duration d) {
            return d;
        }
        throw new RuleEvaluationException(rule.name(),
                new IllegalStateException("expected a duration but got " + value));
    }
}
