package timeeval.rules;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Compiled rules in evaluation order: every rule comes after the rules it depends on.
 *
 * @param declarationOrder the rule names in the order the configuration declared them; used where a person reads
 *                         the result (e.g. table columns), since evaluation order is a technical detail
 */
public record CompiledRuleSet(List<CompiledRule> rules, List<String> declarationOrder) {

    public CompiledRuleSet {
        rules = List.copyOf(rules);
        declarationOrder = List.copyOf(declarationOrder);
    }

    /** The rules of one scope, still in evaluation order. */
    public List<CompiledRule> inScope(String scope) {
        return rules.stream().filter(r -> r.scope().equals(scope)).toList();
    }

    /** The names of the rules whose values are reported ({@code output: true}), in declaration order. */
    public List<String> outputNames() {
        Map<String, CompiledRule> byName = rules.stream()
                .collect(Collectors.toMap(CompiledRule::name, Function.identity()));
        return declarationOrder.stream().filter(name -> byName.get(name).definition().output()).toList();
    }
}
