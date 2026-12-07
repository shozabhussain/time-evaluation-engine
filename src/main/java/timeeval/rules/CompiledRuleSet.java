package timeeval.rules;

import java.util.List;

/** Compiled rules in evaluation order: every rule comes after the rules it depends on. */
public record CompiledRuleSet(List<CompiledRule> rules) {

    public CompiledRuleSet {
        rules = List.copyOf(rules);
    }

    /** The rules of one scope, still in evaluation order. */
    public List<CompiledRule> inScope(String scope) {
        return rules.stream().filter(r -> r.scope().equals(scope)).toList();
    }
}
