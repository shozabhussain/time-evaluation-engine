package timeeval.rules;

import timeeval.time.model.Period;

/**
 * One wage rule, as written in the rule file.
 *
 * @param name   unique name in UPPER_SNAKE_CASE; other rules refer to it by this name
 * @param period DAY, WEEK or MONTH: how often the wage is computed
 * @param when   optional CEL condition; when it is false the wage is zero
 * @param expr   CEL expression computing the value, a duration
 * @param output whether the value is reported, or only used by other rules
 */
public record RuleDefinition(String name, Period period, String when, String expr, boolean output) {
}
