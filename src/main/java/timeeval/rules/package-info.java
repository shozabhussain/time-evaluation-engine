/**
 * Generic rule core. A rule is a named CEL expression with an optional condition, evaluated in a "scope".
 *
 * <p>The domain describes itself through {@link timeeval.rules.RuleEnvironment}: its scopes and, for each one,
 * which variables and functions exist. {@link timeeval.rules.RuleSetCompiler} then checks everything at load time
 * and returns a {@link timeeval.rules.CompiledRuleSet} in dependency order (see {@link timeeval.rules.RuleGraph}).
 * Evaluating the rules over data is left to the domain.
 *
 * <p>Nothing in this package refers to attendance, days or wages.
 */
package timeeval.rules;
