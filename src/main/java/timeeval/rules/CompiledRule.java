package timeeval.rules;

import dev.cel.runtime.CelEvaluationException;
import dev.cel.runtime.CelRuntime.Program;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A rule whose expressions have been parsed, type-checked and turned into executable programs.
 *
 * @param dependencies       the rules that must be evaluated first, including {@code outrankedBy}
 * @param outrankedBy        higher-priority rules of this rule's exclusive group
 * @param outrankingWhen     the {@code when} conditions of those rules; if any of them holds, this rule yields its
 *                           zero value. A higher-priority rule always has a {@code when} (checked at load time).
 */
public record CompiledRule(
        RuleDefinition definition,
        Optional<Program> when,
        Program expr,
        Set<String> dependencies,
        List<String> outrankedBy,
        List<Program> outrankingWhen,
        Object zeroValue) {

    public CompiledRule {
        outrankedBy = List.copyOf(outrankedBy);
        outrankingWhen = List.copyOf(outrankingWhen);
    }

    /** The same rule, outranked by rules with the given {@code when} conditions. */
    CompiledRule outrankedWhen(List<Program> conditions) {
        return new CompiledRule(definition, when, expr, dependencies, outrankedBy, conditions, zeroValue);
    }

    public String name() {
        return definition.name();
    }

    public String scope() {
        return definition.scope();
    }

    /**
     * Evaluates the rule: the zero value if the {@code when} of a higher-priority rule of its exclusive group
     * holds, or if its own {@code when} is false; otherwise {@code expr}. {@code variables} must already hold the
     * values of the rules this one depends on.
     */
    public Object evaluate(Map<String, ?> variables) throws RuleEvaluationException {
        try {
            // Exclusive group: a higher-priority rule applies here, so this one is suppressed, even if that rule's
            // value happens to be zero. Its condition only uses rules it depends on, and this rule depends on it,
            // so everything the condition needs is already in `variables`.
            for (Program higher : outrankingWhen) {
                if (Boolean.TRUE.equals(higher.eval(variables))) {
                    return zeroValue;
                }
            }
            // A false `when` gives zero rather than "no value", so other rules and sum() can still use this rule.
            if (when.isPresent() && !Boolean.TRUE.equals(when.get().eval(variables))) {
                return zeroValue;
            }
            return expr.eval(variables);
        } catch (CelEvaluationException | RuntimeException e) {
            throw new RuleEvaluationException(name(), e);
        }
    }
}
