package timeeval.rules;

/**
 * One configured rule, as written by a user.
 *
 * @param name   unique name in UPPER_SNAKE_CASE; other rules refer to it by this name
 * @param scope  where the rule is evaluated, as understood by the domain (e.g. DAY, WEEK, MONTH)
 * @param when   optional CEL condition; when it is false the rule yields the scope's zero value
 * @param expr   CEL expression computing the value
 * @param output whether the value is reported, or only used by other rules
 */
public record RuleDefinition(String name, String scope, String when, String expr, boolean output) {
}
