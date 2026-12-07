package timeeval.rules;

import dev.cel.runtime.CelEvaluationException;
import dev.cel.runtime.CelFunctionResolver;
import dev.cel.runtime.CelRuntime.Program;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** A rule whose expressions have been parsed, type-checked and turned into executable programs. */
public record CompiledRule(
        RuleDefinition definition,
        Optional<Program> when,
        Program expr,
        Set<String> dependencies,
        Object zeroValue) {

    public String name() {
        return definition.name();
    }

    public String scope() {
        return definition.scope();
    }

    /** Evaluates the rule: the zero value if {@code when} is false, otherwise {@code expr}. */
    public Object evaluate(Map<String, ?> variables, CelFunctionResolver functions) throws RuleEvaluationException {
        try {
            if (when.isPresent() && !Boolean.TRUE.equals(when.get().eval(variables, functions))) {
                return zeroValue;
            }
            return expr.eval(variables, functions);
        } catch (CelEvaluationException | RuntimeException e) {
            throw new RuleEvaluationException(name(), e);
        }
    }
}
