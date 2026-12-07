package timeeval.time;

import dev.cel.bundle.Cel;
import dev.cel.bundle.CelBuilder;
import dev.cel.bundle.CelFactory;
import dev.cel.common.CelFunctionDecl;
import dev.cel.common.CelOverloadDecl;
import dev.cel.common.types.CelType;
import dev.cel.common.types.ListType;
import dev.cel.common.types.SimpleType;
import dev.cel.parser.CelStandardMacro;
import dev.cel.runtime.CelFunctionBinding;
import dev.cel.runtime.CelFunctionResolver;
import dev.cel.runtime.CelLateFunctionBindings;
import java.time.Duration;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import timeeval.rules.RuleDefinition;
import timeeval.rules.RuleEnvironment;
import timeeval.time.model.Day;
import timeeval.time.model.Period;
import timeeval.time.model.TimeRange;

/**
 * The time-evaluation vocabulary: which variables and functions wage rules can use in each period.
 *
 * <table>
 *   <tr><th>Period</th><th>Variables</th></tr>
 *   <tr><td>DAY</td><td>attendance, expected, attendance_inside_window, attendance_outside_window (duration);
 *       weekday ("MON".."SUN"), date ("2026-12-07"), holiday (bool); every DAY wage (duration)</td></tr>
 *   <tr><td>WEEK</td><td>every WEEK wage (duration); every DAY wage as list&lt;duration&gt; of that week's days;
 *       week ("2026-W50"), start/end dates, days_count (int), partial (bool)</td></tr>
 *   <tr><td>MONTH</td><td>every MONTH wage (duration); every DAY wage as list&lt;duration&gt; of that month's
 *       days; month ("2026-12"), start/end dates, days_count (int), partial (bool)</td></tr>
 * </table>
 *
 * <p>Functions in every period: {@code sum(list<duration>)}, {@code max(d1, d2)}, {@code min(d1, d2)}, and
 * {@code duration * int|double} (rounded to whole minutes). DAY only: {@code attendance_between("22:00", "06:00")},
 * attendance within a time range of the day; a range whose start is after its end wraps around midnight.
 *
 * <p>WEEK wages are deliberately not visible from MONTH: weeks cross month boundaries, so there is no correct way
 * to attribute a weekly value to a single month.
 */
public final class TimeRuleEnvironment implements RuleEnvironment {

    static final String ATTENDANCE_BETWEEN = "attendance_between_string_string";
    private static final CelType DURATION = SimpleType.DURATION;
    private static final CelType DURATIONS = ListType.create(SimpleType.DURATION);

    private final Map<Period, Cel> cels = new EnumMap<>(Period.class);
    private final Map<Period, Map<String, Object>> samples = new EnumMap<>(Period.class);

    public TimeRuleEnvironment(List<RuleDefinition> rules) {
        Map<Period, List<String>> names = new EnumMap<>(Period.class);
        for (Period p : Period.values()) {
            names.put(p, rules.stream()
                    .filter(r -> p.name().equals(r.scope()) && r.name() != null)
                    .map(RuleDefinition::name)
                    .distinct()
                    .toList());
        }
        for (Period period : Period.values()) {
            Map<String, CelType> vars = new LinkedHashMap<>();
            Map<String, Object> sample = new LinkedHashMap<>();
            switch (period) {
                case DAY -> {
                    for (String builtin : List.of("attendance", "expected",
                            "attendance_inside_window", "attendance_outside_window")) {
                        declare(vars, sample, builtin, DURATION, Duration.ZERO);
                    }
                    declare(vars, sample, "weekday", SimpleType.STRING, "MON");
                    declare(vars, sample, "date", SimpleType.STRING, "2026-01-05");
                    declare(vars, sample, "holiday", SimpleType.BOOL, false);
                }
                case WEEK, MONTH -> {
                    declare(vars, sample, period == Period.WEEK ? "week" : "month", SimpleType.STRING,
                            period == Period.WEEK ? "2026-W02" : "2026-01");
                    declare(vars, sample, "start", SimpleType.STRING, "2026-01-05");
                    declare(vars, sample, "end", SimpleType.STRING, "2026-01-11");
                    declare(vars, sample, "days_count", SimpleType.INT, 7L);
                    declare(vars, sample, "partial", SimpleType.BOOL, false);
                    for (String dayWage : names.get(Period.DAY)) {
                        declare(vars, sample, dayWage, DURATIONS, List.of(Duration.ZERO));
                    }
                }
            }
            for (String wage : names.get(period)) {
                declare(vars, sample, wage, DURATION, Duration.ZERO);
            }
            cels.put(period, build(period, vars));
            samples.put(period, sample);
        }
    }

    private static void declare(Map<String, CelType> vars, Map<String, Object> sample,
                                String name, CelType type, Object sampleValue) {
        vars.put(name, type);
        sample.put(name, sampleValue);
    }

    private static Cel build(Period period, Map<String, CelType> vars) {
        CelBuilder builder = CelFactory.standardCelBuilder()
                .setStandardMacros(CelStandardMacro.STANDARD_MACROS)
                .addFunctionDeclarations(
                        function("sum", overload("sum_list_duration", DURATION, DURATIONS)),
                        function("max", overload("max_duration_duration", DURATION, DURATION, DURATION)),
                        function("min", overload("min_duration_duration", DURATION, DURATION, DURATION)),
                        function("_*_",
                                overload("multiply_duration_double", DURATION, DURATION, SimpleType.DOUBLE),
                                overload("multiply_duration_int", DURATION, DURATION, SimpleType.INT)))
                .addFunctionBindings(
                        CelFunctionBinding.from("sum_list_duration", List.class, TimeRuleEnvironment::sum),
                        CelFunctionBinding.from("max_duration_duration", Duration.class, Duration.class,
                                (a, b) -> a.compareTo(b) >= 0 ? a : b),
                        CelFunctionBinding.from("min_duration_duration", Duration.class, Duration.class,
                                (a, b) -> a.compareTo(b) <= 0 ? a : b),
                        CelFunctionBinding.from("multiply_duration_double", Duration.class, Double.class,
                                TimeRuleEnvironment::scale),
                        CelFunctionBinding.from("multiply_duration_int", Duration.class, Long.class,
                                (d, n) -> d.multipliedBy(n)));
        if (period == Period.DAY) {
            // Bound late, per day, because it needs that day's intervals.
            builder.addFunctionDeclarations(function("attendance_between",
                    overload(ATTENDANCE_BETWEEN, DURATION, SimpleType.STRING, SimpleType.STRING)));
        }
        vars.forEach(builder::addVar);
        return builder.build();
    }

    private static CelFunctionDecl function(String name, CelOverloadDecl... overloads) {
        return CelFunctionDecl.newFunctionDeclaration(name, overloads);
    }

    private static CelOverloadDecl overload(String id, CelType result, CelType... params) {
        return CelOverloadDecl.newGlobalOverload(id, result, params);
    }

    private static Duration sum(List<?> values) {
        return values.stream().map(Duration.class::cast).reduce(Duration.ZERO, Duration::plus);
    }

    /** Multiplies and rounds to the nearest whole minute (half up). */
    static Duration scale(Duration d, double factor) {
        return Duration.ofMinutes(Math.round(d.toMinutes() * factor));
    }

    /** Late-bound functions for one day. */
    static CelFunctionResolver dayFunctions(Day day) {
        return CelLateFunctionBindings.from(CelFunctionBinding.from(ATTENDANCE_BETWEEN, String.class, String.class,
                (from, to) -> attendanceBetween(day.intervals(), from, to)));
    }

    /** Attendance between two times of day; if {@code from} is after {@code to}, the range wraps midnight. */
    static Duration attendanceBetween(List<TimeRange> intervals, String from, String to) {
        int start = TimeRange.parseTime(from);
        int end = TimeRange.parseTime(to);
        if (start == end) {
            throw new IllegalArgumentException("attendance_between needs two different times, got " + from + " twice");
        }
        if (start < end) {
            return TimeMath.within(intervals, new TimeRange(start, end));
        }
        // Wraps midnight: [start, 24:00) plus [00:00, end) of the same day.
        Duration late = start < TimeRange.MINUTES_PER_DAY
                ? TimeMath.within(intervals, new TimeRange(start, TimeRange.MINUTES_PER_DAY)) : Duration.ZERO;
        Duration early = end > 0 ? TimeMath.within(intervals, new TimeRange(0, end)) : Duration.ZERO;
        return late.plus(early);
    }

    @Override
    public String explainError(String scope, String celError) {
        String error = celError.replace("google.protobuf.Duration", "duration")
                .replace("google.protobuf.Timestamp", "timestamp");
        if (!scope.equals(Period.DAY.name()) && error.contains("list(duration)")) {
            error += "\n    hint: in " + scope + " rules a DAY wage is the list of its daily values;"
                    + " aggregate it, e.g. sum(ATTENDANCE)";
        }
        return error;
    }

    @Override
    public Set<String> scopes() {
        return Stream.of(Period.values()).map(Enum::name).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Override
    public Cel cel(String scope) {
        return cels.get(Period.valueOf(scope));
    }

    @Override
    public CelType resultType(String scope) {
        return DURATION;
    }

    @Override
    public Object zeroValue(String scope) {
        return Duration.ZERO;
    }

    @Override
    public Map<String, ?> sampleVariables(String scope) {
        return samples.get(Period.valueOf(scope));
    }

    @Override
    public CelFunctionResolver sampleFunctions(String scope) {
        return dayFunctions(new Day(LocalDate.of(2026, 1, 5), false, Duration.ZERO, Optional.empty(), List.of()));
    }
}
