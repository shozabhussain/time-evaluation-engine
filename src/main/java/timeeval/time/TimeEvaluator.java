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
        List<CompiledRule> dayRules = rules.inScope(Period.DAY.name());

        // DAY pass
        Map<Day, Map<String, Object>> dayValues = new HashMap<>();
        for (Day day : days) {
            Map<String, Object> vars = new HashMap<>();
            vars.put("attendance", TimeMath.total(day.intervals()));
            vars.put("expected", day.expected());
            vars.put("attendance_inside_window", TimeMath.insideWindow(day.intervals(), day.window()));
            vars.put("attendance_outside_window", TimeMath.outsideWindow(day.intervals(), day.window()));
            vars.put("weekday", day.weekday().name().substring(0, 3));
            vars.put("date", day.date().toString());
            vars.put("holiday", day.holiday());
            CelFunctionResolver functions = TimeRuleEnvironment.dayFunctions(day);
            Map<String, Object> values = new HashMap<>();
            for (CompiledRule rule : dayRules) {
                Duration value = asDuration(rule, rule.evaluate(vars, functions));
                vars.put(rule.name(), value);
                values.put(rule.name(), value);
                if (rule.definition().output()) {
                    results.add(new WageResult(PeriodKey.day(day.date()), rule.name(), value, false));
                }
            }
            dayValues.put(day, values);
        }

        // WEEK and MONTH passes
        for (Period period : List.of(Period.WEEK, Period.MONTH)) {
            List<CompiledRule> periodRules = rules.inScope(period.name());
            if (periodRules.isEmpty()) {
                continue;
            }
            Map<PeriodKey, List<Day>> groups = new TreeMap<>();
            for (Day day : days) {
                groups.computeIfAbsent(PeriodKey.of(period, day.date()), k -> new ArrayList<>()).add(day);
            }
            for (var group : groups.entrySet()) {
                PeriodKey key = group.getKey();
                List<Day> groupDays = group.getValue();
                boolean partial = groupDays.size() < key.lengthInDays();
                Map<String, Object> vars = new HashMap<>();
                vars.put(period == Period.WEEK ? "week" : "month", key.label());
                vars.put("start", key.start().toString());
                vars.put("end", key.end().toString());
                vars.put("days_count", (long) groupDays.size());
                vars.put("partial", partial);
                for (CompiledRule dayRule : dayRules) {
                    vars.put(dayRule.name(), groupDays.stream().map(d -> dayValues.get(d).get(dayRule.name())).toList());
                }
                for (CompiledRule rule : periodRules) {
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

    private static Duration asDuration(CompiledRule rule, Object value) throws RuleEvaluationException {
        if (value instanceof Duration d) {
            return d;
        }
        throw new RuleEvaluationException(rule.name(),
                new IllegalStateException("expected a duration but got " + value));
    }
}
