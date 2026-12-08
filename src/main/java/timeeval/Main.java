package timeeval;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import timeeval.rules.RuleConfigException;
import timeeval.rules.RuleEvaluationException;
import timeeval.time.InputValidationException;

/**
 * Command-line entry point.
 * <pre>
 * java -jar time-evaluation-engine.jar --rules rules.yaml --input input.yaml
 *     [--csv | --json]
 * </pre>
 * Exit codes: 0 success, 1 invalid rules or input, 2 wrong usage.
 */
public final class Main {

    static final String USAGE = """
            usage: time-evaluation-engine --rules <rules.yaml|json> --input <input.yaml|json>
                                          [--csv | --json]
              --rules       wage rule configuration
              --input       daily information and attendance intervals
              (default)     one table per period (DAY, WEEK, MONTH), one column per wage
              --csv         the per-period tables as CSV, values in minutes
              --json        JSON, one object per wage per period
            """;

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        Path rules = null;
        Path input = null;
        String format = "wide";
        List<String> formatFlags = new ArrayList<>();
        // Minimal hand-written argument parsing: a handful of options are not worth a library.
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--rules" -> rules = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--input" -> input = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--csv", "--json" -> {
                    format = args[i].substring(2);
                    formatFlags.add(args[i]);
                }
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
        if (formatFlags.size() > 1) {
            err.println("choose one output format, not " + String.join(" and ", formatFlags));
            return 2;
        }

        // Load (and fully check) the rules first, then load and evaluate the input. Each kind of failure
        // gets a message naming the file at fault, and exit code 1.
        try {
            var engine = TimeEvaluationEngine.load(rules);
            // Wage columns: every reported wage, in rule-file order.
            List<String> wageOrder = engine.wageNames();
            var results = engine.evaluate(input);
            out.print(switch (format) {
                case "json" -> ResultFormatter.json(results) + System.lineSeparator();
                case "csv" -> ResultFormatter.csv(results, wageOrder);
                default -> ResultFormatter.wide(results, wageOrder);
            });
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
