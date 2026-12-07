/**
 * Configurable time evaluation engine: turns attendance data into named wages (durations) using configured rules.
 *
 * <p>Entry points: {@link timeeval.Main} (command line) and {@link timeeval.TimeEvaluationEngine} (library).
 *
 * <p>Packages:
 * <ul>
 *   <li>{@code timeeval.rules}: generic rule core. Compiles, checks and orders named CEL rules. Knows nothing
 *       about attendance and could serve another domain.</li>
 *   <li>{@code timeeval.time}: the time-evaluation domain. Its vocabulary for rules, input loading, interval
 *       maths and the DAY/WEEK/MONTH evaluation passes.</li>
 *   <li>{@code timeeval.time.model}: plain data types (days, time ranges, periods, results).</li>
 * </ul>
 *
 * <p>Flow: rules file → {@link timeeval.time.WageRules} → {@link timeeval.rules.RuleSetCompiler} (checked, ordered
 * rules) ; input file → {@link timeeval.time.InputLoader} (validated days) ; both → {@link timeeval.time.TimeEvaluator}
 * → wage results → {@link timeeval.ResultFormatter}.
 */
package timeeval;
