package timeeval.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RuleGraphTest {

    private static LinkedHashMap<String, Set<String>> graph(Object... nameThenDeps) {
        var g = new LinkedHashMap<String, Set<String>>();
        for (int i = 0; i < nameThenDeps.length; i += 2) {
            g.put((String) nameThenDeps[i], (Set<String>) nameThenDeps[i + 1]);
        }
        return g;
    }

    @Test
    void dependenciesComeFirstRegardlessOfDeclarationOrder() {
        var order = RuleGraph.order(graph(
                "WEEKLY_OT", Set.of("WEEKLY_OT_RAW", "DAILY_OT"),
                "DAILY_OT", Set.of("ATTENDANCE"),
                "WEEKLY_OT_RAW", Set.of("ATTENDANCE"),
                "ATTENDANCE", Set.of()));
        assertEquals(List.of("ATTENDANCE", "DAILY_OT", "WEEKLY_OT_RAW", "WEEKLY_OT"), order);
    }

    @Test
    void independentRulesKeepDeclarationOrder() {
        assertEquals(List.of("C", "A", "B"), RuleGraph.order(graph("C", Set.of(), "A", Set.of(), "B", Set.of())));
    }

    @Test
    void reportsACycleAsAPath() {
        var e = assertThrows(RuleConfigException.class, () -> RuleGraph.order(graph(
                "OK", Set.of(),
                "A", Set.of("B"),
                "B", Set.of("C"),
                "C", Set.of("A", "OK"))));
        assertEquals(List.of("rules depend on each other in a cycle: A → B → C → A"), e.problems());
    }
}
