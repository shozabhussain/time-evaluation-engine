/**
 * The time-evaluation domain, built on the generic rule core.
 * <ul>
 *   <li>{@link timeeval.time.WageRules}: reads a wage rule file.</li>
 *   <li>{@link timeeval.time.TimeRuleEnvironment}: what wage rules can use in DAY, WEEK and MONTH.</li>
 *   <li>{@link timeeval.time.InputLoader}: reads and validates attendance input.</li>
 *   <li>{@link timeeval.time.TimeEvaluator}: runs the rules over the days, then weeks, then months.</li>
 *   <li>{@link timeeval.time.TimeMath}, {@link timeeval.time.DurationFormat}: interval maths and duration text.</li>
 * </ul>
 */
package timeeval.time;
