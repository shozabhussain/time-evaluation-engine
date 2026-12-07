package timeeval.rules;

/** A rule failed while being evaluated. */
public class RuleEvaluationException extends Exception {

    private final String ruleName;

    public RuleEvaluationException(String ruleName, Throwable cause) {
        super("rule " + ruleName + " failed: " + cause.getMessage(), cause);
        this.ruleName = ruleName;
    }

    public String ruleName() {
        return ruleName;
    }
}
