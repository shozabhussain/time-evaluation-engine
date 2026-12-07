package timeeval.rules;

import java.util.List;

/** The rule configuration is invalid. Carries every problem found, not just the first. */
public class RuleConfigException extends RuntimeException {

    private final List<String> problems;

    public RuleConfigException(List<String> problems) {
        super("invalid rule configuration:\n  - " + String.join("\n  - ", problems));
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
