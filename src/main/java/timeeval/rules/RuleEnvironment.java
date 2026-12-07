package timeeval.rules;

import dev.cel.bundle.Cel;
import dev.cel.common.types.CelType;
import dev.cel.runtime.CelFunctionResolver;
import java.util.Map;
import java.util.Set;

/**
 * What a domain supplies so that the generic rule core can compile and check its rules.
 * The core knows nothing about the domain's variables, functions or value types.
 */
public interface RuleEnvironment {

    /** The scopes rules may be declared in, e.g. DAY, WEEK, MONTH. */
    Set<String> scopes();

    /**
     * CEL compiler and runtime for rules in {@code scope}. It must declare every variable such a rule may use,
     * including the names of the other rules visible from that scope.
     */
    Cel cel(String scope);

    /** The type every {@code expr} in {@code scope} must produce. */
    CelType resultType(String scope);

    /** The value a rule yields when its {@code when} condition is false. */
    Object zeroValue(String scope);

    /** Representative variable values, used to dry-run each rule at load time. */
    Map<String, ?> sampleVariables(String scope);

    /** Representative late-bound functions for the dry run, or an empty resolver if the scope has none. */
    CelFunctionResolver sampleFunctions(String scope);

    /**
     * Lets the domain make a CEL compile error easier to act on, e.g. by adding a hint. Returns it unchanged by
     * default.
     */
    default String explainError(String scope, String celError) {
        return celError;
    }
}
