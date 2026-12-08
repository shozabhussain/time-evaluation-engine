package timeeval;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import timeeval.rules.RuleConfigException;
import timeeval.rules.RuleEvaluationException;
import timeeval.time.InputValidationException;

/**
 * Command-line entry point.
 * <pre>
 * java -jar time-evaluation-engine.jar --rules rules.yaml --input input.yaml
 *     [--long | --csv | --json] [--columns A,B,...] [--show-zeros]
 * </pre>
 * Exit codes: 0 success, 1 invalid rules or input, 2 wrong usage.
 */
public final class Main {

    static final String USAGE = """
            usage: time-evaluation-engine --rules <rules.yaml|json> --input <input.yaml|json>
                                          [--long | --csv | --json] [--columns A,B,...] [--show-zeros]
              --rules       wage rule configuration
              --input       daily information and attendance intervals
              (default)     one table per period (DAY, WEEK, MONTH), one column per wage
              --long        one row per wage per period instead
              --csv         the per-period tables as CSV, values in minutes
              --json        JSON, one object per wage per period (always includes zero values)
              --columns     only these wages, in this order (table and CSV)
              --show-zeros  show zero values as 0 instead of - (wide table) or list them (--long)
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
        List<String> columns = null;
        boolean showZeros = false;
        // Minimal hand-written argument parsing: a handful of options are not worth a library.
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--rules" -> rules = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--input" -> input = i + 1 < args.length ? Path.of(args[++i]) : null;
                case "--long", "--csv", "--json" -> {
                    format = args[i].substring(2);
                    formatFlags.add(args[i]);
                }
                case "--columns" -> {
                    if (i + 1 >= args.length) {
                        err.println("--columns needs a comma-separated list of wages");
                        return 2;
                    }
                    columns = Arrays.stream(args[++i].split(",")).map(String::trim).filter(c -> !c.isEmpty()).toList();
                }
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
        if (formatFlags.size() > 1) {
            err.println("choose one output format, not " + String.join(" and ", formatFlags));
            return 2;
        }
        if (columns != null && (format.equals("json") || format.equals("long"))) {
            err.println("--columns only applies to the table and --csv");
            return 2;
        }

        // Load (and fully check) the rules first, then load and evaluate the input. Each kind of failure
        // gets a message naming the file at fault, and exit code 1.
        try {
            var engine = TimeEvaluationEngine.load(rules);
            // Wage columns: the user's --columns, else every reported wage in rule-file order.
            List<String> available = engine.wageNames();
            List<String> wageOrder = available;
            if (columns != null) {
                List<String> unknown = columns.stream().filter(c -> !available.contains(c)).toList();
                if (!unknown.isEmpty()) {
                    err.println("--columns: unknown or hidden wage(s) " + String.join(", ", unknown)
                            + "; available: " + String.join(", ", available));
                    return 2;
                }
                wageOrder = columns;
            }
            var results = engine.evaluate(input);
            out.print(switch (format) {
                case "json" -> ResultFormatter.json(results) + System.lineSeparator();
                case "long" -> ResultFormatter.table(results, showZeros);
                case "csv" -> ResultFormatter.csv(results, wageOrder);
                default -> ResultFormatter.wide(results, wageOrder, showZeros);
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
