package timeeval.rules;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import timeeval.time.model.Period;

/**
 * Compiled rules in evaluation order: every rule comes after the rules it depends on.
 *
 * @param declarationOrder the rule names in the order the rule file declared them; used for the table columns,
 *                         since evaluation order is a technical detail
 */
public record CompiledRuleSet(List<CompiledRule> rules, List<String> declarationOrder) {

    public CompiledRuleSet {
        rules = List.copyOf(rules);
        declarationOrder = List.copyOf(declarationOrder);
    }

    /** The rules of one period, still in evaluation order. */
    public List<CompiledRule> inPeriod(Period period) {
        return rules.stream().filter(r -> r.period() == period).toList();
    }

    /** The names of the rules whose values are reported ({@code output: true}), in declaration order. */
    public List<String> outputNames() {
        Map<String, CompiledRule> byName = rules.stream()
                .collect(Collectors.toMap(CompiledRule::name, Function.identity()));
        return declarationOrder.stream().filter(name -> byName.get(name).definition().output()).toList();
    }
}
