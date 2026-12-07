package timeeval.rules;

import dev.cel.runtime.CelEvaluationException;
import dev.cel.runtime.CelFunctionResolver;
import dev.cel.runtime.CelRuntime.Program;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A rule whose expressions have been parsed, type-checked and turned into executable programs.
 *
 * @param dependencies the rules that must be evaluated first, including {@code outrankedBy}
 * @param outrankedBy  higher-priority rules of this rule's exclusive group; if any of them is non-zero, this rule
 *                     yields its zero value
 */
public record CompiledRule(
        RuleDefinition definition,
        Optional<Program> when,
        Program expr,
        Set<String> dependencies,
        List<String> outrankedBy,
        Object zeroValue) {

    public String name() {
        return definition.name();
    }

    public String scope() {
        return definition.scope();
    }

    /**
     * Evaluates the rule: the zero value if a higher-priority rule of its exclusive group is non-zero or if
     * {@code when} is false, otherwise {@code expr}. {@code variables} must already hold the values of the rules
     * this one depends on.
     */
    public Object evaluate(Map<String, ?> variables, CelFunctionResolver functions) throws RuleEvaluationException {
        // Exclusive group: a higher-priority rule already has a value, so this one is suppressed. Those rules are
        // dependencies, so their values are already in `variables`.
        for (String higher : outrankedBy) {
            if (!zeroValue.equals(variables.get(higher))) {
                return zeroValue;
            }
        }
        try {
            // A false `when` gives zero rather than "no value", so other rules and sum() can still use this rule.
            if (when.isPresent() && !Boolean.TRUE.equals(when.get().eval(variables, functions))) {
                return zeroValue;
            }
            return expr.eval(variables, functions);
        } catch (CelEvaluationException | RuntimeException e) {
            throw new RuleEvaluationException(name(), e);
        }
    }
}
