package timeeval;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import timeeval.rules.RuleConfigException;
import timeeval.rules.RuleEvaluationException;
import timeeval.time.InputValidationException;

/**
 * Command-line entry point.
 * <pre>
 * java -jar time-evaluation-engine.jar --rules rules.yaml --input input.yaml [--json] [--show-zeros]
 * </pre>
 * Exit codes: 0 success, 1 invalid rules or input, 2 wrong usage.
 */
public final class Main {

    static final String USAGE = """
            usage: time-evaluation-engine --rules <rules.yaml|json> --input <input.yaml|json> [--json] [--show-zeros]
              --rules       wage rule configuration
              --input       daily information and attendance intervals
              --json        print JSON (always includes zero values)
              --show-zeros  include zero values in the table
            """;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        Path rules = null;
        Path input = null;
        boolean json = false;
        boolean showZeros = false;
        // Minimal hand-written argument parsing: four options are not worth a library.
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--rules" -> rules = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--input" -> input = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--json" -> json = true;
                case "--show-zeros" -> showZeros = true;
                case "-h", "--help" -> {
                    out.print(USAGE);
                    return 0;
                }
                default -> {
                    err.println("unknown argument: " + args[i]);
                    err.print(USAGE);
                    return 2;
                }
            }
        }
        if (rules == null || input == null) {
            err.print(USAGE);
            return 2;
        }

        // Load (and fully check) the rules first, then load and evaluate the input. Each kind of failure
        // gets a message naming the file at fault, and exit code 1.
        try {
            var engine = TimeEvaluationEngine.load(rules);
            var results = engine.evaluate(input);
            out.print(json ? ResultFormatter.json(results) + System.lineSeparator()
                    : ResultFormatter.table(results, showZeros));
            return 0;
        } catch (RuleConfigException e) {
            err.println("error in " + rules + ": " + e.getMessage());
        } catch (InputValidationException e) {
            err.println("error in " + input + ": " + e.getMessage());
        } catch (RuleEvaluationException e) {
            err.println("error: " + e.getMessage());
        } catch (IOException e) {
            err.println("error reading file: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
        }
        return 1;
    }
}
