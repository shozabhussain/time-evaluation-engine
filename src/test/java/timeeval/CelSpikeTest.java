package timeeval;

import static org.junit.jupiter.api.Assertions.*;

import dev.cel.bundle.Cel;
import dev.cel.bundle.CelFactory;
import dev.cel.common.CelAbstractSyntaxTree;
import dev.cel.common.CelFunctionDecl;
import dev.cel.common.CelOverloadDecl;
import dev.cel.common.CelValidationResult;
import dev.cel.common.types.ListType;
import dev.cel.common.types.SimpleType;
import dev.cel.runtime.CelFunctionBinding;
import dev.cel.runtime.CelLateFunctionBindings;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Go/no-go spike for using cel-java as the rule expression language.
 * Kept as a regression test documenting the CEL behaviours the engine relies on.
 */
class CelSpikeTest {

    private static final Cel CEL = CelFactory.standardCelBuilder()
            .setStandardMacros(dev.cel.parser.CelStandardMacro.STANDARD_MACROS)
            .addVar("ATTENDANCE", SimpleType.DURATION)
            .addVar("DAILY_OT", ListType.create(SimpleType.DURATION))
            .addVar("WEEKLY_OT_RAW", SimpleType.DURATION)
            .addFunctionDeclarations(
                    CelFunctionDecl.newFunctionDeclaration("sum",
                            CelOverloadDecl.newGlobalOverload("sum_list_duration",
                                    SimpleType.DURATION, ListType.create(SimpleType.DURATION))),
                    CelFunctionDecl.newFunctionDeclaration("max",
                            CelOverloadDecl.newGlobalOverload("max_duration_duration",
                                    SimpleType.DURATION, SimpleType.DURATION, SimpleType.DURATION)),
                    CelFunctionDecl.newFunctionDeclaration("attendance_between",
                            CelOverloadDecl.newGlobalOverload("attendance_between_string_string",
                                    SimpleType.DURATION, SimpleType.STRING, SimpleType.STRING)))
            .addFunctionBindings(
                    CelFunctionBinding.from("sum_list_duration", List.class,
                            list -> ((List<?>) list).stream()
                                    .map(d -> (Duration) d)
                                    .reduce(Duration.ZERO, Duration::plus)),
                    CelFunctionBinding.from("max_duration_duration", Duration.class, Duration.class,
                            (a, b) -> a.compareTo(b) >= 0 ? a : b))
            .build();

    private static CelAbstractSyntaxTree compile(String expr) throws Exception {
        return CEL.compile(expr).getAst();
    }

    @Test
    void customDurationFunctionsCompileAndRun() throws Exception {
        var ast = compile("max(duration(\"0s\"), WEEKLY_OT_RAW - sum(DAILY_OT))");
        Object result = CEL.createProgram(ast).eval(Map.of(
                "WEEKLY_OT_RAW", Duration.ofHours(6),
                "DAILY_OT", List.of(Duration.ofHours(1), Duration.ofHours(1), Duration.ZERO)));
        assertEquals(Duration.class, result.getClass(), "durations are java.time.Duration at runtime");
        assertEquals(Duration.ofHours(4), result);
    }

    @Test
    void listWhereDurationExpectedIsRejectedAtCompileTime() {
        CelValidationResult result = CEL.compile("WEEKLY_OT_RAW - DAILY_OT");
        assertTrue(result.hasError(), "duration - list must not type-check");
    }

    @Test
    void lateBoundFunctionSeesPerEvaluationData() throws Exception {
        var ast = compile("attendance_between(\"22:00\", \"23:59\")");
        var program = CEL.createProgram(ast);
        for (int hours : new int[] {1, 2}) {
            var late = CelLateFunctionBindings.from(
                    CelFunctionBinding.from("attendance_between_string_string", String.class, String.class,
                            (from, to) -> Duration.ofHours(hours)));
            assertEquals(Duration.ofHours(hours), program.eval(Map.of(), late));
        }
    }

    @Test
    void checkedAstExposesResolvedVariableReferences() throws Exception {
        var ast = compile("DAILY_OT.exists(d, d > duration(\"1h\")) ? ATTENDANCE : duration(\"0s\")");
        var declaredWages = java.util.Set.of("DAILY_OT", "ATTENDANCE", "WEEKLY_OT_RAW");
        var names = ast.getReferenceMap().values().stream()
                .filter(r -> r.value().isEmpty() && r.overloadIds().isEmpty())
                .map(r -> r.name())
                .collect(java.util.stream.Collectors.toSet());
        // Comprehension variables (d, @result) also appear as references,
        // so dependencies must be the intersection with declared wage names.
        assertTrue(names.containsAll(java.util.Set.of("d", "DAILY_OT", "ATTENDANCE")));
        names.retainAll(declaredWages);
        assertEquals(java.util.Set.of("DAILY_OT", "ATTENDANCE"), names);
    }

    @Test
    void customOperatorOverloadOnMultiply() {
        // Probe: can we declare duration * double on the built-in _*_ operator?
        Cel cel = CelFactory.standardCelBuilder()
                .addVar("OT", SimpleType.DURATION)
                .addFunctionDeclarations(CelFunctionDecl.newFunctionDeclaration("_*_",
                        CelOverloadDecl.newGlobalOverload("multiply_duration_double",
                                SimpleType.DURATION, SimpleType.DURATION, SimpleType.DOUBLE)))
                .addFunctionBindings(CelFunctionBinding.from("multiply_duration_double",
                        Duration.class, Double.class,
                        (d, f) -> Duration.ofSeconds(Math.round(d.toSeconds() * f))))
                .build();
        try {
            var ast = cel.compile("OT * 1.5").getAst();
            assertEquals(Duration.ofMinutes(90), cel.createProgram(ast).eval(Map.of("OT", Duration.ofHours(1))));
        } catch (Exception e) {
            fail("operator overload not supported: " + e.getMessage());
        }
    }

    @Test
    void malformedDurationLiteralOnlyFailsAtRuntime() throws Exception {
        var ast = compile("duration(\"8x\")");
        assertThrows(Exception.class, () -> CEL.createProgram(ast).eval(Map.of()));
    }
}
