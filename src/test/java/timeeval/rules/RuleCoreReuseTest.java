package timeeval.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cel.bundle.Cel;
import dev.cel.bundle.CelFactory;
import dev.cel.common.types.CelType;
import dev.cel.common.types.SimpleType;
import dev.cel.runtime.CelFunctionResolver;
import dev.cel.runtime.CelLateFunctionBindings;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Shows that the generic rule core works for a domain unrelated to attendance: support-ticket SLAs.
 * The domain only supplies a {@link RuleEnvironment}; nothing in {@code timeeval.rules} changes.
 */
class RuleCoreReuseTest {

    /** A minimal SLA vocabulary: one scope, three input fields, plus the rules' own names. */
    static final class SlaEnvironment implements RuleEnvironment {
        private final Cel cel;

        SlaEnvironment(List<RuleDefinition> rules) {
            var builder = CelFactory.standardCelBuilder()
                    .addVar("first_response", SimpleType.DURATION)
                    .addVar("resolved_after", SimpleType.DURATION)
                    .addVar("priority", SimpleType.STRING);
            rules.forEach(r -> builder.addVar(r.name(), SimpleType.DURATION));
            cel = builder.build();
        }

        @Override public Set<String> scopes() { return Set.of("TICKET"); }
        @Override public Cel cel(String scope) { return cel; }
        @Override public CelType resultType(String scope) { return SimpleType.DURATION; }
        @Override public Object zeroValue(String scope) { return Duration.ZERO; }
        @Override public Map<String, ?> sampleVariables(String scope) {
            return Map.of("first_response", Duration.ZERO, "resolved_after", Duration.ZERO, "priority", "P3");
        }
        @Override public CelFunctionResolver sampleFunctions(String scope) { return CelLateFunctionBindings.from(); }
    }

    private static final List<RuleDefinition> RULES = List.of(
            new RuleDefinition("TOTAL_BREACH", "TICKET", null, "RESPONSE_BREACH + RESOLUTION_BREACH", true),
            new RuleDefinition("RESPONSE_BREACH", "TICKET", "priority in ['P1', 'P2']",
                    "first_response > duration('1h') ? first_response - duration('1h') : duration('0s')", true),
            new RuleDefinition("RESOLUTION_BREACH", "TICKET", null,
                    "resolved_after > duration('24h') ? resolved_after - duration('24h') : duration('0s')", true));

    @Test
    void evaluatesAnotherDomainsRulesInDependencyOrder() throws Exception {
        CompiledRuleSet rules = RuleSetCompiler.compile(RULES, new SlaEnvironment(RULES));
        assertEquals("TOTAL_BREACH", rules.rules().get(2).name());

        Map<String, Object> ticket = new HashMap<>(Map.of(
                "first_response", Duration.ofMinutes(90),
                "resolved_after", Duration.ofHours(30),
                "priority", "P1"));
        for (CompiledRule rule : rules.rules()) {
            ticket.put(rule.name(), rule.evaluate(ticket, CelLateFunctionBindings.from()));
        }
        assertEquals(Duration.ofMinutes(30), ticket.get("RESPONSE_BREACH"));
        assertEquals(Duration.ofHours(6), ticket.get("RESOLUTION_BREACH"));
        assertEquals(Duration.ofMinutes(390), ticket.get("TOTAL_BREACH"));
    }

    @Test
    void sameLoadTimeChecksApply() {
        var bad = List.of(new RuleDefinition("X", "TICKET", null, "first_respons", true));
        var e = assertThrows(RuleConfigException.class, () -> RuleSetCompiler.compile(bad, new SlaEnvironment(bad)));
        assertTrue(e.problems().get(0).contains("undeclared reference to 'first_respons'"));
    }
}
