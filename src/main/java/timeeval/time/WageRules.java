package timeeval.time;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import timeeval.rules.CompiledRuleSet;
import timeeval.rules.RuleConfigException;
import timeeval.rules.RuleDefinition;
import timeeval.rules.RuleSetCompiler;
import timeeval.rules.StructuredFiles;
import timeeval.time.model.Period;

/**
 * Loads a wage rule file and compiles it against the {@link TimeRuleEnvironment}.
 * <pre>
 * wages:
 *   - name: DAILY_OT
 *     period: DAY                      # DAY, WEEK or MONTH
 *     when: 'weekday != "SAT" &amp;&amp; weekday != "SUN"'   # optional CEL condition
 *     expr: 'max(duration("0s"), ATTENDANCE - duration("8h"))'
 *     output: true                     # optional, default true
 * </pre>
 */
public final class WageRules {

    public record RulesFile(List<WageEntry> wages) {
    }

    public record WageEntry(String name, String period, String when, String expr, Boolean output) {
    }

    private WageRules() {
    }

    public static CompiledRuleSet load(Path path) throws IOException {
        return compile(StructuredFiles.read(path, RulesFile.class));
    }

    public static CompiledRuleSet parse(String content, StructuredFiles.Format format) throws IOException {
        return compile(StructuredFiles.read(content, format, RulesFile.class));
    }

    public static CompiledRuleSet compile(RulesFile file) {
        if (file == null || file.wages() == null || file.wages().isEmpty()) {
            throw new RuleConfigException(List.of("the rule file defines no wages"));
        }
        List<String> problems = new ArrayList<>();
        List<RuleDefinition> definitions = new ArrayList<>();
        for (WageEntry entry : file.wages()) {
            String period = entry.period() == null ? null : entry.period().trim().toUpperCase(Locale.ROOT);
            if (period == null || !isPeriod(period)) {
                problems.add((entry.name() == null ? "<unnamed wage>" : entry.name())
                        + ": period must be DAY, WEEK or MONTH but was '" + entry.period() + "'");
                continue;
            }
            definitions.add(new RuleDefinition(entry.name(), period, entry.when(), entry.expr(),
                    entry.output() == null || entry.output()));
        }
        CompiledRuleSet rules = null;
        try {
            rules = RuleSetCompiler.compile(definitions, new TimeRuleEnvironment(definitions));
        } catch (RuleConfigException e) {
            problems.addAll(e.problems());
        }
        if (!problems.isEmpty()) {
            throw new RuleConfigException(problems);
        }
        return rules;
    }

    private static boolean isPeriod(String text) {
        for (Period p : Period.values()) {
            if (p.name().equals(text)) {
                return true;
            }
        }
        return false;
    }
}
