/**
 * Wage rules: the rule file, what rules can use, and turning them into checked, ordered rules.
 * <ul>
 *   <li>{@link timeeval.rules.WageRules}: reads the rule file.</li>
 *   <li>{@link timeeval.rules.RuleEnvironment}: the variables and functions of DAY, WEEK and MONTH rules.</li>
 *   <li>{@link timeeval.rules.RuleSetCompiler}: checks everything at load time and returns a
 *       {@link timeeval.rules.CompiledRuleSet} in dependency order (see {@link timeeval.rules.RuleGraph}).</li>
 * </ul>
 * Running the rules over attendance data is done by {@link timeeval.time.TimeEvaluator}.
 */
package timeeval.rules;
