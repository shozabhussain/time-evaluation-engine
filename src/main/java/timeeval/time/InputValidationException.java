package timeeval.time;

import java.util.List;

/** Thrown when the attendance input is invalid. Carries every problem found, not just the first. */
public class InputValidationException extends RuntimeException {

    private final List<String> problems;

    public InputValidationException(List<String> problems) {
        super("invalid input:\n  - " + String.join("\n  - ", problems));
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
