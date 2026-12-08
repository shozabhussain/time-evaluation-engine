package timeeval.rules;

import dev.cel.bundle.Cel;
import dev.cel.common.CelAbstractSyntaxTree;
import dev.cel.common.CelValidationException;
import dev.cel.common.CelValidationResult;
import dev.cel.common.ast.CelExpr;
import dev.cel.common.navigation.CelNavigableAst;
import dev.cel.common.types.CelType;
import dev.cel.common.types.SimpleType;
import dev.cel.parser.CelUnparser;
import dev.cel.parser.CelUnparserFactory;
import dev.cel.runtime.CelEvaluationException;
import dev.cel.runtime.CelRuntime.Program;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Turns rule definitions into an ordered, fully checked {@link CompiledRuleSet}.
 *
 * <p>This is where "load time" happens. Everything that can be checked before any attendance data is seen is
 * checked here, and all problems are collected and reported together (not just the first one):
 * <ol>
 *   <li>basic shape: names, duplicates, scopes, missing expressions</li>
 *   <li>exclusive groups: members exist, share a scope, appear only once</li>
 *   <li>per rule, per expression ({@code when} and {@code expr}): CEL syntax and types, loop-variable clashes,
 *       literal arguments such as {@code duration("8x")}, and the dependencies on other rules</li>
 *   <li>a dry run of each rule against sample values</li>
 *   <li>ordering by dependency, which also detects cycles</li>
 * </ol>
 *
 * <p>Some CEL vocabulary used below:
 * <ul>
 *   <li><b>compile</b> = parse the text into a syntax tree (AST) + type-check it against the declared variables
 *       and functions. Produces a "checked AST".</li>
 *   <li><b>reference map</b> = part of the checked AST: for every identifier in the expression, what it resolved
 *       to. We read it to find which other rules an expression uses.</li>
 *   <li><b>program</b> = an executable form of a checked AST; {@code program.eval(variables)} runs it.</li>
 * </ul>
 *
 * <p>This class knows nothing about time or attendance. Everything domain-specific comes from the
 * {@link RuleEnvironment}.
 */
public final class RuleSetCompiler {

    /**
     * Rule names are UPPER_SNAKE_CASE. That keeps them visually distinct from built-in variables (lowercase, such as
     * {@code attendance}) and from loop variables in CEL macros (usually lowercase, such as {@code d}).
     */
    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]*");

    /** Turns an AST back into source text, used to quote the offending call in error messages. */
    private static final CelUnparser UNPARSER = CelUnparserFactory.newUnparser();

    /** Matches CEL's error for an unknown name, so we can add a hint when the name is a rule of another scope. */
    private static final Pattern UNDECLARED = Pattern.compile("undeclared reference to '([^']+)'");

    private RuleSetCompiler() {
    }

    /** Compiles rules without exclusive groups. */
    public static CompiledRuleSet compile(List<RuleDefinition> definitions, RuleEnvironment env) {
        return compile(definitions, List.of(), env);
    }

    /**
     * @param exclusiveGroups lists of rule names in priority order. In each group, at most one rule is non-zero for
     *                        any evaluation: the first rule in the list with a non-zero value keeps it, and every
     *                        rule after it yields its zero value. Each lower-priority rule therefore depends on the
     *                        higher-priority ones.
     * @throws RuleConfigException listing every problem found
     */
    public static CompiledRuleSet compile(List<RuleDefinition> definitions, List<List<String>> exclusiveGroups,
                                          RuleEnvironment env) {
        List<String> problems = new ArrayList<>();

        // Step 1: basic shape of each definition. Valid ones go into byName, keeping file order
        // (LinkedHashMap), which later breaks ties when ordering rules.
        Map<String, RuleDefinition> byName = new LinkedHashMap<>();
        for (RuleDefinition def : definitions) {
            String label = def.name() == null ? "<unnamed rule>" : def.name();
            if (def.name() == null || !NAME.matcher(def.name()).matches()) {
                problems.add(label + ": name must be UPPER_SNAKE_CASE (letters, digits, underscores)");
                continue;
            }
            if (byName.containsKey(def.name())) {
                problems.add(label + ": duplicate rule name");
                continue;
            }
            if (def.scope() == null || !env.scopes().contains(def.scope())) {
                problems.add(label + ": unknown scope '" + def.scope() + "' (expected one of " + env.scopes() + ")");
                continue;
            }
            if (def.expr() == null || def.expr().isBlank()) {
                problems.add(label + ": expr is required");
                continue;
            }
            byName.put(def.name(), def);
        }

        // Step 2: exclusive groups. For [HOLIDAY_WORK, SUNDAY_WORK] this gives SUNDAY_WORK -> [HOLIDAY_WORK]:
        // the rules that outrank it.
        Map<String, List<String>> outrankedBy = exclusivity(exclusiveGroups, byName, problems);

        // Step 3: compile each rule. `dependencies` maps each rule to the rules it needs, for ordering in step 5.
        Map<String, CompiledRule> compiled = new HashMap<>();
        LinkedHashMap<String, Set<String>> dependencies = new LinkedHashMap<>();
        for (RuleDefinition def : byName.values()) {
            // A rule depends on the rules that outrank it (it must know whether they are non-zero) ...
            List<String> higher = outrankedBy.getOrDefault(def.name(), List.of());
            Set<String> deps = new HashSet<>(higher);
            // ... and on every rule its `when` and `expr` mention; compileOne adds those to `deps`.
            Optional<Program> when = Optional.empty();
            boolean hasWhen = def.when() != null && !def.when().isBlank();
            if (hasWhen) {
                when = compileOne(env, def, "when", def.when(), SimpleType.BOOL, byName, deps, problems);
            }
            Optional<Program> expr = compileOne(env, def, "expr", def.expr(), env.resultType(def.scope()),
                    byName, deps, problems);
            if (expr.isEmpty() || (hasWhen && when.isEmpty())) {
                continue;   // compileOne already recorded the problem
            }
            if (deps.contains(def.name())) {
                // CEL accepts `A = A + 1h`, because every rule name of the scope is declared as a variable,
                // including the rule's own. It is still a cycle, so catch it here.
                problems.add(def.name() + ": rules depend on each other in a cycle: "
                        + def.name() + " → " + def.name());
                continue;
            }
            CompiledRule rule = new CompiledRule(def, when, expr.get(), Set.copyOf(deps), higher,
                    env.zeroValue(def.scope()));
            // Step 4: run it once against sample values (see dryRun).
            dryRun(rule, env, problems);
            compiled.put(def.name(), rule);
            dependencies.put(def.name(), rule.dependencies());
        }

        if (!problems.isEmpty()) {
            throw new RuleConfigException(problems);
        }

        // Step 5: order the rules so each comes after the rules it depends on. Fails if there is a cycle.
        List<String> order;
        try {
            order = RuleGraph.order(dependencies);
        } catch (RuleConfigException e) {
            // Exclusive groups add dependencies the user did not write, so explain them if they are part of it.
            String cycle = e.problems().get(0);
            boolean involvesGroup = outrankedBy.keySet().stream().anyMatch(cycle::contains);
            throw new RuleConfigException(List.of(!involvesGroup ? cycle : cycle
                    + "\n    hint: in an exclusive group each rule depends on the rules listed before it,"
                    + " so a higher-priority rule cannot use a lower-priority one"));
        }
        return new CompiledRuleSet(order.stream().map(compiled::get).toList(), List.copyOf(byName.keySet()));
    }

    /**
     * Validates the exclusive groups and returns, for each rule in a group, the higher-priority rules of that group.
     * A rule may belong to at most one group, and all rules of a group must share a scope.
     *
     * <p>Example: group {@code [A, B, C]} gives {@code B -> [A]} and {@code C -> [A, B]}.
     */
    private static Map<String, List<String>> exclusivity(List<List<String>> groups, Map<String, RuleDefinition> rules,
                                                         List<String> problems) {
        Map<String, List<String>> outrankedBy = new HashMap<>();
        Map<String, Integer> groupOf = new HashMap<>();   // rule name -> index of the (valid) group it belongs to
        for (int g = 0; g < groups.size(); g++) {
            List<String> group = groups.get(g) == null ? List.of() : groups.get(g);
            String label = "exclusive group " + (g + 1) + " " + group;
            int before = problems.size();   // to tell afterwards whether this group added any problem
            if (group.size() < 2) {
                problems.add(label + ": needs at least two rules");
            }
            String scope = null;
            Set<String> seen = new HashSet<>();
            for (String name : group) {
                RuleDefinition def = rules.get(name);
                if (def == null) {
                    problems.add(label + ": unknown rule " + name);
                } else if (scope == null) {
                    scope = def.scope();   // the first known member sets the group's scope
                } else if (!scope.equals(def.scope())) {
                    problems.add(label + ": all rules must have the same period, but " + group.get(0) + " is "
                            + scope + " and " + name + " is " + def.scope());
                }
                if (!seen.add(name)) {
                    problems.add(label + ": " + name + " is listed twice");
                } else if (groupOf.containsKey(name)) {
                    problems.add(label + ": " + name + " is already in exclusive group " + (groupOf.get(name) + 1));
                }
            }
            if (problems.size() == before) {
                // Only a valid group claims its rules, so one mistake is not reported again for later groups.
                for (String name : group) {
                    groupOf.put(name, g);
                }
                for (int i = 1; i < group.size(); i++) {
                    outrankedBy.put(group.get(i), List.copyOf(group.subList(0, i)));
                }
            }
        }
        return outrankedBy;
    }

    /**
     * Compiles one CEL expression of a rule ({@code field} is "when" or "expr") and records the rules it refers to
     * in {@code deps}. Returns the executable program, or empty after adding a problem.
     */
    private static Optional<Program> compileOne(RuleEnvironment env, RuleDefinition def, String field, String source,
                                                CelType expectedType, Map<String, RuleDefinition> rules,
                                                Set<String> deps, List<String> problems) {
        // The environment gives the CEL instance for this rule's scope, which declares exactly the variables and
        // functions visible there. A name that is not declared fails here as "undeclared reference".
        Cel cel = env.cel(def.scope());
        CelValidationResult result = cel.compile(source);   // parse + type-check
        if (result.hasError()) {
            String error = env.explainError(def.scope(), result.getErrorString());
            problems.add(def.name() + "." + field + ": " + explain(error, def, rules));
            return Optional.empty();
        }
        try {
            CelAbstractSyntaxTree ast = result.getAst();

            // `when` must give a bool, `expr` the scope's result type (a duration, for wages).
            if (!ast.getResultType().equals(expectedType)) {
                problems.add(def.name() + "." + field + ": must evaluate to " + typeName(expectedType)
                        + " but evaluates to " + typeName(ast.getResultType()));
                return Optional.empty();
            }

            // A loop variable named like a rule would hide that rule inside the loop, and would be
            // indistinguishable from a reference to it below, creating a false dependency.
            List<String> clashes = loopVariables(ast).filter(rules::containsKey).distinct().toList();
            if (!clashes.isEmpty()) {
                clashes.forEach(name -> problems.add(def.name() + "." + field + ": loop variable '" + name
                        + "' has the same name as a rule; use a different name, e.g. d"));
                return Optional.empty();
            }

            if (!literalCallsEvaluate(env, def, field, ast, problems)) {
                return Optional.empty();
            }

            // Dependencies: every resolved identifier that is the name of a rule.
            // - ref.value() is set for constants and overloadIds() for functions: both are skipped,
            //   so only variables remain.
            // - Variables also include built-ins (attendance) and loop variables (d), hence the final filter
            //   keeping only rule names.
            ast.getReferenceMap().values().stream()
                    .filter(ref -> ref.value().isEmpty() && ref.overloadIds().isEmpty())
                    .map(ref -> ref.name())
                    .filter(rules::containsKey)
                    .forEach(deps::add);
            return Optional.of(cel.createProgram(ast));
        } catch (Exception e) {
            problems.add(def.name() + "." + field + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Evaluates, on its own, every function call whose arguments are all literals, such as {@code duration("8x")}
     * or {@code attendance_between("22:00", "6am")}. Unlike the dry run, this does not depend on which branch of a
     * condition the sample values reach, so a bad literal anywhere in the rule is found at load time.
     *
     * <p>Why it is needed: type checking only sees that {@code duration} receives a string, which is fine; whether
     * the string is a valid duration is only known when the call runs.
     */
    private static boolean literalCallsEvaluate(RuleEnvironment env, RuleDefinition def, String field,
                                                CelAbstractSyntaxTree ast, List<String> problems) {
        Cel cel = env.cel(def.scope());
        // Walk every node of the tree and keep plain function calls (not method calls like x.exists(...))
        // whose arguments are all constants.
        List<CelExpr> literalCalls = CelNavigableAst.fromAst(ast).getRoot().allNodes()
                .filter(node -> node.getKind() == CelExpr.ExprKind.Kind.CALL)
                .map(node -> node.expr())
                .filter(e -> e.call().target().isEmpty() && !e.call().args().isEmpty()
                        && e.call().args().stream()
                                .allMatch(arg -> arg.exprKind().getKind() == CelExpr.ExprKind.Kind.CONSTANT))
                .toList();
        boolean ok = true;
        for (CelExpr call : literalCalls) {
            // Cut the call out of the tree as an expression of its own, type-check it, and run it.
            CelAbstractSyntaxTree callAst = CelAbstractSyntaxTree.newParsedAst(call, ast.getSource());
            CelAbstractSyntaxTree checked;
            try {
                checked = cel.check(callAst).getAst();
            } catch (CelValidationException e) {
                continue;   // cannot be checked in isolation; the whole rule already type-checked
            }
            try {
                cel.createProgram(checked).eval(env.sampleVariables(def.scope()), env.sampleFunctions(def.scope()));
            } catch (CelEvaluationException | RuntimeException e) {
                problems.add(def.name() + "." + field + ": " + UNPARSER.unparse(callAst) + " is invalid: "
                        + rootMessage(e));
                ok = false;
            }
        }
        return ok;
    }

    /** The innermost cause's message, without CEL's position prefix, e.g. "Invalid duration unit". */
    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage() == null ? root.toString() : root.getMessage();
        return message.replaceFirst("^evaluation error at <input>:\\d+: ", "");
    }

    /**
     * Variables introduced by macros such as {@code list.exists(d, ...)}. CEL expands these macros into
     * "comprehension" nodes; {@code iterVar} is the loop variable ({@code d}). CEL's internal accumulator
     * ({@code @result}) is a different field and is not included.
     */
    private static Stream<String> loopVariables(CelAbstractSyntaxTree ast) {
        return CelNavigableAst.fromAst(ast).getRoot().allNodes()
                .filter(node -> node.getKind() == CelExpr.ExprKind.Kind.COMPREHENSION)
                .map(node -> node.expr().comprehension())
                .flatMap(c -> Stream.of(c.iterVar(), c.iterVar2()))
                .filter(name -> name != null && !name.isEmpty());
    }

    /** CEL names some types after their protobuf representation; show what rule authors write. */
    private static String typeName(CelType type) {
        return type.name().replace("google.protobuf.Duration", "duration")
                .replace("google.protobuf.Timestamp", "timestamp");
    }

    /**
     * Adds a hint when CEL rejects a reference to a rule that exists but is not visible from this scope, e.g. a
     * DAY rule using a WEEK wage. CEL only says "undeclared reference"; we know why.
     */
    private static String explain(String celError, RuleDefinition def, Map<String, RuleDefinition> rules) {
        StringBuilder message = new StringBuilder(celError.strip());
        Matcher m = UNDECLARED.matcher(celError);
        Set<String> hinted = new HashSet<>();
        while (m.find()) {
            RuleDefinition other = rules.get(m.group(1));
            if (other != null && hinted.add(other.name())) {
                message.append("\n    hint: ").append(other.name()).append(" is a ").append(other.scope())
                        .append(" rule, which ").append(def.scope()).append(" rules cannot refer to");
            }
        }
        return message.toString();
    }

    /**
     * Runs the rule once against sample values (all durations zero, a Monday, not a holiday, ...) to catch errors
     * CEL only finds at runtime that the literal check cannot see. It only covers the branches the sample values
     * actually take.
     */
    private static void dryRun(CompiledRule rule, RuleEnvironment env, List<String> problems) {
        var variables = env.sampleVariables(rule.scope());
        var functions = env.sampleFunctions(rule.scope());
        try {
            if (rule.when().isPresent()) {
                rule.when().get().eval(variables, functions);
            }
            rule.expr().eval(variables, functions);
        } catch (CelEvaluationException | RuntimeException e) {
            problems.add(rule.name() + ": fails when evaluated: " + e.getMessage());
        }
    }
}
