package timeeval;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import timeeval.rules.CompiledRuleSet;
import timeeval.rules.RuleEvaluationException;
import timeeval.time.InputLoader;
import timeeval.time.TimeEvaluator;
import timeeval.time.WageRules;
import timeeval.time.model.Day;
import timeeval.time.model.WageResult;

/**
 * Entry point for using the engine as a library.
 * <pre>
 * var engine = TimeEvaluationEngine.load(Path.of("rules.yaml"));   // checks the rules up front
 * List&lt;WageResult&gt; wages = engine.evaluate(Path.of("input.yaml"));
 * </pre>
 * A loaded engine is immutable and can evaluate any number of inputs.
 */
public final class TimeEvaluationEngine {

    private final CompiledRuleSet rules;

    private TimeEvaluationEngine(CompiledRuleSet rules) {
        this.rules = rules;
    }

    /** Loads and checks a YAML or JSON rule file. Throws {@link timeeval.rules.RuleConfigException} if invalid. */
    public static TimeEvaluationEngine load(Path rulesFile) throws IOException {
        return new TimeEvaluationEngine(WageRules.load(rulesFile));
    }

    public static TimeEvaluationEngine of(CompiledRuleSet rules) {
        return new TimeEvaluationEngine(rules);
    }

    /** Loads, validates and evaluates a YAML or JSON input file. */
    public List<WageResult> evaluate(Path inputFile) throws IOException, RuleEvaluationException {
        return evaluate(InputLoader.load(inputFile));
    }

    public List<WageResult> evaluate(List<Day> days) throws RuleEvaluationException {
        return TimeEvaluator.evaluate(rules, days);
    }

    public CompiledRuleSet rules() {
        return rules;
    }
}
